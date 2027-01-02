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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import com.example.ui.components.AniLabIcons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.AnimeDetail
import com.example.data.model.AudioType
import com.example.data.model.DetectedQualityOption
import com.example.data.model.DetectedSubtitleOption
import com.example.data.model.DownloadSubtitleRequest
import com.example.data.model.EpisodeItem
import com.example.data.model.StreamDownloadOptions
import com.example.data.model.VideoQuality
import com.example.ui.components.AsyncPosterImage
import com.example.ui.components.rememberSkeletonShimmerBrush
import com.example.ui.theme.AniLabButtonGray
import com.example.ui.theme.AniLabCard
import com.example.ui.theme.AniLabChipInactive
import com.example.ui.theme.AniLabDialog
import com.example.ui.theme.AniLabRed
import com.example.ui.theme.AniLabTextMuted
import com.example.ui.theme.AniLabTextSecondary
import com.example.util.LocalIsTv
import com.example.util.tvFocusGlow
import androidx.compose.material3.minimumInteractiveComponentSize

private fun subtitleOptionUniqueKey(opt: DetectedSubtitleOption, index: Int): String {
    return opt.id.ifBlank { opt.url.trim().ifBlank { "${opt.label}|${opt.language}|$index" } }
}

internal fun audioOptionUniqueKey(
    opt: com.example.data.model.DetectedAudioOption,
    index: Int
): String {
    return "${opt.label.trim().lowercase()}|${opt.audioType.trim().lowercase()}|${opt.language.trim().lowercase()}|${opt.groupId.trim().lowercase()}|${opt.uri.trim()}|$index"
}

internal fun isJapaneseAudioOption(opt: com.example.data.model.DetectedAudioOption): Boolean =
    com.example.data.player.StreamPlaylistParser.isJapaneseAudioTrack(opt.label, opt.language)

internal fun isDubAudioOption(opt: com.example.data.model.DetectedAudioOption): Boolean =
    !isJapaneseAudioOption(opt)

internal fun isDownloadableServerOption(server: com.example.data.model.StreamServer): Boolean {
    val isEmbed = server.kind.equals("embed", ignoreCase = true) ||
        server.kind.equals("iframe", ignoreCase = true) ||
        server.url.contains("/embed", ignoreCase = true)
    return !isEmbed && (server.url.isNotBlank() || server.kind.equals("ondemand", ignoreCase = true))
}

/**
 * Matches AniLab bottom_sheet_download.xml + item_select_episode.xml + expandable Advanced Settings
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadEpisodesBottomSheet(
    anime: AnimeDetail,
    downloadedNumbers: Set<Int>,
    initialAudio: AudioType,
    initialQuality: VideoQuality,
    downloadOptions: StreamDownloadOptions,
    onProbeOptions: (episodeNumber: Int, serverId: String, audioType: String) -> Unit,
    onDismiss: () -> Unit,
    onConfirmDownload: (
        episodes: List<EpisodeItem>,
        serverId: String,
        audioType: String,
        subtitleLanguage: String,
        qualityLabel: String,
        targetHeight: Int,
        subtitleTargets: List<DownloadSubtitleRequest>,
        probedEpisodeNumber: Int
    ) -> Unit
) {
    var selectedTab by remember { mutableStateOf(initialAudio) }
    var searchEp by remember { mutableStateOf("") }
    var selectedQualityLabel by remember { mutableStateOf(initialQuality.label) }
    var selectedQualityHeight by remember {
        mutableIntStateOf(
            when (initialQuality) {
                VideoQuality.P1080 -> 1080
                VideoQuality.P720 -> 720
                VideoQuality.P480 -> 480
                VideoQuality.P360 -> 360
                VideoQuality.AUTO -> 0
            }
        )
    }
    var selectedServerId by remember { mutableStateOf(downloadOptions.selectedServerId) }
    var activeServerSlot by remember { mutableIntStateOf(1) }
    var slot1MenuOpen by remember { mutableStateOf(false) }
    var slot2MenuOpen by remember { mutableStateOf(false) }
    var selectedAudioKey by remember { mutableStateOf("") }
    var selectedAudioLabel by remember { mutableStateOf(initialAudio.label) }
    val selectedSubtitleIds = remember { mutableStateListOf<String>() }
    var userSelectedOffSub by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }

    val downloadableServers = remember(downloadOptions.servers) {
        downloadOptions.servers.filter(::isDownloadableServerOption)
    }

    val hasDubAvailable = remember(downloadableServers, downloadOptions.audioOptions, initialAudio) {
        initialAudio == AudioType.DUB ||
            downloadableServers.any { it.audioType.equals("Dub", ignoreCase = true) } ||
            downloadOptions.audioOptions.any(::isDubAudioOption)
    }

    val selectedNumbers = remember {
        mutableStateListOf<Int>().apply {
            anime.episodes.firstOrNull { it.number !in downloadedNumbers }?.let { add(it.number) }
        }
    }

    val firstSelectedEp = selectedNumbers.firstOrNull() ?: anime.episodes.firstOrNull()?.number ?: 1
    LaunchedEffect(firstSelectedEp) {
        onProbeOptions(firstSelectedEp, selectedServerId, selectedTab.label)
    }

    LaunchedEffect(hasDubAvailable, downloadOptions.isProbing, downloadableServers) {
        if (!downloadOptions.isProbing &&
            downloadableServers.isNotEmpty() &&
            !hasDubAvailable &&
            selectedTab == AudioType.DUB &&
            initialAudio != AudioType.DUB
        ) {
            selectedTab = AudioType.SUB
            selectedAudioKey = ""
            selectedAudioLabel = AudioType.SUB.label
        }
    }

    val serversForTab = remember(downloadableServers, selectedTab) {
        downloadableServers.filter {
            it.audioType.equals(selectedTab.label, ignoreCase = true)
        }
    }

    val activeServerObj = remember(serversForTab, selectedServerId) {
        serversForTab.firstOrNull { it.id == selectedServerId } ?: serversForTab.firstOrNull()
    }
    val isSelectedServerEmbed = false

    val selectedSubtitleSummary = remember(
        downloadOptions.subtitles,
        selectedSubtitleIds.toList(),
        userSelectedOffSub,
        isSelectedServerEmbed
    ) {
        if (isSelectedServerEmbed || userSelectedOffSub) {
            "Off"
        } else {
            val selectedLabels = downloadOptions.subtitles.mapIndexedNotNull { idx, opt ->
                val key = subtitleOptionUniqueKey(opt, idx)
                if (key in selectedSubtitleIds && !opt.language.equals("off", ignoreCase = true)) {
                    opt.label
                } else {
                    null
                }
            }
            when {
                selectedLabels.isEmpty() -> "English"
                selectedLabels.size == 1 -> selectedLabels.first()
                else -> "${selectedLabels.size} subtitles"
            }
        }
    }

    LaunchedEffect(downloadOptions, selectedTab) {
        val matchingPool = serversForTab
        val probedSelectedInPool = matchingPool.firstOrNull { it.id == downloadOptions.selectedServerId }
        if (matchingPool.isEmpty()) {
            if (!downloadOptions.isProbing) selectedServerId = ""
        } else if (selectedServerId.startsWith("ondemand_", ignoreCase = true) && probedSelectedInPool != null) {
            selectedServerId = probedSelectedInPool.id
        } else if (matchingPool.none { it.id == selectedServerId }) {
            selectedServerId = probedSelectedInPool?.id ?: matchingPool.first().id
        } else if (selectedServerId.isBlank() && probedSelectedInPool != null) {
            selectedServerId = probedSelectedInPool.id
        }
        if (downloadOptions.audioOptions.isNotEmpty()) {
            val keyedAudios = downloadOptions.audioOptions.mapIndexed { idx, opt ->
                audioOptionUniqueKey(opt, idx) to opt
            }
            val currentMatch = keyedAudios.firstOrNull { (key, _) -> key == selectedAudioKey }
                ?: selectedAudioLabel.takeIf { it.isNotBlank() }?.let { prevLabel ->
                    keyedAudios.firstOrNull { (_, opt) ->
                        opt.label.equals(prevLabel, ignoreCase = true)
                    }
                }
            if (currentMatch != null) {
                if (selectedAudioKey != currentMatch.first) {
                    selectedAudioKey = currentMatch.first
                }
                selectedAudioLabel = currentMatch.second.label
            } else {
                val preferredForTab = if (selectedTab == AudioType.DUB) {
                    keyedAudios.firstOrNull { (_, opt) ->
                        opt.language.equals("en", ignoreCase = true) ||
                            opt.language.equals("eng", ignoreCase = true) ||
                            opt.label.contains("english", ignoreCase = true)
                    } ?: keyedAudios.firstOrNull { (_, opt) ->
                        isDubAudioOption(opt)
                    } ?: keyedAudios.first()
                } else {
                    keyedAudios.firstOrNull { (_, opt) ->
                        isJapaneseAudioOption(opt)
                    } ?: keyedAudios.firstOrNull { (_, opt) ->
                        opt.audioType.equals("Sub", ignoreCase = true)
                    } ?: keyedAudios.first()
                }
                selectedAudioKey = preferredForTab.first
                selectedAudioLabel = preferredForTab.second.label
            }
        }
        if (downloadOptions.qualities.isNotEmpty() &&
            downloadOptions.qualities.none { it.label == selectedQualityLabel }
        ) {
            val firstQ = downloadOptions.qualities.first()
            selectedQualityLabel = firstQ.label
            selectedQualityHeight = firstQ.height
        }

        val currentNonOffKeys = downloadOptions.subtitles.mapIndexedNotNull { idx, opt ->
            if (opt.language.equals("off", ignoreCase = true)) null
            else subtitleOptionUniqueKey(opt, idx) to opt
        }
        val validKeysSet = currentNonOffKeys.map { it.first }.toSet()
        if (!downloadOptions.isValidatingSubtitles && !downloadOptions.isProbing) {
            selectedSubtitleIds.removeAll { it !in validKeysSet }
        }
        if (selectedSubtitleIds.isEmpty() && !userSelectedOffSub && !isSelectedServerEmbed && currentNonOffKeys.isNotEmpty()) {
            val firstEnglish = currentNonOffKeys.firstOrNull { (_, opt) ->
                opt.label.contains("eng", ignoreCase = true) ||
                    opt.language.equals("en", ignoreCase = true) ||
                    opt.language.equals("eng", ignoreCase = true)
            } ?: currentNonOffKeys.first()
            selectedSubtitleIds.add(firstEnglish.first)
        }
    }

    val filtered = remember(anime.episodes, searchEp) {
        if (searchEp.isBlank()) anime.episodes
        else anime.episodes.filter { it.number.toString().contains(searchEp.trim()) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AniLabDialog,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag("download_bottom_sheet"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Download",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(14.dp))

            // Sub / Dub Tabs (completely hidden when Dub is unavailable)
            if (hasDubAvailable) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    listOf(AudioType.SUB, AudioType.DUB).forEach { tab ->
                        val active = selectedTab == tab
                        val tabShape = RoundedCornerShape(10.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .tvFocusGlow(shape = tabShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                                .clip(tabShape)
                                .clickable {
                                    if (selectedTab != tab) {
                                        selectedTab = tab
                                        val keyedAudios = downloadOptions.audioOptions.mapIndexed { idx, opt ->
                                            audioOptionUniqueKey(opt, idx) to opt
                                        }
                                        val nextAudio = if (tab == AudioType.DUB) {
                                            keyedAudios.firstOrNull { (_, opt) ->
                                                opt.language.equals("en", ignoreCase = true) ||
                                                    opt.language.equals("eng", ignoreCase = true) ||
                                                    opt.label.contains("english", ignoreCase = true)
                                            } ?: keyedAudios.firstOrNull { (_, opt) ->
                                                isDubAudioOption(opt)
                                            }
                                        } else {
                                            keyedAudios.firstOrNull { (_, opt) ->
                                                isJapaneseAudioOption(opt)
                                            } ?: keyedAudios.firstOrNull { (_, opt) ->
                                                opt.audioType.equals("Sub", ignoreCase = true)
                                            }
                                        }
                                        selectedAudioKey = nextAudio?.first.orEmpty()
                                        selectedAudioLabel = nextAudio?.second?.label ?: tab.label
                                        val activeServerAlreadyHasTabTrack = nextAudio != null && downloadOptions.audioOptions.size > 1
                                        if (!activeServerAlreadyHasTabTrack) {
                                            val tabServer = downloadableServers.firstOrNull {
                                                it.audioType.equals(tab.label, ignoreCase = true)
                                            }
                                            if (tabServer != null) {
                                                selectedServerId = tabServer.id
                                                activeServerSlot = 1
                                                onProbeOptions(firstSelectedEp, tabServer.id, tab.label)
                                            } else {
                                                activeServerSlot = 1
                                                onProbeOptions(firstSelectedEp, selectedServerId, tab.label)
                                            }
                                        }
                                    }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) AniLabRed else AniLabTextSecondary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (active) 3.dp else 1.dp)
                                    .background(if (active) AniLabRed else AniLabButtonGray)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Search episode + Quality spinner
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val searchEpShape = RoundedCornerShape(100.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .tvFocusGlow(shape = searchEpShape, glowColor = AniLabRed, focusedScale = 1.02f, borderWidth = 2.dp)
                        .clip(searchEpShape)
                        .background(AniLabCard)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchEp.isEmpty()) {
                            Text("Search episode", fontSize = 13.sp, color = AniLabTextMuted)
                        }
                        BasicTextField(
                            value = searchEp,
                            onValueChange = { searchEp = it },
                            singleLine = true,
                            cursorBrush = SolidColor(AniLabRed),
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = Color.White,
                                fontSize = 13.sp
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Image(
                        painter = painterResource(id = R.drawable.ic_search),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        colorFilter = ColorFilter.tint(AniLabTextMuted)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                val qualityList = remember(downloadOptions.qualities) {
                    downloadOptions.qualities.ifEmpty {
                        listOf(
                            DetectedQualityOption("1080P", 1080),
                            DetectedQualityOption("720P", 720),
                            DetectedQualityOption("480P", 480),
                            DetectedQualityOption("360P", 360),
                            DetectedQualityOption("AUTO", 0)
                        )
                    }
                }

                Box {
                    val qualityShape = RoundedCornerShape(12.dp)
                    Row(
                        modifier = Modifier
                            .height(44.dp)
                            .tvFocusGlow(shape = qualityShape, glowColor = AniLabRed, focusedScale = 1.05f, borderWidth = 2.dp)
                            .clip(qualityShape)
                            .background(AniLabCard)
                            .clickable { qualityMenuOpen = true }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedQualityLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Icon(
                            imageVector = AniLabIcons.ArrowDropDown,
                            contentDescription = "Quality",
                            tint = Color.White
                        )
                    }
                    DropdownMenu(
                        expanded = qualityMenuOpen,
                        onDismissRequest = { qualityMenuOpen = false },
                        containerColor = AniLabCard
                    ) {
                        qualityList.forEach { q ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        q.label,
                                        color = if (q.label == selectedQualityLabel) AniLabRed else Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                onClick = {
                                    selectedQualityLabel = q.label
                                    selectedQualityHeight = q.height
                                    qualityMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Server 1 / Server 2 pill chips matching Watch UI (both list ALL servers in current audio)
            val slot1Default = serversForTab.firstOrNull()
            val slot2Default = serversForTab.getOrNull(1)
            val hasMoreServers = serversForTab.size > 1
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("download_server_chips"),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val s1Selected = activeServerSlot == 1
                val serverChipShape = RoundedCornerShape(100.dp)
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .tvFocusGlow(shape = serverChipShape, glowColor = AniLabRed, focusedScale = 1.04f, borderWidth = 2.dp)
                            .clip(serverChipShape)
                            .background(if (s1Selected) AniLabRed else AniLabChipInactive)
                            .clickable(enabled = serversForTab.isNotEmpty()) {
                                if (!s1Selected && slot1Default != null) {
                                    activeServerSlot = 1
                                    selectedServerId = slot1Default.id
                                    onProbeOptions(firstSelectedEp, slot1Default.id, selectedTab.label)
                                } else if (serversForTab.isNotEmpty()) {
                                    slot1MenuOpen = true
                                }
                            }
                            .padding(horizontal = 14.dp)
                            .testTag("download_server_chip_1"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Server 1",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (s1Selected) Color.White else AniLabTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (hasMoreServers) {
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = AniLabIcons.KeyboardArrowDown,
                                contentDescription = "Choose Server 1",
                                tint = if (s1Selected) Color.White else AniLabTextSecondary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .tvFocusGlow(shape = CircleShape, glowColor = Color.White, focusedScale = 1.15f, borderWidth = 1.5.dp)
                                    .clickable { slot1MenuOpen = true }
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = slot1MenuOpen && serversForTab.isNotEmpty(),
                        onDismissRequest = { slot1MenuOpen = false },
                        containerColor = AniLabCard
                    ) {
                        serversForTab.forEach { srv ->
                            val isSelectedInThisSlot = activeServerSlot == 1 && srv.id == selectedServerId
                            val kindTag = when {
                                srv.kind.equals("embed", true) || srv.kind.equals("iframe", true) -> "Embed"
                                !srv.kind.equals("ondemand", true) && srv.url.isNotBlank() -> "Ready"
                                else -> ""
                            }
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = srv.name,
                                            color = if (isSelectedInThisSlot) AniLabRed else Color.White,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (kindTag.isNotEmpty()) {
                                            Text(
                                                text = kindTag,
                                                fontSize = 10.sp,
                                                color = AniLabTextMuted
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    val changed = selectedServerId != srv.id
                                    activeServerSlot = 1
                                    selectedServerId = srv.id
                                    slot1MenuOpen = false
                                    if (changed) {
                                        onProbeOptions(firstSelectedEp, srv.id, selectedTab.label)
                                    }
                                },
                                modifier = Modifier.testTag("download_server1_opt_${srv.id}")
                            )
                        }
                    }
                }

                val s2Selected = activeServerSlot == 2
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .tvFocusGlow(shape = serverChipShape, glowColor = AniLabRed, focusedScale = 1.04f, borderWidth = 2.dp)
                            .clip(serverChipShape)
                            .background(if (s2Selected) AniLabRed else AniLabChipInactive)
                            .clickable(enabled = serversForTab.isNotEmpty()) {
                                if (!s2Selected && slot2Default != null) {
                                    activeServerSlot = 2
                                    selectedServerId = slot2Default.id
                                    onProbeOptions(firstSelectedEp, slot2Default.id, selectedTab.label)
                                } else if (serversForTab.isNotEmpty()) {
                                    slot2MenuOpen = true
                                }
                            }
                            .padding(horizontal = 14.dp)
                            .testTag("download_server_chip_2"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Server 2",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (s2Selected) Color.White else AniLabTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (hasMoreServers) {
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = AniLabIcons.KeyboardArrowDown,
                                contentDescription = "Choose Server 2",
                                tint = if (s2Selected) Color.White else AniLabTextSecondary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .tvFocusGlow(shape = CircleShape, glowColor = Color.White, focusedScale = 1.15f, borderWidth = 1.5.dp)
                                    .clickable { slot2MenuOpen = true }
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = slot2MenuOpen && serversForTab.isNotEmpty(),
                        onDismissRequest = { slot2MenuOpen = false },
                        containerColor = AniLabCard
                    ) {
                        serversForTab.forEach { srv ->
                            val isSelectedInThisSlot = activeServerSlot == 2 && srv.id == selectedServerId
                            val kindTag = when {
                                srv.kind.equals("embed", true) || srv.kind.equals("iframe", true) -> "Embed"
                                !srv.kind.equals("ondemand", true) && srv.url.isNotBlank() -> "Ready"
                                else -> ""
                            }
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = srv.name,
                                            color = if (isSelectedInThisSlot) AniLabRed else Color.White,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (kindTag.isNotEmpty()) {
                                            Text(
                                                text = kindTag,
                                                fontSize = 10.sp,
                                                color = AniLabTextMuted
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    val changed = selectedServerId != srv.id
                                    activeServerSlot = 2
                                    selectedServerId = srv.id
                                    slot2MenuOpen = false
                                    if (changed) {
                                        onProbeOptions(firstSelectedEp, srv.id, selectedTab.label)
                                    }
                                },
                                modifier = Modifier.testTag("download_server2_opt_${srv.id}")
                            )
                        }
                    }
                }
            }
            val showInitialSkeleton = downloadOptions.isProbing && serversForTab.isEmpty()
            val shimmerBrush = if (downloadOptions.isProbing) rememberSkeletonShimmerBrush() else null

            if (downloadOptions.isProbing) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .testTag("download_loading_progress"),
                    color = AniLabRed,
                    trackColor = AniLabCard
                )
            }

            if (activeServerObj != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = activeServerObj.name,
                    fontSize = 11.sp,
                    color = AniLabTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Start)
                )
            } else if (showInitialSkeleton && shimmerBrush != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_server_skeleton"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(96.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmerBrush)
                    )
                    Text(
                        text = "Finding ready ${selectedTab.label} servers...",
                        fontSize = 11.sp,
                        color = AniLabTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else if (!downloadOptions.isProbing && serversForTab.isEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AniLabCard)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "No ready ${selectedTab.label} servers yet",
                        fontSize = 11.sp,
                        color = AniLabTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    val retryChipShape = RoundedCornerShape(100.dp)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .tvFocusGlow(shape = retryChipShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                            .clip(retryChipShape)
                            .background(AniLabRed)
                            .clickable {
                                selectedServerId = ""
                                onProbeOptions(firstSelectedEp, "", selectedTab.label)
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("download_retry_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Retry",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            // Multi-select Subtitles Section (locked Off on embed servers)
            val subsList = downloadOptions.subtitles
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AniLabCard)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSelectedServerEmbed) "Subtitles" else "Subtitles (Multi-Select)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = when {
                            isSelectedServerEmbed -> "Locked (Off for embed)"
                            downloadOptions.isProbing || downloadOptions.isValidatingSubtitles -> "Checking working subs..."
                            userSelectedOffSub || selectedSubtitleIds.isEmpty() -> "Off"
                            else -> "${selectedSubtitleIds.size} selected"
                        },
                        fontSize = 11.sp,
                        color = if (!isSelectedServerEmbed && (downloadOptions.isProbing || downloadOptions.isValidatingSubtitles)) {
                            AniLabRed
                        } else {
                            AniLabTextSecondary
                        }
                    )
                }
                if (!isSelectedServerEmbed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    if ((showInitialSkeleton || (downloadOptions.isProbing && subsList.size <= 1)) && shimmerBrush != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_subtitle_skeleton")
                        ) {
                            listOf(54.dp, 86.dp, 72.dp).forEach { w ->
                                Box(
                                    modifier = Modifier
                                        .width(w)
                                        .height(30.dp)
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(shimmerBrush)
                                )
                            }
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(subsList, key = { idx, s -> "${subtitleOptionUniqueKey(s, idx)}_$idx" }) { idx, sub ->
                            val isOffItem = sub.language.equals("off", ignoreCase = true)
                            val key = subtitleOptionUniqueKey(sub, idx)
                            val active = if (isOffItem) {
                                userSelectedOffSub || selectedSubtitleIds.isEmpty()
                            } else {
                                !userSelectedOffSub && key in selectedSubtitleIds
                            }
                            val subChipShape = RoundedCornerShape(100.dp)
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .tvFocusGlow(shape = subChipShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                                    .clip(subChipShape)
                                    .background(if (active) AniLabRed else AniLabChipInactive)
                                    .clickable {
                                        if (isOffItem) {
                                            userSelectedOffSub = true
                                            selectedSubtitleIds.clear()
                                        } else {
                                            userSelectedOffSub = false
                                            if (key in selectedSubtitleIds) {
                                                selectedSubtitleIds.remove(key)
                                            } else {
                                                selectedSubtitleIds.add(key)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                                    .testTag("download_sub_chip_${idx}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (active && !isOffItem) {
                                    Icon(
                                        imageVector = AniLabIcons.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                    Text(
                                        text = sub.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                    if (selectedNumbers.size > 1 && !userSelectedOffSub && selectedSubtitleIds.isNotEmpty()) {
                        val autoLangs = subsList.mapIndexedNotNull { idx, sub ->
                            val k = subtitleOptionUniqueKey(sub, idx)
                            if (!sub.language.equals("off", true) && k in selectedSubtitleIds) {
                                sub.label.substringBefore(" (").trim()
                            } else null
                        }.distinct().joinToString(", ")
                        if (autoLangs.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Batch auto-match: selects $autoLangs for all ${selectedNumbers.size} episodes",
                                fontSize = 11.sp,
                                color = AniLabTextSecondary
                            )
                        }
                    }
                }
            }

            // Direct Audio Track card (hidden when no dub and only <= 1 track)
            val audioOptions = downloadOptions.audioOptions
            if (hasDubAvailable || audioOptions.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AniLabCard)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("download_audio_track_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Audio Track",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = selectedAudioLabel,
                            fontSize = 11.sp,
                            color = AniLabTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (audioOptions.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(audioOptions, key = { idx, opt -> "dl_aud_${audioOptionUniqueKey(opt, idx)}" }) { idx, opt ->
                                val key = audioOptionUniqueKey(opt, idx)
                                val active = key == selectedAudioKey
                                val audioChipShape = RoundedCornerShape(100.dp)
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .tvFocusGlow(shape = audioChipShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                                        .clip(audioChipShape)
                                        .background(if (active) AniLabRed else AniLabChipInactive)
                                        .clickable {
                                            selectedAudioKey = key
                                            selectedAudioLabel = opt.label
                                            val targetTab = if (isDubAudioOption(opt)) AudioType.DUB else AudioType.SUB
                                            if (selectedTab != targetTab) {
                                                selectedTab = targetTab
                                                // If the currently active server already exposes multiple audio tracks (including the one just tapped),
                                                // keep it selected locally without re-probing to eliminate the 5 -> 1 -> 5 flicker.
                                                val activeServerOwnsTrack = downloadOptions.audioOptions.size > 1 &&
                                                    downloadableServers.any { it.id == selectedServerId && it.url.isNotBlank() }
                                                if (!activeServerOwnsTrack) {
                                                    val tabServer = downloadableServers.firstOrNull {
                                                        it.audioType.equals(targetTab.label, ignoreCase = true)
                                                    }
                                                    activeServerSlot = 1
                                                    if (tabServer != null) {
                                                        selectedServerId = tabServer.id
                                                        onProbeOptions(firstSelectedEp, tabServer.id, targetTab.label)
                                                    } else {
                                                        onProbeOptions(firstSelectedEp, selectedServerId, targetTab.label)
                                                    }
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                        .testTag("download_audio_chip_${idx}")
                                ) {
                                    Text(
                                        text = opt.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val isTv = LocalIsTv.current
            // 150x113dp selectable episode cards (item_select_episode.xml)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = if (isTv) 8.dp else 4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(filtered, key = { index, ep -> "dl_ep_${ep.number}_$index" }) { _, ep ->
                    val isSelected = ep.number in selectedNumbers
                    val alreadyDownloaded = ep.number in downloadedNumbers
                    val cardShape = RoundedCornerShape(12.dp)
                    val epThumbUrl = if (isTv) {
                        anime.posterKey.ifBlank { anime.bannerKey }
                    } else {
                        anime.bannerKey.ifBlank { anime.posterKey }
                    }
                    Box(
                        modifier = Modifier
                            .width(150.dp)
                            .height(113.dp)
                            .tvFocusGlow(shape = cardShape, glowColor = AniLabRed, focusedScale = 1.06f, borderWidth = 2.dp)
                            .clip(cardShape)
                            .background(AniLabCard)
                            .then(
                                if (isSelected) Modifier.border(2.dp, AniLabRed, cardShape)
                                else Modifier
                            )
                            .clickable {
                                if (isSelected) selectedNumbers.remove(ep.number)
                                else selectedNumbers.add(ep.number)
                            }
                            .testTag("download_select_ep_${ep.number}")
                    ) {
                        AsyncPosterImage(
                            posterKeyOrUrl = epThumbUrl,
                            fallbackKeyOrUrl = anime.posterKey.takeIf { it.isNotBlank() && it != epThumbUrl },
                            contentDescription = "Episode ${ep.number}",
                            targetWidthPx = 360,
                            targetHeightPx = 270,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color(0xCC121318))
                                    )
                                )
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0x55121318)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_tick_red),
                                    contentDescription = "Selected",
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Ep ${ep.number}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            if (alreadyDownloaded) {
                                Text(
                                    text = "Saved",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AniLabRed
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = AniLabButtonGray, thickness = 1.dp)
            Spacer(modifier = Modifier.height(16.dp))

            val pillBtnShape = RoundedCornerShape(100.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabButtonGray, contentColor = Color.White),
                    shape = pillBtnShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .tvFocusGlow(shape = pillBtnShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                ) {
                    Text("Cancel", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        val picked = anime.episodes.filter { it.number in selectedNumbers }
                        if (picked.isNotEmpty()) {
                            val selectedOpt = downloadOptions.audioOptions
                                .mapIndexed { idx, opt -> audioOptionUniqueKey(opt, idx) to opt }
                                .firstOrNull { (key, _) -> key == selectedAudioKey }
                                ?.second
                            val selectedOptIsDub = selectedOpt?.let(::isDubAudioOption) == true
                            val targetIsDub = selectedTab == AudioType.DUB || selectedOptIsDub
                            val effectiveAudio = if (targetIsDub) "Dub" else (selectedOpt?.label ?: selectedAudioLabel)
                            val effectiveTabLabel = if (targetIsDub) AudioType.DUB.label else AudioType.SUB.label
                            val effectiveServerId = when {
                                activeServerObj != null && activeServerObj.audioType.equals(effectiveTabLabel, ignoreCase = true) ->
                                    activeServerObj.id
                                else -> downloadableServers.firstOrNull {
                                    it.audioType.equals(effectiveTabLabel, ignoreCase = true)
                                }?.id.orEmpty()
                            }
                            val selectedTargets = if (userSelectedOffSub) {
                                emptyList()
                            } else {
                                downloadOptions.subtitles.mapIndexedNotNull { idx, opt ->
                                    val key = subtitleOptionUniqueKey(opt, idx)
                                    if (!opt.language.equals("off", true) && key in selectedSubtitleIds) {
                                        DownloadSubtitleRequest(
                                            id = key,
                                            label = opt.label,
                                            language = opt.language,
                                            url = opt.url,
                                            providerId = opt.providerId,
                                            referer = opt.referer,
                                            headers = opt.headers
                                        )
                                    } else {
                                        null
                                    }
                                }
                            }
                            onConfirmDownload(
                                picked,
                                effectiveServerId,
                                effectiveAudio,
                                if (userSelectedOffSub) "Off" else selectedSubtitleSummary,
                                selectedQualityLabel,
                                selectedQualityHeight,
                                selectedTargets,
                                firstSelectedEp
                            )
                        }
                        onDismiss()
                    },
                    enabled = selectedNumbers.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                    shape = pillBtnShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .tvFocusGlow(shape = pillBtnShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("download_confirm_button")
                ) {
                    Text("Download", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}

/**
 * Matches AniLab bottom_sheet_rating.xml
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RatingBottomSheet(
    anime: AnimeDetail,
    onDismiss: () -> Unit,
    onSubmitRating: (Int) -> Unit
) {
    var userStars by remember { mutableIntStateOf(5) }
    val outOfFive = (anime.rating / 2.0).coerceIn(1.0, 5.0)
    val bars = listOf(5 to 0.72f, 4 to 0.18f, 3 to 0.06f, 2 to 0.03f, 1 to 0.01f)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AniLabDialog,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag("rating_bottom_sheet"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Give Rating",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = AniLabButtonGray, thickness = 1.dp)
            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(0.42f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "%.1f".format(outOfFive),
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "/5",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniLabTextSecondary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(5) { idx ->
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = if (idx < outOfFive.toInt()) AniLabRed else AniLabButtonGray,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "(${anime.totalEpisodes * 84 + 312} votes)",
                        fontSize = 11.sp,
                        color = AniLabTextSecondary
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(92.dp)
                        .background(AniLabButtonGray)
                )

                Column(
                    modifier = Modifier
                        .weight(0.58f)
                        .padding(start = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    bars.forEach { (star, pct) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "$star",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.width(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            LinearProgressIndicator(
                                progress = { pct },
                                color = AniLabRed,
                                trackColor = AniLabButtonGray,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = AniLabButtonGray, thickness = 1.dp)
            Spacer(modifier = Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                (1..5).forEach { star ->
                    IconButton(
                        onClick = { userStars = star },
                        modifier = Modifier
                            .size(44.dp)
                            .tvFocusGlow(shape = CircleShape, glowColor = AniLabRed, focusedScale = 1.1f, borderWidth = 2.dp)
                    ) {
                        Icon(
                            imageVector = if (star <= userStars) Icons.Rounded.Star else AniLabIcons.StarBorder,
                            contentDescription = "Rate $star stars",
                            tint = AniLabRed,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            val rateBtnShape = RoundedCornerShape(100.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabButtonGray, contentColor = Color.White),
                    shape = rateBtnShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .tvFocusGlow(shape = rateBtnShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                ) {
                    Text("Cancel", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        onSubmitRating(userStars)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AniLabRed, contentColor = Color.White),
                    shape = rateBtnShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .tvFocusGlow(shape = rateBtnShape, glowColor = AniLabRed, focusedScale = 1.03f, borderWidth = 2.dp)
                        .testTag("rating_submit_button")
                ) {
                    Text("Submit", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
        }
    }
}

/**
 * Matches AniLab dialog_full_detail.xml
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullDetailBottomSheet(
    title: String,
    synopsis: String,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AniLabDialog,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = synopsis,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                ),
                color = Color.White
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
