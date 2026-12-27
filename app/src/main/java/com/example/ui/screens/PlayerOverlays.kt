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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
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
import com.example.data.model.StreamServer
import com.example.ui.components.AsyncPosterImage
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
                itemsIndexed(qualityRows, key = { index, row -> "q_${index}_" + row.joinToString("_") { it.id } }) { _, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        row.forEach { quality ->
                            val selected = selectedQualityId == quality.id
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(30.dp)
                                    .clip(DrawerChipShape8)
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
                                        .height(30.dp)
                                        .clip(DrawerChipShape8)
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
                                        .height(34.dp)
                                        .clip(DrawerChipShape8)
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

                itemsIndexed(subRows, key = { index, row -> "sub_row_${index}_" + row.joinToString("_") { it.id } }) { _, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        row.forEach { sub ->
                            val selected = when {
                                sub.isOff -> selectedSubtitleCode == "OFF"
                                !selectedSubtitleId.isNullOrBlank() -> selectedSubtitleId == sub.id
                                sub.isEmbeddedTrack -> selectedEmbeddedSubId == sub.id
                                else -> false
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                                    .clip(DrawerChipShape7)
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
                                        .height(28.dp)
                                        .clip(DrawerChipShape7)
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
                                    .height(32.dp)
                                    .clip(DrawerChipShape8)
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
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                            .height(98.dp)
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
                        AsyncPosterImage(
                            posterKeyOrUrl = stream.posterKey,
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
    onClose: () -> Unit,
    onSendComment: (String) -> Unit,
    onReplyComment: (parentCommentId: String, content: String) -> Unit,
    onLikeComment: (String) -> Unit,
    onLikeReply: (parentCommentId: String, replyId: String) -> Unit,
    onDeleteComment: (String) -> Unit,
    onDeleteReply: (parentCommentId: String, replyId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<AnimeComment?>(null) }
    var replyingToAuthor by remember { mutableStateOf<String?>(null) }
    var expandedReplyIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDeleteComment by remember { mutableStateOf<AnimeComment?>(null) }
    var pendingDeleteReply by remember { mutableStateOf<Pair<String, CommentReply>?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AniLabSurface)
            .navigationBarsPadding()
            .testTag("player_comments_panel")
    ) {
        // Header: buttonBack + "Comments (N)" + buttonClose (fragment_comment.xml)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("player_comments_back")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = "Back",
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Comments (${comments.size})",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("player_comments_close")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_clear),
                    contentDescription = "Close comments",
                    modifier = Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp)
        ) {
            itemsIndexed(comments, key = { index, comment -> "${comment.id}_$index" }) { _, comment ->
                val isLiked = comment.id in likedCommentIds
                val isOwnComment = comment.id in ownCommentIds || comment.author == "You"
                val repliesExpanded = comment.id in expandedReplyIds

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 10.dp)
                ) {
                    // item_comment.xml top row: 48dp Circle Avatar + textUserName + own-only buttonMoreOption
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(AniLabChipInactive),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = comment.avatarInitials,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = AniLabRed
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = comment.author,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White
                            )
                            if (!comment.episodeTag.isNullOrBlank()) {
                                Text(
                                    text = comment.episodeTag,
                                    fontSize = 11.sp,
                                    color = AniLabTextSecondary
                                )
                            }
                        }
                        if (isOwnComment) {
                            IconButton(
                                onClick = { pendingDeleteComment = comment },
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("comment_more_${comment.id}")
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_more_option),
                                    contentDescription = "Delete your comment",
                                    modifier = Modifier.size(20.dp),
                                    colorFilter = ColorFilter.tint(Color.White)
                                )
                            }
                        }
                    }

                    if (comment.content.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = comment.content,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            ),
                            color = Color.White
                        )
                    }
                    if (!comment.gifUrl.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        com.example.ui.components.CommentGifPreview(gifUrl = comment.gifUrl)
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    // item_comment.xml action row: toggleable love button + reply + timeAgo
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onLikeComment(comment.id) }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("comment_like_${comment.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(
                                    id = if (isLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                                ),
                                contentDescription = if (isLiked) "Unlike comment" else "Like comment",
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${comment.likes}",
                                fontSize = 12.sp,
                                color = if (isLiked) AniLabRed else Color.White
                            )
                        }

                        Spacer(modifier = Modifier.width(20.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    replyingTo = comment
                                    replyingToAuthor = comment.author
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("comment_reply_btn_${comment.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.reply_share_left),
                                contentDescription = "Reply",
                                modifier = Modifier.size(18.dp),
                                colorFilter = ColorFilter.tint(Color.White)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Reply",
                                fontSize = 12.sp,
                                color = Color.White
                            )
                        }

                        Spacer(modifier = Modifier.width(18.dp))
                        Text(
                            text = comment.timeAgo,
                            fontSize = 12.sp,
                            color = AniLabTextSecondary
                        )
                    }

                    // buttonNumberReply (red 14sp + ic_arrow_down)
                    if (comment.replies.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .padding(start = 36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    expandedReplyIds = if (repliesExpanded) {
                                        expandedReplyIds - comment.id
                                    } else {
                                        expandedReplyIds + comment.id
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("comment_view_replies_${comment.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (repliesExpanded) {
                                    "Hide replies"
                                } else {
                                    "View ${comment.replies.size} ${if (comment.replies.size == 1) "reply" else "replies"}"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = AniLabRed
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Image(
                                painter = painterResource(id = R.drawable.ic_arrow_down),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                colorFilter = ColorFilter.tint(AniLabRed)
                            )
                        }

                        if (repliesExpanded) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                comment.replies.forEach { reply ->
                                    val isReplyLiked = reply.id in likedReplyIds
                                    val isOwnReply = reply.id in ownReplyIds || reply.author == "You"
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.ic_reply_comment),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .padding(start = 10.dp)
                                                .width(24.dp)
                                                .height(28.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(top = 6.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(CircleShape)
                                                        .background(AniLabChipInactive),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = reply.avatarInitials,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = AniLabRed
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Text(
                                                    text = reply.author,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (isOwnReply) {
                                                    IconButton(
                                                        onClick = { pendingDeleteReply = comment.id to reply },
                                                        modifier = Modifier.size(36.dp)
                                                    ) {
                                                        Image(
                                                            painter = painterResource(id = R.drawable.ic_more_option),
                                                            contentDescription = "Delete your reply",
                                                            modifier = Modifier.size(18.dp),
                                                            colorFilter = ColorFilter.tint(Color.White)
                                                        )
                                                    }
                                                }
                                            }
                                            if (reply.content.isNotBlank()) {
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Text(
                                                    text = reply.content,
                                                    fontSize = 14.sp,
                                                    lineHeight = 19.sp,
                                                    color = Color.White
                                                )
                                            }
                                            if (!reply.gifUrl.isNullOrBlank()) {
                                                Spacer(modifier = Modifier.height(6.dp))
                                                com.example.ui.components.CommentGifPreview(gifUrl = reply.gifUrl)
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .clickable { onLikeReply(comment.id, reply.id) }
                                                        .padding(horizontal = 4.dp, vertical = 4.dp)
                                                        .testTag("reply_like_${reply.id}"),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Image(
                                                        painter = painterResource(
                                                            id = if (isReplyLiked) R.drawable.ic_liked else R.drawable.ic_unlike
                                                        ),
                                                        contentDescription = if (isReplyLiked) "Unlike reply" else "Like reply",
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "${reply.likes}",
                                                        fontSize = 12.sp,
                                                        color = if (isReplyLiked) AniLabRed else Color.White
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(14.dp))
                                                Row(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .clickable {
                                                            replyingTo = comment
                                                            replyingToAuthor = reply.author
                                                        }
                                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Image(
                                                        painter = painterResource(id = R.drawable.reply_share_left),
                                                        contentDescription = "Reply",
                                                        modifier = Modifier.size(15.dp),
                                                        colorFilter = ColorFilter.tint(Color.White)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = "Reply",
                                                        fontSize = 12.sp,
                                                        color = Color.White
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(14.dp))
                                                Text(
                                                    text = reply.timeAgo,
                                                    fontSize = 12.sp,
                                                    color = AniLabTextSecondary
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
        }

        // Bottom #1F222A comment composer matching fragment_comment.xml #layoutInput
        Surface(
            color = AniLabCard,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (replyingTo != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AniLabChipInactive)
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Replying to @${replyingToAuthor ?: replyingTo?.author}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AniLabRed
                        )
                        Text(
                            text = "Cancel",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniLabTextSecondary,
                            modifier = Modifier.clickable {
                                replyingTo = null
                                replyingToAuthor = null
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(AniLabChipInactive)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = if (replyingTo != null) "Write a reply…" else "Add comment…",
                                fontSize = 14.sp,
                                color = AniLabTextMuted
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            singleLine = true,
                            cursorBrush = SolidColor(AniLabRed),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = Color.White,
                                fontSize = 14.sp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_comment_input")
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .clickable {
                                if (draft.isNotBlank()) {
                                    val target = replyingTo
                                    if (target != null) {
                                        val clean = draft.trim()
                                        val finalReply = if (replyingToAuthor != null && replyingToAuthor != target.author) {
                                            "@${replyingToAuthor} $clean"
                                        } else {
                                            clean
                                        }
                                        onReplyComment(target.id, finalReply)
                                        expandedReplyIds = expandedReplyIds + target.id
                                        replyingTo = null
                                        replyingToAuthor = null
                                    } else {
                                        onSendComment(draft)
                                    }
                                    draft = ""
                                }
                            }
                            .testTag("player_comment_send"),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_send_comment),
                            contentDescription = "Send comment",
                            modifier = Modifier.size(56.dp)
                        )
                    }
                }
            }
        }
    }

    // Matches bottom_sheet_action_comment.xml / fragment_comment.xml #layoutActionComment
    if (pendingDeleteComment != null || pendingDeleteReply != null) {
        ModalBottomSheet(
            onDismissRequest = {
                pendingDeleteComment = null
                pendingDeleteReply = null
            },
            containerColor = AniLabCard,
            contentColor = Color.White,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 8.dp, bottom = 6.dp)
                        .width(38.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(AniLabButtonGray)
                )
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        pendingDeleteComment?.let { onDeleteComment(it.id) }
                        pendingDeleteReply?.let { (parentId, reply) -> onDeleteReply(parentId, reply.id) }
                        pendingDeleteComment = null
                        pendingDeleteReply = null
                    }
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .testTag("comment_delete_confirm"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_delete),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = "Delete comment",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
            HorizontalDivider(color = AniLabBorder, thickness = 1.dp)
            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}
