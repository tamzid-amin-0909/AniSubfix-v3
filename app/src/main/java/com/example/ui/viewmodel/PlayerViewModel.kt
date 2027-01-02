package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.UserPreferences
import com.example.data.model.AnimeComment
import com.example.data.model.AudioType
import com.example.data.model.CommentReply
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.LiveChatMessage
import com.example.data.model.ServerMode
import com.example.data.model.SharedAnimeCard
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.model.VideoAspectMode
import com.example.data.model.VideoQuality
import com.example.data.local.ProfileNameValidator
import com.example.data.remote.comments.LiveChatConnection
import com.example.data.remote.comments.LiveChatEvent
import com.example.data.remote.comments.ProfanityFilter
import com.example.data.remote.comments.ReservedNameFilter
import com.example.data.remote.comments.SafeGifFilter
import com.example.data.repository.AniLabRepository
import com.example.ui.components.CommentTabMode
import com.example.util.AniLabDiagnosticLogger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@Immutable
data class PlayerVideoQualityOption(
    val id: String,
    val label: String,
    val heightPx: Int,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1
)

@Immutable
data class PlayerAudioOption(
    val id: String,
    val label: String,
    val subLabel: String = "",
    val isServerTrack: Boolean = false,
    val serverAudioType: AudioType? = null,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val isSelected: Boolean = false
)

@Immutable
data class PlayerSubtitleOption(
    val id: String,
    val label: String,
    val code: String,
    val sampleCue: String = "",
    val url: String = "",
    val providerId: String = "",
    val referer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val isEmbeddedTrack: Boolean = false,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val isOff: Boolean = false
)

@Immutable
data class PlayerUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val playerErrorMessage: String? = null,
    val isBuffering: Boolean = false,
    val stream: EpisodeStreamResponse? = null,
    val selectedServer: StreamServer? = null,
    val activeServerSlot: Int = 1,
    val slot1ServerOverride: Map<AudioType, StreamServer> = emptyMap(),
    val slot2ServerOverride: Map<AudioType, StreamServer> = emptyMap(),
    val selectedSubtitle: SubtitleTrack? = null,
    val selectedSubtitleId: String? = null,
    val selectedEmbeddedSubId: String? = null,
    val selectedAudio: AudioType = AudioType.SUB,
    val selectedQuality: VideoQuality = VideoQuality.AUTO,
    val selectedQualityId: String = "AUTO",
    val discoveredQualities: List<PlayerVideoQualityOption> = emptyList(),
    val discoveredAudioTracks: List<PlayerAudioOption> = emptyList(),
    val discoveredSubtitleTracks: List<PlayerSubtitleOption> = emptyList(),
    val hlsDiscoveredSubtitles: List<SubtitleTrack> = emptyList(),
    val selectedEmbeddedAudioId: String? = null,
    val comments: List<AnimeComment> = emptyList(),
    val likedCommentIds: Set<String> = emptySet(),
    val likedReplyIds: Set<String> = emptySet(),
    val ownCommentIds: Set<String> = emptySet(),
    val ownReplyIds: Set<String> = emptySet(),
    val commentsExtras: CommentsExtrasState = CommentsExtrasState(),
    val isPlaying: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val speedOverride: Float? = null,
    val controlsLocked: Boolean = false,
    val isFullscreen: Boolean = false,
    val volume: Float = 0.85f,
    val isMuted: Boolean = false,
    val autoPlayNext: Boolean = true,
    val skipIntroEnabled: Boolean = true,
    val aspectMode: VideoAspectMode = VideoAspectMode.FIT,
    val currentEpisodeNumber: Int = 1,
    val subtitleDelaySeconds: Float = 0f,
    val pendingSubtitleDelaySeconds: Float = 0f,
    val subtitlePrefs: UserPreferences = UserPreferences(),
    val resolvingServerId: String? = null,
    val triedServerIds: Set<String> = emptySet(),
    val userExplicitlySelectedServer: Boolean = false,
    val serverSwitchNotice: String? = null,
    val userExplicitlyDisabledSubtitle: Boolean = false,
    val failedSubtitleUrls: Set<String> = emptySet(),
    val hiddenUnverifiedSubtitleUrls: Set<String> = emptySet(),
    val isValidatingSubtitles: Boolean = false,
    val subtitleAutoFallbackAttempts: Int = 0,
    val realPlayerDurationSeconds: Int = 0,
    val awaitRealDurationForOutro: Boolean = false,
    val awaitingNewEpisodeMedia: Boolean = false
) {
    val effectiveSpeed: Float
        get() = speedOverride ?: playbackSpeed

    val effectiveDurationSeconds: Int
        get() = if (realPlayerDurationSeconds > 0) realPlayerDurationSeconds else (stream?.durationSeconds ?: 0)

    val isFindingWorkingServer: Boolean
        get() = stream != null &&
            effectiveStreamUrl == null &&
            !isUsingEmbedPlayer &&
            errorMessage == null &&
            playerErrorMessage == null

    fun effectiveIntroRange(durationSeconds: Int = effectiveDurationSeconds): IntRange? {
        if (!skipIntroEnabled || durationSeconds <= 0) return null
        val sStart = stream?.introStartSeconds
        val sEnd = stream?.introEndSeconds
        val serverRange = if (sStart != null && sEnd != null) {
            val clampedStart = sStart.coerceIn(0, durationSeconds)
            val clampedEnd = sEnd.coerceIn(clampedStart, durationSeconds)
            if (clampedEnd > clampedStart) clampedStart..clampedEnd else null
        } else {
            null
        }
        val customRange = if (subtitlePrefs.customSkipIntroEnabled) {
            val end = subtitlePrefs.customSkipIntroSeconds.coerceIn(1, durationSeconds)
            0..end
        } else {
            null
        }
        return if (subtitlePrefs.overrideServerSkip) {
            customRange ?: serverRange
        } else {
            serverRange ?: customRange
        }
    }

    fun effectiveOutroRange(durationSeconds: Int = effectiveDurationSeconds): IntRange? {
        if (!skipIntroEnabled || durationSeconds <= 0) return null
        val intro = effectiveIntroRange(durationSeconds)
        val sStart = stream?.outroStartSeconds
        val sEnd = stream?.outroEndSeconds
        val isStaleShortServerOutro = sEnd != null &&
            durationSeconds >= 2100 &&
            sEnd < (durationSeconds * 0.65).toInt()
        val isServerOutroBeforeIntro = intro != null &&
            sStart != null &&
            sEnd != null &&
            (sStart < intro.last || sEnd <= intro.first)
        val serverRange = if (sStart != null && sEnd != null && !isStaleShortServerOutro && !isServerOutroBeforeIntro) {
            val clampedStart = sStart.coerceIn(0, durationSeconds)
            val clampedEnd = sEnd.coerceIn(clampedStart, durationSeconds)
            if (clampedEnd > clampedStart) clampedStart..clampedEnd else null
        } else {
            null
        }
        val canComputeCustomFromEnd = !awaitRealDurationForOutro || realPlayerDurationSeconds > 0 || isUsingEmbedPlayer
        val customRange = if (subtitlePrefs.customSkipOutroEnabled && canComputeCustomFromEnd) {
            val offset = subtitlePrefs.customSkipOutroSeconds.coerceIn(1, durationSeconds)
            val start = (durationSeconds - offset).coerceAtLeast(0)
            if (durationSeconds > start) start..durationSeconds else null
        } else {
            null
        }
        val resolved = if (subtitlePrefs.overrideServerSkip) {
            customRange ?: serverRange
        } else {
            serverRange ?: customRange
        } ?: return null

        // Never allow an outro range that starts before or overlaps the intro
        if (intro != null && (resolved.first < intro.last || resolved.last <= intro.first)) {
            return null
        }
        return resolved
    }

    fun serversForAudio(audio: AudioType = selectedAudio): List<StreamServer> {
        val matching = stream?.servers?.filter {
            it.audioType.equals(audio.label, ignoreCase = true)
        }.orEmpty()
        if (matching.size <= 1) return matching
        val prefLang = if (audio == AudioType.DUB) subtitlePrefs.preferredDubLanguage.trim() else ""
        val isRxPool = matching.any {
            it.isAdult && it.url.isNotBlank() && !it.kind.equals("ondemand", ignoreCase = true)
        } || stream?.animeId?.let { id ->
            val summary = com.example.data.remote.anilist.AniListMapper.peekSummary(id)
            summary?.isAdult == true ||
                summary?.ageRating?.startsWith("Rx", ignoreCase = true) == true ||
                summary?.genres?.any { it.equals("Hentai", true) || it.equals("Erotica", true) } == true
        } == true
        return matching.withIndex()
            .sortedWith(
                compareBy<IndexedValue<StreamServer>> { (_, srv) ->
                    val isReadyDirect = srv.url.isNotBlank() &&
                        !srv.kind.equals("ondemand", ignoreCase = true) &&
                        !srv.kind.equals("embed", ignoreCase = true) &&
                        !srv.kind.equals("iframe", ignoreCase = true)
                    when {
                        srv.id in triedServerIds -> 4
                        isReadyDirect && !isRxPool &&
                            com.example.data.remote.providers.ProviderCatalog.isMiruroServer(srv.providerId, srv.name) -> 0
                        isReadyDirect -> 1
                        !srv.kind.equals("ondemand", ignoreCase = true) -> 2
                        else -> 3
                    }
                }
                    .thenBy { (_, srv) ->
                        if (isRxPool) {
                            com.example.data.remote.providers.ProviderCatalog.rxPriorityIndex(srv.providerId)
                        } else {
                            0
                        }
                    }
                    .thenBy { (_, srv) ->
                        if (audio == AudioType.DUB && prefLang.isNotBlank()) dubPreferenceRank(srv, prefLang) else 1
                    }
                    .thenBy { it.index }
            )
            .map { it.value }
    }

    private fun dubPreferenceRank(server: StreamServer, preferredLang: String): Int {
        val pref = preferredLang.trim().lowercase()
        if (pref.isBlank()) return 1
        val declared = com.example.data.remote.providers.ProviderCatalog
            .findById(server.providerId)
            ?.declaredLanguage
            .orEmpty()
            .lowercase()
        val haystack = "${server.name} ${server.quality} ${server.audioCode} $declared".lowercase()
        if (haystack.contains(pref)) return 0
        if (pref == "english" || pref == "eng" || pref == "en") {
            val isExplicitlyNonEnglish = declared.isNotBlank() ||
                haystack.contains("hindi") ||
                haystack.contains("spanish") ||
                haystack.contains("español") ||
                haystack.contains("arabic") ||
                haystack.contains("french") ||
                haystack.contains("german") ||
                haystack.contains("portuguese") ||
                haystack.contains("italian") ||
                haystack.contains("russian")
            return if (isExplicitlyNonEnglish) 2 else 1
        }
        return 1
    }

    fun serversForSlot1(audio: AudioType = selectedAudio): List<StreamServer> {
        return serversForAudio(audio)
    }

    fun serversForSlot2(audio: AudioType = selectedAudio): List<StreamServer> {
        return serversForAudio(audio)
    }

    fun serverForSlot1(audio: AudioType = selectedAudio): StreamServer? {
        val pool = serversForSlot1(audio)
        if (audio == selectedAudio && activeServerSlot == 1 && selectedServer != null && pool.any { it.id == selectedServer.id }) {
            return selectedServer
        }
        val override = slot1ServerOverride[audio]
        return if (override != null && pool.any { it.id == override.id }) {
            override
        } else {
            pool.firstOrNull()
        }
    }

    fun serverForSlot2(audio: AudioType = selectedAudio): StreamServer? {
        val pool = serversForSlot2(audio)
        if (audio == selectedAudio && activeServerSlot == 2 && selectedServer != null && pool.any { it.id == selectedServer.id }) {
            return selectedServer
        }
        val override = slot2ServerOverride[audio]
        return if (override != null && pool.any { it.id == override.id }) {
            override
        } else {
            pool.getOrNull(1) ?: pool.firstOrNull()
        }
    }

    val activeServerSlotIndex: Int
        get() = when {
            activeServerSlot == 2 -> 2
            selectedServer != null &&
                slot2ServerOverride[selectedAudio]?.id == selectedServer.id &&
                slot1ServerOverride[selectedAudio]?.id != selectedServer.id -> 2
            else -> activeServerSlot
        }

    fun applyProgressiveStreamUpdate(updated: EpisodeStreamResponse): Pair<PlayerUiState, Boolean> {
        val curStream = stream ?: return this to false
        if (curStream.episodeNumber != updated.episodeNumber) return this to false

        val rawMergedServers = (updated.servers + curStream.servers)
            .distinctBy { "${it.id}_${it.audioCode}_${it.url.ifBlank { it.name }}" }
        val resolvedProviderAudioKeys = rawMergedServers
            .filter { !it.kind.equals("ondemand", ignoreCase = true) && it.url.isNotBlank() }
            .map { "${it.providerId.lowercase()}:${it.audioCode.lowercase()}" }
            .toSet()
        val mergedServers = rawMergedServers.filterNot { srv ->
            srv.kind.equals("ondemand", ignoreCase = true) &&
                "${srv.providerId.lowercase()}:${srv.audioCode.lowercase()}" in resolvedProviderAudioKeys
        }
        val preservedOfflineSubs = curStream.subtitles.filter {
            it.url.startsWith("file://", ignoreCase = true) ||
                it.code.equals("OFFLINE_SUB", ignoreCase = true)
        }
        val updatedNonOff = updated.subtitles.filter { !it.code.equals("OFF", true) }
        val mergedSubs = (preservedOfflineSubs +
            (if (updatedNonOff.isNotEmpty() || updated.isResolutionComplete) {
                updatedNonOff
            } else {
                curStream.subtitles.filter { !it.code.equals("OFF", true) }
            }) +
            hlsDiscoveredSubtitles +
            listOf(SubtitleTrack(language = "Off", code = "OFF", sampleCue = "", url = "")))
            .distinctBy { if (it.code.equals("OFF", true)) "OFF" else it.url.trim().ifBlank { "${it.code}|${it.language}" } }

        val preservedDuration = if (realPlayerDurationSeconds > 0) {
            realPlayerDurationSeconds
        } else {
            curStream.durationSeconds
        }
        val nextTotal = maxOf(curStream.totalAvailableEpisodes, updated.totalAvailableEpisodes)
        val nextEpNum = if (curStream.episodeNumber < nextTotal) curStream.episodeNumber + 1 else updated.nextEpisodeNumber
        val prevEpNum = if (curStream.episodeNumber > 1) curStream.episodeNumber - 1 else updated.prevEpisodeNumber
        val nextStream = curStream.copy(
            servers = mergedServers,
            subtitles = mergedSubs,
            durationSeconds = preservedDuration,
            totalAvailableEpisodes = nextTotal,
            prevEpisodeNumber = prevEpNum,
            nextEpisodeNumber = nextEpNum,
            introStartSeconds = curStream.introStartSeconds ?: updated.introStartSeconds,
            introEndSeconds = curStream.introEndSeconds ?: updated.introEndSeconds,
            outroStartSeconds = curStream.outroStartSeconds ?: updated.outroStartSeconds,
            outroEndSeconds = curStream.outroEndSeconds ?: updated.outroEndSeconds,
            isResolutionComplete = updated.isResolutionComplete
        )

        val curSelected = selectedServer
        if (userExplicitlySelectedServer && curSelected != null) {
            val matchingDirectForSameServer = if (curSelected.kind.equals("ondemand", true) || curSelected.url.isBlank()) {
                mergedServers.firstOrNull {
                    it.providerId.equals(curSelected.providerId, ignoreCase = true) &&
                        it.audioType.equals(curSelected.audioType, ignoreCase = true) &&
                        it.url.isNotBlank() &&
                        !it.kind.equals("ondemand", ignoreCase = true)
                }
            } else {
                null
            }
            if (matchingDirectForSameServer != null) {
                val resolvedAudio = if (matchingDirectForSameServer.audioType.equals("Dub", true)) AudioType.DUB else AudioType.SUB
                val isEmbed = matchingDirectForSameServer.kind.equals("embed", true) ||
                    matchingDirectForSameServer.kind.equals("iframe", true)
                val synced = withSlotOverrideSynced(
                    streamToCheck = nextStream,
                    target = matchingDirectForSameServer,
                    audio = resolvedAudio,
                    clearServer = curSelected
                )
                return synced.copy(
                    stream = nextStream,
                    selectedServer = matchingDirectForSameServer,
                    selectedAudio = resolvedAudio,
                    resolvingServerId = null,
                    isBuffering = false,
                    playerErrorMessage = null,
                    awaitRealDurationForOutro = realPlayerDurationSeconds <= 0 && !isEmbed
                ) to true
            }
            return copy(stream = nextStream) to false
        }

        val desiredAudio = selectedAudio
        val needAutoSelectServer = curSelected == null ||
            curSelected.kind.equals("ondemand", ignoreCase = true) ||
            curSelected.url.isBlank()

        if (needAutoSelectServer) {
            val rankedAudio = copy(stream = nextStream).serversForAudio(desiredAudio)
            val readyInDesired = rankedAudio.firstOrNull {
                it.url.isNotBlank() &&
                    !it.kind.equals("ondemand", true) &&
                    !it.kind.equals("embed", true) &&
                    !it.kind.equals("iframe", true)
            } ?: rankedAudio.firstOrNull {
                it.url.isNotBlank() && !it.kind.equals("ondemand", true)
            }
            val waitForDub = desiredAudio == AudioType.DUB &&
                readyInDesired == null &&
                !updated.isResolutionComplete

            val readyDirect = readyInDesired ?: if (!waitForDub) {
                mergedServers.firstOrNull {
                    it.url.isNotBlank() &&
                        !it.kind.equals("ondemand", true) &&
                        !it.kind.equals("embed", true) &&
                        !it.kind.equals("iframe", true) &&
                        com.example.data.remote.providers.ProviderCatalog.isMiruroServer(it.providerId, it.name)
                } ?: mergedServers.firstOrNull {
                    it.url.isNotBlank() &&
                        !it.kind.equals("ondemand", true) &&
                        !it.kind.equals("embed", true) &&
                        !it.kind.equals("iframe", true)
                }
            } else {
                null
            }
            if (readyDirect != null) {
                val resolvedAudio = if (readyDirect.audioType.equals("Dub", true)) AudioType.DUB else AudioType.SUB
                val isEmbed = readyDirect.kind.equals("embed", true) || readyDirect.kind.equals("iframe", true)
                val synced = withSlotOverrideSynced(
                    streamToCheck = nextStream,
                    target = readyDirect,
                    audio = resolvedAudio,
                    clearServer = curSelected
                )
                return synced.copy(
                    stream = nextStream,
                    selectedServer = readyDirect,
                    selectedAudio = resolvedAudio,
                    resolvingServerId = null,
                    isBuffering = false,
                    playerErrorMessage = null,
                    awaitRealDurationForOutro = realPlayerDurationSeconds <= 0 && !isEmbed
                ) to true
            } else if (updated.isResolutionComplete) {
                val fallbackAny = rankedAudio.firstOrNull() ?: mergedServers.firstOrNull()
                if (fallbackAny != null) {
                    val fallbackAudio = if (fallbackAny.audioType.equals("Dub", true)) AudioType.DUB else AudioType.SUB
                    val synced = withSlotOverrideSynced(
                        streamToCheck = nextStream,
                        target = fallbackAny,
                        audio = fallbackAudio,
                        clearServer = curSelected
                    )
                    return synced.copy(stream = nextStream, selectedServer = fallbackAny, selectedAudio = fallbackAudio) to false
                } else {
                    return copy(
                        stream = nextStream,
                        playerErrorMessage = "No working stream found for Episode ${updated.episodeNumber}."
                    ) to false
                }
            }
        }
        return copy(stream = nextStream) to false
    }

    internal fun withSlotOverrideSynced(
        streamToCheck: EpisodeStreamResponse? = stream,
        target: StreamServer,
        audio: AudioType,
        clearServer: StreamServer? = null,
        targetSlot: Int = activeServerSlotIndex
    ): PlayerUiState {
        var nextSlot1 = slot1ServerOverride
        var nextSlot2 = slot2ServerOverride
        if (clearServer != null) {
            if (nextSlot1[audio]?.id == clearServer.id) nextSlot1 = nextSlot1 - audio
            if (nextSlot2[audio]?.id == clearServer.id) nextSlot2 = nextSlot2 - audio
        }
        if (targetSlot == 2) {
            if (nextSlot1[audio]?.id == target.id) nextSlot1 = nextSlot1 - audio
            nextSlot2 = nextSlot2 + (audio to target)
        } else {
            if (nextSlot2[audio]?.id == target.id) nextSlot2 = nextSlot2 - audio
            nextSlot1 = nextSlot1 + (audio to target)
        }
        return copy(
            activeServerSlot = targetSlot,
            slot1ServerOverride = nextSlot1,
            slot2ServerOverride = nextSlot2
        )
    }

    val activeServerPillLabel: String
        get() = "Server S$activeServerSlotIndex"

    val hasDubOnServer: Boolean
        get() = stream?.servers?.any { it.audioType.equals("Dub", ignoreCase = true) } == true ||
            discoveredAudioTracks.any {
                val hay = "${it.label} ${it.subLabel}".lowercase()
                hay.contains("english") || hay.contains("eng") || hay.contains("dub") ||
                    it.subLabel.substringBefore(" •").trim().equals("en", ignoreCase = true)
            }

    val isUsingEmbedPlayer: Boolean
        get() {
            val selected = selectedServer ?: return false
            return selected.url.isNotBlank() &&
                (selected.kind.equals("embed", ignoreCase = true) ||
                    selected.kind.equals("iframe", ignoreCase = true))
        }

    val effectiveStreamUrl: String?
        get() {
            val selected = selectedServer
            if (selected != null) {
                if (selected.kind.equals("ondemand", ignoreCase = true) ||
                    selected.kind.equals("embed", ignoreCase = true) ||
                    selected.kind.equals("iframe", ignoreCase = true) ||
                    selected.url.isBlank()
                ) {
                    return null
                }
                return selected.url
            }
            return stream?.servers?.firstOrNull {
                (it.id.startsWith("offline_") || it.url.startsWith("file://", ignoreCase = true)) &&
                    it.url.isNotBlank()
            }?.url ?: stream?.servers?.firstOrNull {
                it.url.isNotBlank() &&
                    !it.kind.equals("iframe", ignoreCase = true) &&
                    !it.kind.equals("embed", ignoreCase = true) &&
                    !it.kind.equals("ondemand", ignoreCase = true)
            }?.url
        }

    val effectiveReferer: String
        get() = selectedServer?.referer?.ifBlank { null }
            ?: selectedServer?.extraHeaders?.entries?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value?.ifBlank { null }
            ?: ""

    val effectiveHeaders: Map<String, String>
        get() = buildMap {
            val srv = selectedServer
            if (srv != null) {
                srv.extraHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) put(k, v)
                }
                if (srv.referer.isNotBlank() && keys.none { it.equals("Referer", ignoreCase = true) }) {
                    put("Referer", srv.referer)
                }
            }
            val ref = entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            if (!ref.isNullOrBlank() && keys.none { it.equals("Origin", ignoreCase = true) }) {
                runCatching {
                    val uri = java.net.URI(ref)
                    if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
                        put("Origin", "${uri.scheme}://${uri.host}")
                    }
                }
            }
        }

    val effectiveSubtitleReferer: String
        get() {
            val sub = selectedSubtitle
            val subRef = sub?.referer?.trim().orEmpty().ifBlank {
                sub?.headers?.entries?.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value?.trim().orEmpty()
            }
            if (subRef.isNotBlank()) return subRef
            val sameProvider = sub == null || sub.providerId.isBlank() ||
                sub.providerId.equals(selectedServer?.providerId, ignoreCase = true)
            return if (sameProvider) effectiveReferer else ""
        }

    val effectiveSubtitleHeaders: Map<String, String>
        get() = buildMap {
            val sub = selectedSubtitle
            if (sub != null && (sub.headers.isNotEmpty() || sub.referer.isNotBlank())) {
                sub.headers.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) put(k, v)
                }
                if (sub.referer.isNotBlank() && keys.none { it.equals("Referer", ignoreCase = true) }) {
                    put("Referer", sub.referer)
                }
            } else {
                val sameProvider = sub == null || sub.providerId.isBlank() ||
                    sub.providerId.equals(selectedServer?.providerId, ignoreCase = true)
                if (sameProvider) {
                    putAll(effectiveHeaders)
                }
            }
            val ref = entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            if (!ref.isNullOrBlank() && keys.none { it.equals("Origin", ignoreCase = true) }) {
                runCatching {
                    val uri = java.net.URI(ref)
                    if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
                        put("Origin", "${uri.scheme}://${uri.host}")
                    }
                }
            }
        }

    val availableQualityOptions: List<PlayerVideoQualityOption>
        get() {
            if (discoveredQualities.isNotEmpty()) {
                return discoveredQualities
            }
            val serverHeights = stream?.servers
                ?.mapNotNull { srv ->
                    srv.quality.filter { it.isDigit() }.toIntOrNull()?.takeIf { it > 0 }
                }
                ?.distinct()
                ?.sortedDescending()
                ?: emptyList()
            val heights = if (serverHeights.isNotEmpty()) serverHeights else listOf(1080, 720, 480, 360)
            return listOf(PlayerVideoQualityOption(id = "AUTO", label = "AUTO", heightPx = 0)) +
                heights.map { h ->
                    PlayerVideoQualityOption(
                        id = "H_$h",
                        label = if (h >= 2160) "4K (${h}P)" else "${h}P",
                        heightPx = h
                    )
                }
        }

    val availableAudioOptions: List<PlayerAudioOption>
        get() {
            val list = mutableListOf<PlayerAudioOption>()
            val hasServerSub = stream?.servers?.any { it.audioType.equals("Sub", ignoreCase = true) } == true
            val hasServerDub = stream?.servers?.any { it.audioType.equals("Dub", ignoreCase = true) } == true || hasDubOnServer

            if (hasServerSub) {
                list += PlayerAudioOption(
                    id = "SERVER_SUB",
                    label = "Sub (Japanese)",
                    subLabel = "Server Audio",
                    isServerTrack = true,
                    serverAudioType = AudioType.SUB,
                    isSelected = selectedEmbeddedAudioId == null && selectedAudio == AudioType.SUB
                )
            }
            if (hasServerDub) {
                list += PlayerAudioOption(
                    id = "SERVER_DUB",
                    label = "Dub",
                    subLabel = "Server Audio",
                    isServerTrack = true,
                    serverAudioType = AudioType.DUB,
                    isSelected = selectedEmbeddedAudioId == null && selectedAudio == AudioType.DUB
                )
            }
            discoveredAudioTracks.forEach { embedded ->
                list += embedded.copy(
                    isSelected = selectedEmbeddedAudioId == embedded.id ||
                        (selectedEmbeddedAudioId == null && embedded.isSelected && list.none { it.isSelected })
                )
            }
            return list
        }

    val availableSubtitleOptions: List<PlayerSubtitleOption>
        get() {
            val options = mutableListOf<PlayerSubtitleOption>()
            val onlyEnJa = subtitlePrefs.onlyEnglishAndJapaneseSubs
            val serverSubs = com.example.data.player.VttSubtitleParser
                .filterSubtitlesForMenu(stream?.subtitles.orEmpty(), onlyEnJa)
                .filter { track ->
                    if (com.example.data.player.VttSubtitleParser.isOfflineTrack(track)) {
                        true
                    } else {
                        val raw = track.url.trim()
                        val norm = com.example.data.player.VttSubtitleParser.normalizeSubtitleUrl(raw)
                        val isFailed = raw in failedSubtitleUrls || norm in failedSubtitleUrls
                        val isHiddenUnverified = raw in hiddenUnverifiedSubtitleUrls || norm in hiddenUnverifiedSubtitleUrls
                        !isFailed && !isHiddenUnverified
                    }
                }
                .distinctBy { it.url.trim().ifBlank { "${it.code}|${it.language}|${System.identityHashCode(it)}" } }

            val totalCounts = HashMap<String, Int>()
            serverSubs.forEach { track ->
                val rawLabel = track.language.trim().ifBlank { track.code.ifBlank { "Subtitle" } }
                val key = rawLabel.lowercase()
                totalCounts[key] = (totalCounts[key] ?: 0) + 1
            }
            val labelCounts = HashMap<String, Int>()
            serverSubs.forEach { track ->
                val rawLabel = track.language.trim().ifBlank { track.code.ifBlank { "Subtitle" } }
                val key = rawLabel.lowercase()
                val provLabel = if (track.providerId.isNotBlank() && (totalCounts[key] ?: 0) > 1) {
                    com.example.data.remote.providers.ProviderCatalog.findById(track.providerId)?.displayName
                        ?: track.providerId.replaceFirstChar { it.uppercase() }
                } else {
                    ""
                }
                val baseDisplay = if (provLabel.isNotBlank()) "$rawLabel ($provLabel)" else rawLabel
                val baseKey = baseDisplay.lowercase()
                val seen = (labelCounts[baseKey] ?: 0) + 1
                labelCounts[baseKey] = seen
                val displayLabel = if (seen == 1) baseDisplay else "$baseDisplay ($seen)"
                options += PlayerSubtitleOption(
                    id = buildServerSubtitleOptionId(track),
                    label = displayLabel,
                    code = track.code,
                    sampleCue = track.sampleCue,
                    url = track.url,
                    providerId = track.providerId,
                    referer = track.referer,
                    headers = track.headers,
                    isEmbeddedTrack = false,
                    isOff = false
                )
            }
            val embeddedCandidates = if (onlyEnJa) {
                val enJaEmb = discoveredSubtitleTracks.filter {
                    com.example.data.player.VttSubtitleParser.isEnglishOrJapaneseSubtitle(it.label, it.code)
                }
                if (enJaEmb.isNotEmpty() || options.isNotEmpty()) enJaEmb else discoveredSubtitleTracks
            } else {
                discoveredSubtitleTracks
            }
            embeddedCandidates.forEach { embedded ->
                val duplicate = options.any {
                    it.label.equals(embedded.label, ignoreCase = true) ||
                        (it.url.isNotBlank() && it.url == embedded.url)
                }
                if (!duplicate) {
                    options += embedded
                }
            }
            options += PlayerSubtitleOption(
                id = "SUB_OFF",
                label = "Off",
                code = "OFF",
                isOff = true
            )
            return options
        }
}

internal fun buildServerSubtitleOptionId(track: SubtitleTrack): String {
    val urlKey = track.url.trim()
    val rawKey = if (urlKey.isNotBlank()) urlKey else "${track.providerId}|${track.code}|${track.language}"
    val hash = rawKey.hashCode().toUInt().toString(16)
    val prov = track.providerId.ifBlank { "src" }.lowercase()
    val code = track.code.ifBlank { "SUB" }.uppercase()
    return "SRV_${prov}_${code}_$hash"
}

class PlayerViewModel(
    private val repository: AniLabRepository,
    private val animeId: String,
    initialEpisodeNumber: Int,
    private val fromDownloads: Boolean = false,
    private val fromContinue: Boolean = false
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PlayerUiState(
            selectedAudio = repository.defaultAudioForPlatform(),
            currentEpisodeNumber = initialEpisodeNumber
        )
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var preMuteVolume: Float = 0.85f

    private val _positionSeconds = MutableStateFlow(0)
    val positionSeconds: StateFlow<Int> = _positionSeconds.asStateFlow()

    private val _seekCommands = MutableSharedFlow<Int>(extraBufferCapacity = 16)
    val seekCommands: SharedFlow<Int> = _seekCommands.asSharedFlow()

    val mediaOkHttpClient: OkHttpClient
        get() = repository.mediaOkHttpClient

    private var loadJob: Job? = null
    private var resolveServerJob: Job? = null
    private var subtitleValidationJob: Job? = null
    private var liveChatConnection: LiveChatConnection? = null
    private var gifFetchJob: Job? = null
    private var animeCommentsLoaded = false
    private var animeCommentsLoading = false
    private var validatedEpisodeNum: Int = -1
    private var validatedCandidateUrls: Set<String> = emptySet()
    private var lastSavedPosition = -1
    private val seekGuard = SeekProgressGuard()
    @Volatile
    private var continueEpisodeSnapshot: Pair<Int, Set<Int>>? = null
    @Volatile
    private var preferredSessionAudio: AudioType? = null

    init {
        viewModelScope.launch {
            repository.isGifAllow.collect { allowed ->
                _uiState.update {
                    it.copy(commentsExtras = it.commentsExtras.copy(isGifAllow = allowed))
                }
            }
        }
        viewModelScope.launch {
            repository.showBranding.collect { enabled ->
                _uiState.update {
                    it.copy(commentsExtras = it.commentsExtras.copy(showBranding = enabled))
                }
            }
        }
        viewModelScope.launch {
            repository.preferencesFlow.collect { prefs ->
                _uiState.update {
                    it.copy(
                        autoPlayNext = prefs.autoPlayNext,
                        skipIntroEnabled = prefs.skipIntroEnabled,
                        subtitlePrefs = prefs,
                        commentsExtras = it.commentsExtras.copy(
                            profileDisplayName = prefs.displayName,
                            selectedAvatarUrl = prefs.commentAvatarUrl,
                            selectedAvatarName = prefs.commentAvatarName
                        )
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.liveStreamUpdates.collect { updated ->
                if (updated.animeId != animeId || updated.episodeNumber != _uiState.value.currentEpisodeNumber) {
                    return@collect
                }
                mergeProgressiveStreamUpdate(updated)
            }
        }
        loadEpisode(initialEpisodeNumber)
        loadAnimeCommentsIfNeeded()
        if (repository.isDeviceOnline() || fromContinue || fromDownloads) {
            refreshEpisodesInBackgroundFromContinue()
        }
    }

    private fun refreshEpisodesInBackgroundFromContinue() {
        viewModelScope.launch {
            if (!repository.isDeviceOnline()) return@launch
            val fresh = repository.checkAndRefreshEpisodesIfChanged(animeId) ?: return@launch
            val freshTotal = maxOf(fresh.anime.episodes.size, fresh.anime.totalEpisodes).coerceAtLeast(1)
            val freshFillers = fresh.anime.episodes.filter { it.isFiller }.map { it.number }.toSet()
            continueEpisodeSnapshot = freshTotal to freshFillers
            _uiState.update { state ->
                applyContinueEpisodeSnapshotIfChanged(state, freshTotal, freshFillers)
            }
        }
    }

    internal fun applyContinueEpisodeSnapshotIfChanged(
        state: PlayerUiState,
        freshTotal: Int,
        freshFillers: Set<Int>
    ): PlayerUiState {
        val curStream = state.stream ?: return state
        val curEp = curStream.episodeNumber
        val expectedTotal = maxOf(freshTotal, curEp).coerceAtLeast(1)
        val expectedPrev = if (curEp > 1) curEp - 1 else null
        val expectedNext = if (curEp < expectedTotal) curEp + 1 else null
        if (curStream.totalAvailableEpisodes == expectedTotal &&
            curStream.fillerEpisodes == freshFillers &&
            curStream.prevEpisodeNumber == expectedPrev &&
            curStream.nextEpisodeNumber == expectedNext
        ) {
            return state
        }
        return state.copy(
            stream = curStream.copy(
                totalAvailableEpisodes = expectedTotal,
                prevEpisodeNumber = expectedPrev,
                nextEpisodeNumber = expectedNext,
                fillerEpisodes = freshFillers
            )
        )
    }

    fun loadEpisode(episodeNumber: Int) {
        val prevState = _uiState.value
        val existingStream = prevState.stream
        val isInitialLoad = existingStream == null
        val isEpisodeSwitch = existingStream != null && existingStream.episodeNumber != episodeNumber
        if (isEpisodeSwitch && !prevState.awaitingNewEpisodeMedia && existingStream != null && existingStream.episodeNumber == prevState.currentEpisodeNumber) {
            saveProgressSnapshot(
                stream = existingStream,
                positionSec = _positionSeconds.value,
                durationSec = prevState.effectiveDurationSeconds,
                audio = prevState.selectedAudio
            )
        }

        loadJob?.cancel()
        resolveServerJob?.cancel()
        subtitleValidationJob?.cancel()
        validatedEpisodeNum = -1
        validatedCandidateUrls = emptySet()
        seekGuard.clear()
        _positionSeconds.value = 0
        lastSavedPosition = -1

        loadJob = viewModelScope.launch {
            val keepUserDisabledSub = !isInitialLoad && _uiState.value.userExplicitlyDisabledSubtitle

            // Instant UI switch without blocking loading overlay when changing episodes, while clearing stale media/duration
            _uiState.update { cur ->
                val clearedStream = if (isEpisodeSwitch && cur.stream != null) {
                    val placeholderSpecs = com.example.data.remote.providers.ProviderCatalog
                        .serversForSettings(true)
                        .take(10)
                    val placeholders = buildList {
                        placeholderSpecs.filter { it.supportsSub }.forEach { spec ->
                            add(
                                StreamServer(
                                    id = "ondemand_${spec.id}_sub",
                                    name = spec.label,
                                    quality = "On-Demand",
                                    audioType = "Sub",
                                    latencyMs = spec.priority * 15,
                                    kind = "ondemand",
                                    url = "",
                                    providerId = spec.id,
                                    audioCode = "sub",
                                    isAdult = spec.isAdult
                                )
                            )
                        }
                        if (cur.hasDubOnServer) {
                            placeholderSpecs.filter { it.supportsDub }.forEach { spec ->
                                add(
                                    StreamServer(
                                        id = "ondemand_${spec.id}_dub",
                                        name = spec.label,
                                        quality = "On-Demand",
                                        audioType = "Dub",
                                        latencyMs = spec.priority * 15 + 5,
                                        kind = "ondemand",
                                        url = "",
                                        providerId = spec.id,
                                        audioCode = "dub",
                                        isAdult = spec.isAdult
                                    )
                                )
                            }
                        }
                    }
                    cur.stream.copy(
                        episodeNumber = episodeNumber,
                        episodeTitle = "Episode $episodeNumber",
                        servers = placeholders,
                        subtitles = emptyList(),
                        introStartSeconds = null,
                        introEndSeconds = null,
                        outroStartSeconds = null,
                        outroEndSeconds = null,
                        isResolutionComplete = false
                    )
                } else {
                    cur.stream
                }
                cur.copy(
                    isLoading = isInitialLoad,
                    errorMessage = null,
                    playerErrorMessage = null,
                    stream = clearedStream,
                    selectedServer = if (isEpisodeSwitch) null else cur.selectedServer,
                    selectedSubtitle = if (isEpisodeSwitch) null else cur.selectedSubtitle,
                    resolvingServerId = null,
                    triedServerIds = emptySet(),
                    userExplicitlySelectedServer = false,
                    serverSwitchNotice = null,
                    failedSubtitleUrls = emptySet(),
                    hiddenUnverifiedSubtitleUrls = emptySet(),
                    isValidatingSubtitles = false,
                    subtitleAutoFallbackAttempts = 0,
                    userExplicitlyDisabledSubtitle = keepUserDisabledSub,
                    discoveredQualities = emptyList(),
                    discoveredAudioTracks = emptyList(),
                    discoveredSubtitleTracks = emptyList(),
                    hlsDiscoveredSubtitles = emptyList(),
                    selectedEmbeddedAudioId = null,
                    selectedEmbeddedSubId = null,
                    selectedSubtitleId = null,
                    currentEpisodeNumber = episodeNumber,
                    realPlayerDurationSeconds = 0,
                    awaitRealDurationForOutro = true,
                    awaitingNewEpisodeMedia = true
                )
            }

            val prefs = repository.preferencesFlow.first()
            repository.syncInterceptorMode(prefs.serverMode)
            val savedProgress = repository.observeAnimeProgress(animeId).first()

            _uiState.update {
                it.copy(
                    selectedAudio = if (existingStream == null && preferredSessionAudio == null && !fromDownloads) {
                        prefs.defaultAudioType
                    } else {
                        it.selectedAudio
                    },
                    autoPlayNext = prefs.autoPlayNext,
                    skipIntroEnabled = prefs.skipIntroEnabled,
                    selectedQuality = prefs.defaultQuality,
                    selectedQualityId = when (prefs.defaultQuality) {
                        VideoQuality.AUTO -> "AUTO"
                        VideoQuality.P1080 -> "H_1080"
                        VideoQuality.P720 -> "H_720"
                        VideoQuality.P480 -> "H_480"
                        VideoQuality.P360 -> "H_360"
                    },
                    subtitlePrefs = prefs
                )
            }

            val streamStartMs = System.nanoTime() / 1_000_000L
            AniLabDiagnosticLogger.logWatchingEpisode(
                "EPISODE_LOAD_START",
                "animeId=$animeId ep=$episodeNumber fromDownloads=$fromDownloads"
            )
            repository.getEpisodeStream(
                animeId = animeId,
                episodeNumber = episodeNumber,
                preferOfflineOnly = fromDownloads
            )
                .onSuccess { stream ->
                    val elapsedMs = (System.nanoTime() / 1_000_000L) - streamStartMs
                    val offlineAny = stream.servers.firstOrNull {
                        it.id.startsWith("offline_") || it.url.startsWith("file://", ignoreCase = true)
                    }
                    val hasDub = stream.servers.any { it.audioType.equals("Dub", ignoreCase = true) }
                    val desiredAudio = preferredSessionAudio ?: when {
                        existingStream != null -> _uiState.value.selectedAudio
                        offlineAny != null -> if (offlineAny.audioType.equals("Dub", ignoreCase = true)) AudioType.DUB else AudioType.SUB
                        prefs.defaultAudioType == AudioType.DUB -> AudioType.DUB
                        else -> AudioType.SUB
                    }
                    if (preferredSessionAudio == null && (offlineAny != null || desiredAudio == AudioType.DUB || existingStream == null)) {
                        preferredSessionAudio = desiredAudio
                    }
                    val effectiveAudio = when {
                        desiredAudio == AudioType.DUB && (hasDub || !stream.isResolutionComplete) -> AudioType.DUB
                        desiredAudio == AudioType.DUB && !hasDub && stream.isResolutionComplete -> AudioType.SUB
                        else -> desiredAudio
                    }
                    val audioServers = PlayerUiState(
                        stream = stream,
                        subtitlePrefs = prefs
                    ).serversForAudio(effectiveAudio)
                    val offlineMatchingAudio = audioServers.firstOrNull {
                        it.id.startsWith("offline_") || it.url.startsWith("file://", ignoreCase = true)
                    }
                    val preferredSlot1 = _uiState.value.slot1ServerOverride[effectiveAudio]?.let { prev ->
                        audioServers.firstOrNull {
                            (it.id == prev.id || (it.providerId.isNotBlank() && it.providerId == prev.providerId)) &&
                                it.url.isNotBlank() &&
                                !it.kind.equals("ondemand", ignoreCase = true)
                        }
                    }
                    val directReady = audioServers.firstOrNull {
                        it.url.isNotBlank() &&
                            !it.kind.equals("ondemand", ignoreCase = true) &&
                            !it.kind.equals("iframe", ignoreCase = true) &&
                            !it.kind.equals("embed", ignoreCase = true)
                    } ?: audioServers.firstOrNull {
                        it.url.isNotBlank() && it.quality.equals(prefs.defaultQuality.label, ignoreCase = true)
                    } ?: audioServers.firstOrNull {
                        it.url.isNotBlank() && !it.kind.equals("ondemand", ignoreCase = true)
                    } ?: if (effectiveAudio == AudioType.SUB || stream.isResolutionComplete) {
                        stream.servers.firstOrNull {
                            it.url.isNotBlank() &&
                                !it.kind.equals("ondemand", ignoreCase = true) &&
                                !it.kind.equals("embed", ignoreCase = true) &&
                                !it.kind.equals("iframe", ignoreCase = true) &&
                                com.example.data.remote.providers.ProviderCatalog.isMiruroServer(it.providerId, it.name)
                        } ?: stream.servers.firstOrNull {
                            it.url.isNotBlank() && !it.kind.equals("ondemand", ignoreCase = true)
                        }
                    } else {
                        null
                    }

                    val defaultServer = offlineMatchingAudio
                        ?: offlineAny.takeIf { fromDownloads || (existingStream == null && preferredSessionAudio != AudioType.DUB) || (stream.isResolutionComplete && audioServers.isEmpty()) }
                        ?: preferredSlot1
                        ?: directReady
                        ?: if (stream.isResolutionComplete) {
                            audioServers.firstOrNull() ?: stream.servers.firstOrNull()
                        } else {
                            // Still resolving servers in background after the 1s cutoff; wait in-player cleanly
                            null
                        }

                    val resumeSeconds = if (!isEpisodeSwitch && savedProgress != null && savedProgress.episodeNumber == episodeNumber) {
                        savedProgress.positionSeconds.coerceIn(0, (stream.durationSeconds - 5).coerceAtLeast(0))
                    } else {
                        0
                    }

                    val cachedComments = _uiState.value.comments
                    if (cachedComments.isEmpty()) {
                        viewModelScope.launch {
                            val commentPrefs = repository.preferencesFlow.first()
                            val uid = repository.ensureCommentUserId()
                            val configured = repository.commentsBackendClient.isConfigured(commentPrefs.commentsBackendUrl)
                            _uiState.update { cur ->
                                cur.copy(
                                    commentsExtras = cur.commentsExtras.copy(
                                        isBackendConfigured = configured,
                                        currentUserId = uid,
                                        selectedAvatarUrl = commentPrefs.commentAvatarUrl,
                                        selectedAvatarName = commentPrefs.commentAvatarName
                                    )
                                )
                            }
                        }
                    }

                    val cleanSubs = com.example.data.player.VttSubtitleParser
                        .filterSubtitlesForMenu(stream.subtitles, prefs.onlyEnglishAndJapaneseSubs)
                        .distinctBy { it.url.trim().ifBlank { "${it.code}|${it.language}|${System.identityHashCode(it)}" } }
                    val preservedPrev = _uiState.value.selectedSubtitle
                    val keepDisabled = _uiState.value.userExplicitlyDisabledSubtitle
                    val activeProvider = defaultServer?.providerId.orEmpty()
                    val defaultSubIdx = if (keepDisabled) {
                        -2
                    } else {
                        cleanSubs.indexOfFirst {
                            it.url.startsWith("file://", ignoreCase = true) ||
                                it.code.equals("OFFLINE_SUB", ignoreCase = true)
                        }.takeIf { it >= 0 }
                            ?: preservedPrev?.takeIf { !it.code.equals("OFF", ignoreCase = true) }?.let { prev ->
                                cleanSubs.indexOfFirst { it.code.equals(prev.code, ignoreCase = true) && it.url.isNotBlank() }
                                    .takeIf { it >= 0 }
                            }
                            ?: cleanSubs.indexOfFirst {
                                it.url.isNotBlank() &&
                                    activeProvider.isNotBlank() &&
                                    it.providerId.equals(activeProvider, ignoreCase = true) &&
                                    (it.language.contains("eng", ignoreCase = true) || it.code.equals("EN", ignoreCase = true))
                            }.takeIf { it >= 0 }
                            ?: cleanSubs.indexOfFirst {
                                it.url.isNotBlank() && (it.language.contains("eng", ignoreCase = true) || it.code.equals("EN", ignoreCase = true))
                            }.takeIf { it >= 0 }
                            ?: cleanSubs.indexOfFirst { it.url.isNotBlank() }.takeIf { it >= 0 }
                            ?: -2
                    }

                    val preservedSub = if (defaultSubIdx >= 0) {
                        cleanSubs[defaultSubIdx]
                    } else {
                        SubtitleTrack(language = "Off", code = "OFF", sampleCue = "", url = "")
                    }
                    val resolvedSubId = if (defaultSubIdx >= 0) {
                        buildServerSubtitleOptionId(preservedSub)
                    } else {
                        "SUB_OFF"
                    }
                    if (defaultSubIdx >= 0) {
                        AniLabDiagnosticLogger.logSubtitle(
                            "SUB_INITIAL_SELECT",
                            "ep=$episodeNumber lang='${preservedSub.language}' code='${preservedSub.code}' prov='${preservedSub.providerId}' totalSubs=${cleanSubs.size} url=${preservedSub.url.take(110)}"
                        )
                    }

                    val isEmbedDefault = defaultServer != null &&
                        (defaultServer.kind.equals("embed", true) || defaultServer.kind.equals("iframe", true))
                    _positionSeconds.value = resumeSeconds
                    _uiState.update { cur ->
                        val base = cur.copy(
                            isLoading = false,
                            errorMessage = null,
                            playerErrorMessage = null,
                            stream = stream,
                            selectedServer = defaultServer,
                            selectedSubtitle = preservedSub,
                            selectedSubtitleId = resolvedSubId,
                            selectedAudio = effectiveAudio,
                            comments = cachedComments,
                            isPlaying = true,
                            userExplicitlySelectedServer = false,
                            serverSwitchNotice = null,
                            awaitRealDurationForOutro = !isEmbedDefault
                        )
                        val synced = if (defaultServer != null) {
                            base.withSlotOverrideSynced(stream, defaultServer, effectiveAudio)
                        } else {
                            base.copy(
                                slot1ServerOverride = base.slot1ServerOverride - effectiveAudio,
                                slot2ServerOverride = base.slot2ServerOverride - effectiveAudio
                            )
                        }
                        val snap = continueEpisodeSnapshot
                        if (snap != null) {
                            applyContinueEpisodeSnapshotIfChanged(synced, snap.first, snap.second)
                        } else {
                            synced
                        }
                    }
                    AniLabDiagnosticLogger.logWatchingEpisode(
                        "WATCHING_EPISODE_READY",
                        "title='${stream.animeTitle}' ep=${stream.episodeNumber}/${stream.totalAvailableEpisodes} audio=${effectiveAudio.label} server='${defaultServer?.name}' kind=${defaultServer?.kind} complete=${stream.isResolutionComplete} servers=${stream.servers.size} elapsed=${elapsedMs}ms"
                    )
                    if (stream.subtitles.isNotEmpty()) {
                        repository.cachePlayerSubtitles(animeId, stream.episodeNumber, stream.subtitles)
                    }
                    scheduleStagedSubtitleValidation(
                        episodeNumber = stream.episodeNumber,
                        subtitles = stream.subtitles,
                        onlyEnJa = prefs.onlyEnglishAndJapaneseSubs,
                        preferredProviderId = defaultServer?.providerId.orEmpty()
                    )
                    if (defaultServer != null && (defaultServer.kind.equals("ondemand", true) || defaultServer.url.isBlank())) {
                        resolveAndActivateServer(defaultServer, effectiveAudio, updateSlot1Override = false)
                    }
                }
                .onFailure { err ->
                    val elapsedMs = (System.nanoTime() / 1_000_000L) - streamStartMs
                    AniLabDiagnosticLogger.logWatchingEpisode(
                        "EPISODE_LOAD_ERROR",
                        "animeId=$animeId ep=$episodeNumber elapsed=${elapsedMs}ms err=${err.message}"
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to load episode stream."
                        )
                    }
                }
        }
    }

    fun updateDiscoveredTracks(
        qualities: List<PlayerVideoQualityOption>,
        audioTracks: List<PlayerAudioOption>,
        subtitleTracks: List<PlayerSubtitleOption>
    ) {
        if (audioTracks.isNotEmpty()) {
            val detected = audioTracks.map { tr ->
                val rawLang = tr.subLabel.substringBefore(" •").trim().lowercase()
                val label = tr.label.trim()
                val audioType = com.example.data.player.StreamPlaylistParser.classifyAudioTrackType(rawLang, label)
                com.example.data.model.DetectedAudioOption(
                    label = label,
                    audioType = audioType,
                    groupId = tr.id,
                    language = rawLang
                )
            }
            repository.cachePlayerAudioTracks(animeId, _uiState.value.currentEpisodeNumber, detected)
        }
        _uiState.update { state ->
            var nextSelectedAudioId = state.selectedEmbeddedAudioId
            val currentTrackStillValid = nextSelectedAudioId != null && audioTracks.any { it.id == nextSelectedAudioId }
            if (!currentTrackStillValid) nextSelectedAudioId = null
            // Auto-select English embedded audio ONLY when user is in DUB tab (never force English on SUB)
            if (state.selectedAudio == AudioType.DUB && audioTracks.isNotEmpty()) {
                val engTrack = audioTracks.firstOrNull { tr ->
                    val hay = "${tr.label} ${tr.subLabel}".lowercase()
                    hay.contains("english") || hay.contains("eng") ||
                        tr.subLabel.substringBefore(" •").trim().equals("en", ignoreCase = true)
                }
                if (engTrack != null && nextSelectedAudioId == null) {
                    nextSelectedAudioId = engTrack.id
                }
            }
            applyAutoEmbeddedSubtitleIfNeeded(
                state.copy(
                    discoveredQualities = qualities,
                    discoveredAudioTracks = audioTracks,
                    discoveredSubtitleTracks = subtitleTracks,
                    selectedEmbeddedAudioId = nextSelectedAudioId
                )
            )
        }
    }

    internal fun applyAutoEmbeddedSubtitleIfNeeded(state: PlayerUiState): PlayerUiState {
        if (state.userExplicitlyDisabledSubtitle || state.isUsingEmbedPlayer) return state
        val subtitleTracks = state.discoveredSubtitleTracks
        if (subtitleTracks.isEmpty()) return state

        val curSub = state.selectedSubtitle
        val curEmbeddedStillValid = state.selectedEmbeddedSubId != null &&
            subtitleTracks.any { it.id == state.selectedEmbeddedSubId }
        val curExternalActive = curSub != null &&
            !curSub.code.equals("OFF", ignoreCase = true) &&
            curSub.url.isNotBlank() &&
            curSub.url !in state.failedSubtitleUrls

        if (curEmbeddedStillValid || curExternalActive) return state

        val preferred = pickPreferredEmbeddedSubtitle(
            tracks = subtitleTracks,
            onlyEnJa = state.subtitlePrefs.onlyEnglishAndJapaneseSubs
        ) ?: return state
        return state.copy(
            selectedSubtitle = SubtitleTrack(
                language = preferred.label,
                code = preferred.code,
                sampleCue = preferred.sampleCue,
                url = ""
            ),
            selectedSubtitleId = preferred.id,
            selectedEmbeddedSubId = preferred.id
        )
    }

    private fun pickPreferredEmbeddedSubtitle(
        tracks: List<PlayerSubtitleOption>,
        onlyEnJa: Boolean = true
    ): PlayerSubtitleOption? {
        val eligible = if (onlyEnJa) {
            tracks.filter {
                com.example.data.player.VttSubtitleParser.isEnglishOrJapaneseSubtitle(it.label, it.code)
            }.ifEmpty {
                tracks.filterNot {
                    com.example.data.player.VttSubtitleParser.isExplicitlyNonEnglishOrJapanese(it.label, it.code)
                }
            }.ifEmpty { tracks }
        } else {
            tracks
        }
        return eligible.firstOrNull {
            it.label.contains("eng", ignoreCase = true) ||
                it.code.equals("EN", ignoreCase = true) ||
                it.code.equals("ENG", ignoreCase = true)
        } ?: eligible.firstOrNull()
    }

    private fun mergeProgressiveStreamUpdate(updated: EpisodeStreamResponse) {
        var shouldCancelResolveJob = false
        _uiState.update { state ->
            val (nextStateWithServer, matchedExplicitOrAutoReady) = state.applyProgressiveStreamUpdate(updated)
            if (matchedExplicitOrAutoReady) {
                shouldCancelResolveJob = true
                nextStateWithServer.selectedServer?.let { ready ->
                    AniLabDiagnosticLogger.logWatchingEpisode(
                        "PROGRESSIVE_SERVER_FOUND",
                        "ep=${updated.episodeNumber} server='${ready.name}' kind=${ready.kind} audio=${nextStateWithServer.selectedAudio.label}"
                    )
                }
            }
            autoSelectExternalSubtitleIfNeeded(nextStateWithServer)
        }
        if (shouldCancelResolveJob) {
            resolveServerJob?.cancel()
        }
        val latest = _uiState.value
        val latestStream = latest.stream
        if (latestStream != null && latestStream.episodeNumber == updated.episodeNumber) {
            if (latestStream.subtitles.isNotEmpty()) {
                repository.cachePlayerSubtitles(animeId, latestStream.episodeNumber, latestStream.subtitles)
            }
            scheduleStagedSubtitleValidation(
                episodeNumber = latestStream.episodeNumber,
                subtitles = latestStream.subtitles,
                onlyEnJa = latest.subtitlePrefs.onlyEnglishAndJapaneseSubs,
                preferredProviderId = latest.selectedServer?.providerId.orEmpty()
            )
        }
    }

    fun mergeHlsManifestSubtitles(tracks: List<SubtitleTrack>) {
        if (tracks.isEmpty()) return
        repository.cachePlayerSubtitles(animeId, _uiState.value.currentEpisodeNumber, tracks)
        _uiState.update { state ->
            val curStream = state.stream ?: return@update state
            val cleanNew = tracks.filter { !it.code.equals("OFF", true) && it.url.isNotBlank() }
            val mergedHls = (state.hlsDiscoveredSubtitles + cleanNew)
                .distinctBy { it.url.trim() }
            val mergedSubs = (curStream.subtitles.filter { !it.code.equals("OFF", true) } +
                cleanNew +
                listOf(SubtitleTrack(language = "Off", code = "OFF", sampleCue = "", url = "")))
                .distinctBy { if (it.code.equals("OFF", true)) "OFF" else it.url.trim().ifBlank { "${it.code}|${it.language}" } }
            autoSelectExternalSubtitleIfNeeded(
                state.copy(
                    stream = curStream.copy(subtitles = mergedSubs),
                    hlsDiscoveredSubtitles = mergedHls
                )
            )
        }
        val latest = _uiState.value
        val latestStream = latest.stream
        if (latestStream != null) {
            repository.cachePlayerSubtitles(animeId, latestStream.episodeNumber, latestStream.subtitles)
            scheduleStagedSubtitleValidation(
                episodeNumber = latestStream.episodeNumber,
                subtitles = latestStream.subtitles,
                onlyEnJa = latest.subtitlePrefs.onlyEnglishAndJapaneseSubs,
                preferredProviderId = latest.selectedServer?.providerId.orEmpty()
            )
        }
    }

    private fun scheduleStagedSubtitleValidation(
        episodeNumber: Int,
        subtitles: List<SubtitleTrack>,
        onlyEnJa: Boolean,
        preferredProviderId: String
    ) {
        val candidates = com.example.data.player.SubtitleValidator.prioritizeCandidates(
            tracks = subtitles,
            onlyEnJa = onlyEnJa,
            preferredProviderId = preferredProviderId
        )
        if (candidates.isEmpty()) return
        val candidateUrlSet = candidates.map { it.normalizedUrl }.toSet()
        if (validatedEpisodeNum == episodeNumber &&
            candidateUrlSet == validatedCandidateUrls &&
            subtitleValidationJob != null
        ) {
            return
        }
        subtitleValidationJob?.cancel()
        validatedEpisodeNum = episodeNumber
        validatedCandidateUrls = candidateUrlSet

        val cachedRejected = candidateUrlSet.filter {
            com.example.data.player.SubtitleValidator.isCachedRejected(it)
        }.toSet()
        val cachedVerified = candidateUrlSet.filter {
            com.example.data.player.SubtitleValidator.isCachedVerified(it)
        }.toSet()
        val uncachedUrls = (candidateUrlSet - cachedRejected - cachedVerified)

        _uiState.update { state ->
            if (state.currentEpisodeNumber != episodeNumber) return@update state
            val curSub = state.selectedSubtitle
            val isOfflineActive = curSub != null && com.example.data.player.VttSubtitleParser.isOfflineTrack(curSub)
            val curNorm = curSub?.url?.let {
                com.example.data.player.VttSubtitleParser.normalizeSubtitleUrl(it)
            }.orEmpty()
            val dropCurrent = !isOfflineActive && curNorm.isNotBlank() &&
                (curNorm in cachedRejected || curNorm in uncachedUrls)
            val next = state.copy(
                failedSubtitleUrls = state.failedSubtitleUrls + cachedRejected,
                hiddenUnverifiedSubtitleUrls = uncachedUrls,
                isValidatingSubtitles = uncachedUrls.isNotEmpty(),
                selectedSubtitle = if (dropCurrent) null else state.selectedSubtitle,
                selectedSubtitleId = if (dropCurrent) null else state.selectedSubtitleId
            )
            if (dropCurrent || cachedVerified.isNotEmpty()) {
                autoSelectExternalSubtitleIfNeeded(next)
            } else {
                next
            }
        }

        subtitleValidationJob = viewModelScope.launch {
            com.example.data.player.SubtitleValidator.validateInBatchesOfFour(
                client = repository.mediaOkHttpClient,
                candidates = candidates,
                batchSize = 4
            ) { batchUpdate ->
                _uiState.update { state ->
                    if (state.currentEpisodeNumber != episodeNumber) return@update state
                    val nextFailed = state.failedSubtitleUrls + batchUpdate.rejectedUrls
                    val curSub = state.selectedSubtitle
                    val curNorm = curSub?.url?.let {
                        com.example.data.player.VttSubtitleParser.normalizeSubtitleUrl(it)
                    }.orEmpty()
                    val isOfflineActive = curSub != null && com.example.data.player.VttSubtitleParser.isOfflineTrack(curSub)
                    val curRejected = !isOfflineActive && curNorm.isNotBlank() &&
                        (curNorm in nextFailed || curNorm in batchUpdate.rejectedUrls)
                    val curUnverified = !isOfflineActive && curNorm.isNotBlank() &&
                        curNorm in batchUpdate.pendingUrls
                    val shouldResetSelection = curRejected || (curUnverified && batchUpdate.verifiedUrls.isNotEmpty())

                    val updated = state.copy(
                        failedSubtitleUrls = nextFailed,
                        hiddenUnverifiedSubtitleUrls = batchUpdate.pendingUrls,
                        isValidatingSubtitles = !batchUpdate.isComplete,
                        selectedSubtitle = if (shouldResetSelection) null else state.selectedSubtitle,
                        selectedSubtitleId = if (shouldResetSelection) null else state.selectedSubtitleId,
                        subtitleAutoFallbackAttempts = if (shouldResetSelection || batchUpdate.verifiedUrls.isNotEmpty()) {
                            0
                        } else {
                            state.subtitleAutoFallbackAttempts
                        }
                    )
                    autoSelectExternalSubtitleIfNeeded(updated)
                }
            }
        }
    }

    private fun autoSelectExternalSubtitleIfNeeded(state: PlayerUiState): PlayerUiState {
        if (state.userExplicitlyDisabledSubtitle) return state
        if (state.subtitleAutoFallbackAttempts >= 1) return state
        val cur = state.selectedSubtitle
        val hasWorkingExternal = cur != null &&
            !cur.code.equals("OFF", ignoreCase = true) &&
            cur.url.isNotBlank() &&
            cur.url !in state.failedSubtitleUrls
        val hasWorkingEmbedded = state.selectedEmbeddedSubId != null &&
            state.discoveredSubtitleTracks.any { it.id == state.selectedEmbeddedSubId }
        if (hasWorkingExternal || hasWorkingEmbedded) return state

        val activeProvider = state.selectedServer?.providerId.orEmpty()
        val autoOpt = state.availableSubtitleOptions.firstOrNull { opt ->
            !opt.isOff && !opt.isEmbeddedTrack && opt.url.isNotBlank() &&
                opt.url !in state.failedSubtitleUrls &&
                activeProvider.isNotBlank() &&
                opt.providerId.equals(activeProvider, ignoreCase = true) &&
                (opt.label.contains("eng", ignoreCase = true) || opt.code.equals("EN", ignoreCase = true))
        } ?: state.availableSubtitleOptions.firstOrNull { opt ->
            !opt.isOff && !opt.isEmbeddedTrack && opt.url.isNotBlank() &&
                opt.url !in state.failedSubtitleUrls &&
                (opt.label.contains("eng", ignoreCase = true) || opt.code.equals("EN", ignoreCase = true))
        } ?: state.availableSubtitleOptions.firstOrNull { opt ->
            !opt.isOff && !opt.isEmbeddedTrack && opt.url.isNotBlank() && opt.url !in state.failedSubtitleUrls
        }

        return if (autoOpt != null) {
            AniLabDiagnosticLogger.logSubtitle(
                "SUB_AUTO_SELECT",
                "lang='${autoOpt.label}' prov='${autoOpt.providerId}' url=${autoOpt.url.take(110)}"
            )
            state.copy(
                selectedSubtitle = SubtitleTrack(
                    language = autoOpt.label,
                    code = autoOpt.code,
                    sampleCue = autoOpt.sampleCue,
                    url = autoOpt.url,
                    providerId = autoOpt.providerId,
                    referer = autoOpt.referer,
                    headers = autoOpt.headers
                ),
                selectedSubtitleId = autoOpt.id,
                selectedEmbeddedSubId = null
            )
        } else {
            state
        }
    }

    fun onExternalSubtitleLoadEmpty(failedUrl: String) {
        if (failedUrl.isBlank()) return
        _uiState.update { state ->
            val nextFailed = state.failedSubtitleUrls + failedUrl
            val updated = state.copy(failedSubtitleUrls = nextFailed)
            if (updated.userExplicitlyDisabledSubtitle) return@update updated
            val cur = updated.selectedSubtitle
            if (cur == null || cur.url != failedUrl) return@update updated

            val attemptsUsed = state.subtitleAutoFallbackAttempts
            AniLabDiagnosticLogger.logSubtitle(
                "SUB_LOAD_EMPTY_EVENT",
                "attempt=$attemptsUsed lang='${cur.language}' prov='${cur.providerId}' url=${failedUrl.take(110)}"
            )

            // Bound auto-fallback to at most 1 attempt so subtitles NEVER auto-jump across tracks endlessly
            val nextExternal = if (attemptsUsed < 1) {
                updated.availableSubtitleOptions.firstOrNull { opt ->
                    !opt.isOff &&
                        !opt.isEmbeddedTrack &&
                        opt.url.isNotBlank() &&
                        opt.url !in nextFailed &&
                        !opt.providerId.equals(cur.providerId, ignoreCase = true) &&
                        (opt.label.contains("eng", ignoreCase = true) || opt.code.equals("EN", ignoreCase = true))
                } ?: updated.availableSubtitleOptions.firstOrNull { opt ->
                    !opt.isOff &&
                        !opt.isEmbeddedTrack &&
                        opt.url.isNotBlank() &&
                        opt.url !in nextFailed &&
                        (opt.label.contains("eng", ignoreCase = true) || opt.code.equals("EN", ignoreCase = true))
                }
            } else {
                null
            }

            if (nextExternal != null) {
                AniLabDiagnosticLogger.logSubtitle(
                    "SUB_FALLBACK_TRY",
                    "from=${cur.providerId} to=${nextExternal.providerId} lang='${nextExternal.label}' url=${nextExternal.url.take(110)}"
                )
                updated.copy(
                    selectedSubtitle = SubtitleTrack(
                        language = nextExternal.label,
                        code = nextExternal.code,
                        sampleCue = nextExternal.sampleCue,
                        url = nextExternal.url,
                        providerId = nextExternal.providerId,
                        referer = nextExternal.referer,
                        headers = nextExternal.headers
                    ),
                    selectedSubtitleId = nextExternal.id,
                    selectedEmbeddedSubId = null,
                    subtitleAutoFallbackAttempts = attemptsUsed + 1
                )
            } else {
                val emb = pickPreferredEmbeddedSubtitle(
                    updated.discoveredSubtitleTracks,
                    onlyEnJa = updated.subtitlePrefs.onlyEnglishAndJapaneseSubs
                )
                if (emb != null) {
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_FALLBACK_EMBEDDED",
                        "label='${emb.label}' code='${emb.code}'"
                    )
                    updated.copy(
                        selectedSubtitle = SubtitleTrack(
                            language = emb.label,
                            code = emb.code,
                            sampleCue = emb.sampleCue,
                            url = ""
                        ),
                        selectedSubtitleId = emb.id,
                        selectedEmbeddedSubId = emb.id,
                        subtitleAutoFallbackAttempts = attemptsUsed + 1
                    )
                } else {
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_AUTO_JUMP_STOPPED",
                        "reason=no_more_auto_fallback failedUrl=${failedUrl.take(110)}"
                    )
                    updated.copy(
                        selectedSubtitle = SubtitleTrack(language = "Off", code = "OFF", sampleCue = ""),
                        selectedSubtitleId = "SUB_OFF",
                        selectedEmbeddedSubId = null,
                        subtitleAutoFallbackAttempts = attemptsUsed + 1
                    )
                }
            }
        }
    }

    fun onEpisodeMediaPrepared(episodeNumber: Int) {
        _uiState.update { state ->
            if (state.currentEpisodeNumber == episodeNumber && state.awaitingNewEpisodeMedia) {
                state.copy(awaitingNewEpisodeMedia = false)
            } else {
                state
            }
        }
    }

    fun syncPlaybackProgress(positionSec: Int, playerDurationSec: Int, mediaEpisodeNumber: Int = -1) {
        val stateSnapshot = _uiState.value
        val stream = stateSnapshot.stream ?: return
        if (stateSnapshot.awaitingNewEpisodeMedia ||
            stream.episodeNumber != stateSnapshot.currentEpisodeNumber ||
            (mediaEpisodeNumber > 0 && mediaEpisodeNumber != stateSnapshot.currentEpisodeNumber)
        ) {
            return
        }
        val maxDur = if (playerDurationSec > 0) playerDurationSec else stateSnapshot.effectiveDurationSeconds
        if (playerDurationSec > 0 &&
            (stateSnapshot.realPlayerDurationSeconds != playerDurationSec ||
                stateSnapshot.awaitRealDurationForOutro ||
                kotlin.math.abs(playerDurationSec - stream.durationSeconds) > 3)
        ) {
            _uiState.update { state ->
                val cur = state.stream ?: return@update state
                if (cur.episodeNumber == stream.episodeNumber && cur.animeId == stream.animeId) {
                    state.copy(
                        stream = cur.copy(durationSeconds = playerDurationSec),
                        realPlayerDurationSeconds = playerDurationSec,
                        awaitRealDurationForOutro = false
                    )
                } else {
                    state
                }
            }
        }
        if (!seekGuard.shouldAcceptPolledPosition(positionSec)) {
            return
        }
        val clamped = positionSec.coerceIn(0, maxDur.coerceAtLeast(1))
        if (_positionSeconds.value != clamped) {
            _positionSeconds.value = clamped
        }
        if (kotlin.math.abs(clamped - lastSavedPosition) >= 5 || clamped >= maxDur) {
            lastSavedPosition = clamped
            persistProgressNow()
        }
    }

    fun onMediaEnded() {
        val state = _uiState.value
        val stream = state.stream ?: return
        val nextEp = stream.nextEpisodeNumber
        if (state.autoPlayNext && nextEp != null) {
            loadEpisode(nextEp)
        } else {
            _uiState.update { it.copy(isPlaying = false) }
            persistProgressNow()
        }
    }

    fun onBufferingChanged(buffering: Boolean) {
        _uiState.update { it.copy(isBuffering = buffering) }
    }

    fun clearServerSwitchNotice() {
        _uiState.update { it.copy(serverSwitchNotice = null) }
    }

    fun onPlayerError(message: String?) {
        if (message == null) {
            _uiState.update { it.copy(playerErrorMessage = null, isBuffering = false) }
            return
        }
        val state = _uiState.value
        val failedServer = state.selectedServer
        if (failedServer != null && state.triedServerIds.size < 12) {
            val updatedTried = state.triedServerIds + failedServer.id
            val curStream = state.stream
            val updatedStateSnapshot = state.copy(
                stream = curStream,
                triedServerIds = updatedTried
            )
            val sameAudio = updatedStateSnapshot.serversForAudio()
            val allRanked = curStream?.servers.orEmpty()
            val nextReady = sameAudio.firstOrNull {
                it.id !in updatedTried &&
                    it.url.isNotBlank() &&
                    !it.kind.equals("ondemand", ignoreCase = true) &&
                    !it.kind.equals("embed", ignoreCase = true) &&
                    !it.kind.equals("iframe", ignoreCase = true)
            } ?: sameAudio.firstOrNull {
                it.id !in updatedTried && it.kind.equals("ondemand", ignoreCase = true)
            } ?: allRanked.firstOrNull {
                it.id !in updatedTried &&
                    it.url.isNotBlank() &&
                    !it.kind.equals("ondemand", ignoreCase = true) &&
                    !it.kind.equals("embed", ignoreCase = true) &&
                    !it.kind.equals("iframe", ignoreCase = true)
            } ?: sameAudio.firstOrNull {
                it.id !in updatedTried &&
                    it.url.isNotBlank() &&
                    (it.kind.equals("embed", ignoreCase = true) || it.kind.equals("iframe", ignoreCase = true))
            } ?: allRanked.firstOrNull {
                it.id !in updatedTried &&
                    it.url.isNotBlank() &&
                    (it.kind.equals("embed", ignoreCase = true) || it.kind.equals("iframe", ignoreCase = true))
            }
            if (nextReady != null) {
                val targetAudio = if (nextReady.audioType.equals("Dub", ignoreCase = true)) {
                    AudioType.DUB
                } else {
                    AudioType.SUB
                }
                AniLabDiagnosticLogger.logWatchingEpisode(
                    "SERVER_AUTO_FAILOVER",
                    "from=${failedServer.id} to=${nextReady.id} kind=${nextReady.kind}"
                )
                _uiState.update { cur ->
                    cur.withSlotOverrideSynced(
                        streamToCheck = cur.stream,
                        target = nextReady,
                        audio = targetAudio,
                        clearServer = failedServer
                    ).copy(
                        triedServerIds = cur.triedServerIds + failedServer.id,
                        userExplicitlySelectedServer = false,
                        serverSwitchNotice = "${failedServer.name} failed — switched to ${nextReady.name}"
                    )
                }
                activateServer(
                    server = nextReady,
                    audio = targetAudio,
                    updateSlot1Override = false,
                    updateSlot2Override = false,
                    userSelected = false,
                    preserveSwitchNotice = true
                )
                return
            } else {
                _uiState.update { cur ->
                    cur.copy(
                        selectedServer = null,
                        triedServerIds = cur.triedServerIds + failedServer.id,
                        slot1ServerOverride = cur.slot1ServerOverride.filterValues { it.id != failedServer.id },
                        slot2ServerOverride = cur.slot2ServerOverride.filterValues { it.id != failedServer.id },
                        userExplicitlySelectedServer = false,
                        playerErrorMessage = message,
                        isBuffering = false
                    )
                }
                return
            }
        }
        _uiState.update { it.copy(playerErrorMessage = message, isBuffering = false) }
    }

    fun togglePlayPause() {
        _uiState.update { it.copy(isPlaying = !it.isPlaying) }
        persistProgressNow()
    }

    fun setPlaying(playing: Boolean) {
        _uiState.update { it.copy(isPlaying = playing) }
        if (!playing) persistProgressNow()
    }

    fun seekTo(seconds: Int) {
        val duration = _uiState.value.effectiveDurationSeconds
        if (duration <= 0) return
        val clamped = seconds.coerceIn(0, duration)
        seekGuard.onSeekDispatched(clamped)
        _positionSeconds.value = clamped
        _seekCommands.tryEmit(clamped)
        persistProgressNow()
    }

    fun seekBy(deltaSeconds: Int) {
        val base = seekGuard.nextBasePosition(_positionSeconds.value)
        seekTo(base + deltaSeconds)
    }

    fun skipIntro() {
        val state = _uiState.value
        val duration = state.effectiveDurationSeconds
        if (duration <= 0) return
        val range = state.effectiveIntroRange(duration) ?: return
        seekTo(range.last.coerceIn(0, duration))
    }

    fun skipOutro() {
        val state = _uiState.value
        val stream = state.stream ?: return
        val duration = state.effectiveDurationSeconds
        val range = state.effectiveOutroRange(duration) ?: return
        val next = stream.nextEpisodeNumber
        if (next != null) {
            loadEpisode(next)
        } else {
            seekTo(range.last.coerceIn(0, duration))
        }
    }

    fun selectAudio(audioType: AudioType) {
        preferredSessionAudio = audioType
        val state = _uiState.value
        val embeddedMatching = if (state.selectedServer?.url?.isNotBlank() == true && state.discoveredAudioTracks.isNotEmpty()) {
            if (audioType == AudioType.DUB) {
                state.discoveredAudioTracks.firstOrNull { tr ->
                    val langCode = tr.subLabel.substringBefore(" •").trim()
                    val hay = "${tr.label} ${tr.subLabel}".lowercase()
                    !com.example.data.player.StreamPlaylistParser.isJapaneseAudioTrack(tr.label, langCode) &&
                        (hay.contains("english") || hay.contains("eng") || langCode.equals("en", ignoreCase = true))
                } ?: state.discoveredAudioTracks.firstOrNull { tr ->
                    val langCode = tr.subLabel.substringBefore(" •").trim()
                    !com.example.data.player.StreamPlaylistParser.isJapaneseAudioTrack(tr.label, langCode)
                }
            } else {
                state.discoveredAudioTracks.firstOrNull { tr ->
                    val langCode = tr.subLabel.substringBefore(" •").trim()
                    com.example.data.player.StreamPlaylistParser.isJapaneseAudioTrack(tr.label, langCode)
                }
            }
        } else {
            null
        }
        val matchingServer = state.serverForSlot1(audioType)
            ?: state.serversForAudio(audioType).firstOrNull()
        if (embeddedMatching != null && (state.discoveredAudioTracks.size > 1 || matchingServer == null || matchingServer.kind.equals("ondemand", true))) {
            _uiState.update {
                it.copy(
                    selectedAudio = audioType,
                    selectedEmbeddedAudioId = embeddedMatching.id,
                    serverSwitchNotice = null
                )
            }
            return
        }
        if (matchingServer != null) {
            activateServer(
                server = matchingServer,
                audio = audioType,
                updateSlot1Override = false,
                updateSlot2Override = false,
                userSelected = true
            )
        } else {
            _uiState.update {
                it.copy(
                    selectedAudio = audioType,
                    selectedEmbeddedAudioId = embeddedMatching?.id ?: it.selectedEmbeddedAudioId,
                    serverSwitchNotice = null
                )
            }
        }
    }

    fun selectEmbeddedAudioTrack(trackId: String) {
        _uiState.update { state ->
            val track = state.discoveredAudioTracks.firstOrNull { it.id == trackId }
            val nextAudio = if (track != null) {
                val langCode = track.subLabel.substringBefore(" •").trim()
                if (com.example.data.player.StreamPlaylistParser.isJapaneseAudioTrack(track.label, langCode)) {
                    AudioType.SUB
                } else {
                    AudioType.DUB
                }
            } else {
                state.selectedAudio
            }
            preferredSessionAudio = nextAudio
            state.copy(selectedEmbeddedAudioId = trackId, selectedAudio = nextAudio)
        }
    }

    fun selectQuality(quality: VideoQuality) {
        val id = when (quality) {
            VideoQuality.AUTO -> "AUTO"
            VideoQuality.P1080 -> "H_1080"
            VideoQuality.P720 -> "H_720"
            VideoQuality.P480 -> "H_480"
            VideoQuality.P360 -> "H_360"
        }
        _uiState.update { it.copy(selectedQuality = quality, selectedQualityId = id) }
    }

    fun selectQualityOption(option: PlayerVideoQualityOption) {
        val mapped = when (option.heightPx) {
            0 -> VideoQuality.AUTO
            in 900..4320 -> VideoQuality.P1080
            in 600..899 -> VideoQuality.P720
            in 400..599 -> VideoQuality.P480
            else -> VideoQuality.P360
        }
        _uiState.update { it.copy(selectedQuality = mapped, selectedQualityId = option.id) }
    }

    fun selectServerSlot1() {
        val state = _uiState.value
        val target = state.serverForSlot1() ?: return
        activateServer(
            server = target,
            audio = state.selectedAudio,
            updateSlot1Override = false,
            updateSlot2Override = false,
            userSelected = true,
            targetSlot = 1
        )
    }

    fun selectServerSlot2() {
        val state = _uiState.value
        val target = state.serverForSlot2() ?: return
        activateServer(
            server = target,
            audio = state.selectedAudio,
            updateSlot1Override = false,
            updateSlot2Override = false,
            userSelected = true,
            targetSlot = 2
        )
    }

    fun assignServerToSlot1(server: StreamServer) {
        val audio = if (server.audioType.equals("Dub", ignoreCase = true)) AudioType.DUB else AudioType.SUB
        preferredSessionAudio = audio
        activateServer(
            server = server,
            audio = audio,
            updateSlot1Override = true,
            updateSlot2Override = false,
            userSelected = true,
            targetSlot = 1
        )
    }

    fun assignServerToSlot2(server: StreamServer) {
        val audio = if (server.audioType.equals("Dub", ignoreCase = true)) AudioType.DUB else AudioType.SUB
        preferredSessionAudio = audio
        activateServer(
            server = server,
            audio = audio,
            updateSlot1Override = false,
            updateSlot2Override = true,
            userSelected = true,
            targetSlot = 2
        )
    }

    fun selectServer(server: StreamServer) {
        val cur = _uiState.value
        if (cur.activeServerSlot == 2) {
            assignServerToSlot2(server)
        } else {
            assignServerToSlot1(server)
        }
    }

    private fun activateServer(
        server: StreamServer,
        audio: AudioType,
        updateSlot1Override: Boolean,
        updateSlot2Override: Boolean = false,
        userSelected: Boolean = true,
        preserveSwitchNotice: Boolean = false,
        targetSlot: Int? = null
    ) {
        preferredSessionAudio = audio
        val needsResolve = server.kind.equals("ondemand", ignoreCase = true) || server.url.isBlank()
        val isEmbed = server.kind.equals("embed", ignoreCase = true) || server.kind.equals("iframe", ignoreCase = true)
        _uiState.update { state ->
            val resolvedSlot = targetSlot ?: when {
                updateSlot2Override -> 2
                updateSlot1Override -> 1
                else -> state.activeServerSlot
            }
            val nextSlot1 = when {
                updateSlot1Override -> state.slot1ServerOverride + (audio to server)
                updateSlot2Override && state.slot1ServerOverride[audio]?.id == server.id ->
                    state.slot1ServerOverride - audio
                else -> state.slot1ServerOverride
            }
            val nextSlot2 = when {
                updateSlot2Override -> state.slot2ServerOverride + (audio to server)
                updateSlot1Override && state.slot2ServerOverride[audio]?.id == server.id ->
                    state.slot2ServerOverride - audio
                else -> state.slot2ServerOverride
            }
            val wasEmbed = state.isUsingEmbedPlayer
            state.copy(
                selectedAudio = audio,
                selectedServer = server,
                activeServerSlot = resolvedSlot,
                selectedEmbeddedAudioId = null,
                controlsLocked = when {
                    isEmbed -> true
                    wasEmbed -> false
                    else -> state.controlsLocked
                },
                selectedSubtitle = if (isEmbed) SubtitleTrack(language = "Off", code = "OFF", sampleCue = "") else state.selectedSubtitle,
                selectedSubtitleId = if (isEmbed) "SUB_OFF" else state.selectedSubtitleId,
                selectedEmbeddedSubId = if (isEmbed) null else state.selectedEmbeddedSubId,
                playerErrorMessage = null,
                isBuffering = needsResolve,
                resolvingServerId = if (needsResolve) server.id else null,
                userExplicitlySelectedServer = userSelected,
                serverSwitchNotice = if (preserveSwitchNotice) state.serverSwitchNotice else null,
                realPlayerDurationSeconds = if (needsResolve || isEmbed) 0 else state.realPlayerDurationSeconds,
                awaitRealDurationForOutro = !isEmbed && (needsResolve || state.realPlayerDurationSeconds <= 0),
                slot1ServerOverride = nextSlot1,
                slot2ServerOverride = nextSlot2
            )
        }
        if (needsResolve) {
            resolveAndActivateServer(server, audio, updateSlot1Override, updateSlot2Override, userSelected)
        } else {
            resolveServerJob?.cancel()
            persistProgressNow()
        }
    }

    private fun resolveAndActivateServer(
        server: StreamServer,
        audio: AudioType,
        updateSlot1Override: Boolean,
        updateSlot2Override: Boolean = false,
        userSelected: Boolean = true
    ) {
        resolveServerJob?.cancel()
        val episodeNumber = _uiState.value.currentEpisodeNumber
        resolveServerJob = viewModelScope.launch {
            val result = repository.resolveOnDemandStreamServer(
                animeId = animeId,
                episodeNumber = episodeNumber,
                server = server
            ).getOrNull()

            val resolvedServers = result?.servers.orEmpty().filter { it.url.isNotBlank() }
            if (resolvedServers.isEmpty()) {
                _uiState.update { state ->
                    val curStream = state.stream
                    val tried = state.triedServerIds + server.id
                    if (state.selectedServer?.id != server.id) {
                        state.copy(
                            triedServerIds = tried,
                            slot1ServerOverride = state.slot1ServerOverride.filterValues { it.id != server.id },
                            slot2ServerOverride = state.slot2ServerOverride.filterValues { it.id != server.id }
                        )
                    } else {
                        val candidateState = state.copy(triedServerIds = tried)
                        val pool = candidateState.serversForAudio(audio)
                        val fallback = pool.firstOrNull {
                            it.id !in tried && it.url.isNotBlank() && !it.kind.equals("ondemand", true)
                        } ?: curStream?.servers?.firstOrNull {
                            it.id !in tried && it.url.isNotBlank() && !it.kind.equals("ondemand", true)
                        }
                            val miruroDiag = if (com.example.data.remote.providers.ProviderCatalog.isMiruro(server.providerId)) {
                                repository.lastMiruroDiagnostic().takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                            } else {
                                ""
                            }
                            if (fallback != null) {
                                val fbAudio = if (fallback.audioType.equals("Dub", true)) AudioType.DUB else AudioType.SUB
                                val synced = candidateState.withSlotOverrideSynced(
                                    streamToCheck = curStream,
                                    target = fallback,
                                    audio = fbAudio,
                                    clearServer = server
                                )
                                synced.copy(
                                    selectedServer = fallback,
                                    selectedAudio = fbAudio,
                                    resolvingServerId = null,
                                    isBuffering = false,
                                    triedServerIds = tried,
                                    userExplicitlySelectedServer = false,
                                    serverSwitchNotice = "${server.name} unavailable$miruroDiag — switched to ${fallback.name}",
                                    slot1ServerOverride = synced.slot1ServerOverride.filterValues { it.id != server.id },
                                    slot2ServerOverride = synced.slot2ServerOverride.filterValues { it.id != server.id }
                                )
                            } else {
                                candidateState.copy(
                                    selectedServer = null,
                                    resolvingServerId = null,
                                    isBuffering = false,
                                    triedServerIds = tried,
                                    userExplicitlySelectedServer = false,
                                    slot1ServerOverride = state.slot1ServerOverride.filterValues { it.id != server.id },
                                    slot2ServerOverride = state.slot2ServerOverride.filterValues { it.id != server.id },
                                    playerErrorMessage = "${server.name} has no playable stream for Episode $episodeNumber$miruroDiag. Choose another server."
                                )
                            }
                    }
                }
                return@launch
            }

            val preferred = resolvedServers.firstOrNull {
                it.audioType.equals(audio.label, ignoreCase = true) &&
                    !it.kind.equals("embed", true) &&
                    !it.kind.equals("iframe", true)
            } ?: resolvedServers.firstOrNull {
                it.audioType.equals(audio.label, ignoreCase = true)
            } ?: resolvedServers.first()

            _uiState.update { state ->
                val curStream = state.stream ?: return@update state
                val originalIndex = curStream.servers.indexOfFirst { it.id == server.id }
                val updatedServers = if (originalIndex >= 0) {
                    val mutable = curStream.servers.toMutableList()
                    mutable[originalIndex] = preferred
                    val extras = resolvedServers.filter { it.id != preferred.id }
                    (mutable + extras).distinctBy { "${it.id}_${it.audioCode}" }
                } else {
                    (curStream.servers + resolvedServers).distinctBy { "${it.id}_${it.audioCode}" }
                }
                val updatedSubs = (curStream.subtitles.filter { !it.code.equals("OFF", true) } +
                    result?.subtitles.orEmpty().filter { it.url.isNotBlank() } +
                    listOf(SubtitleTrack(language = "Off", code = "OFF", sampleCue = "", url = "")))
                    .distinctBy { if (it.code.equals("OFF", true)) "OFF" else it.url.trim().ifBlank { "${it.code}|${it.language}" } }

                val updatedStream = curStream.copy(
                    servers = updatedServers,
                    subtitles = updatedSubs
                )
                val resolvedAudio = if (preferred.audioType.equals("Dub", ignoreCase = true)) {
                    AudioType.DUB
                } else {
                    AudioType.SUB
                }
                val targetSlot = when {
                    updateSlot2Override -> 2
                    updateSlot1Override -> 1
                    else -> state.activeServerSlotIndex
                }
                val synced = state.withSlotOverrideSynced(
                    streamToCheck = updatedStream,
                    target = preferred,
                    audio = resolvedAudio,
                    clearServer = server,
                    targetSlot = targetSlot
                )
                val finalSlot1 = synced.slot1ServerOverride.filterValues { it.id != server.id }
                val finalSlot2 = synced.slot2ServerOverride.filterValues { it.id != server.id }
                val nextState = synced.copy(
                    stream = updatedStream,
                    selectedAudio = resolvedAudio,
                    selectedServer = preferred,
                    slot1ServerOverride = finalSlot1,
                    slot2ServerOverride = finalSlot2,
                    resolvingServerId = null,
                    isBuffering = false,
                    userExplicitlySelectedServer = userSelected,
                    playerErrorMessage = null
                )
                val curSub = nextState.selectedSubtitle
                val shouldAutoPickExternal = !nextState.userExplicitlyDisabledSubtitle &&
                    (curSub == null || curSub.code.equals("OFF", ignoreCase = true) ||
                        (curSub.url.isNotBlank() && curSub.url in nextState.failedSubtitleUrls))
                if (shouldAutoPickExternal) {
                    val autoOpt = nextState.availableSubtitleOptions.firstOrNull { opt ->
                        !opt.isOff && !opt.isEmbeddedTrack && opt.url.isNotBlank() &&
                            opt.url !in nextState.failedSubtitleUrls &&
                            (opt.label.contains("eng", ignoreCase = true) || opt.code.equals("EN", ignoreCase = true))
                    } ?: nextState.availableSubtitleOptions.firstOrNull { opt ->
                        !opt.isOff && !opt.isEmbeddedTrack && opt.url.isNotBlank() && opt.url !in nextState.failedSubtitleUrls
                    }
                    if (autoOpt != null) {
                        nextState.copy(
                            selectedSubtitle = SubtitleTrack(
                                language = autoOpt.label,
                                code = autoOpt.code,
                                sampleCue = autoOpt.sampleCue,
                                url = autoOpt.url,
                                providerId = autoOpt.providerId,
                                referer = autoOpt.referer,
                                headers = autoOpt.headers
                            ),
                            selectedSubtitleId = autoOpt.id,
                            selectedEmbeddedSubId = null
                        )
                    } else {
                        nextState
                    }
                } else {
                    nextState
                }
            }
            persistProgressNow()
            val latest = _uiState.value
            val latestStream = latest.stream
            if (latestStream != null) {
                scheduleStagedSubtitleValidation(
                    episodeNumber = latestStream.episodeNumber,
                    subtitles = latestStream.subtitles,
                    onlyEnJa = latest.subtitlePrefs.onlyEnglishAndJapaneseSubs,
                    preferredProviderId = latest.selectedServer?.providerId.orEmpty()
                )
            }
        }
    }

    fun selectSubtitle(track: SubtitleTrack) {
        val isOff = track.code.equals("OFF", ignoreCase = true)
        AniLabDiagnosticLogger.logSubtitle(
            "SUB_USER_SELECT",
            "lang='${track.language}' code='${track.code}' url=${track.url.take(100)}"
        )
        val matchedId = _uiState.value.availableSubtitleOptions.firstOrNull { opt ->
            (isOff && opt.isOff) ||
                (!opt.isOff && opt.url.isNotBlank() && opt.url == track.url && opt.code == track.code)
        }?.id
        _uiState.update {
            it.copy(
                selectedSubtitle = track,
                selectedSubtitleId = matchedId,
                selectedEmbeddedSubId = null,
                userExplicitlyDisabledSubtitle = isOff,
                subtitleAutoFallbackAttempts = 0
            )
        }
    }

    fun selectSubtitleOption(option: PlayerSubtitleOption) {
        AniLabDiagnosticLogger.logSubtitle(
            "SUB_USER_SELECT_OPTION",
            "id='${option.id}' label='${option.label}' off=${option.isOff} emb=${option.isEmbeddedTrack} url=${option.url.take(100)}"
        )
        if (option.isOff) {
            _uiState.update {
                it.copy(
                    selectedSubtitle = SubtitleTrack(language = "Off", code = "OFF", sampleCue = ""),
                    selectedSubtitleId = option.id,
                    selectedEmbeddedSubId = null,
                    userExplicitlyDisabledSubtitle = true,
                    subtitleAutoFallbackAttempts = 0
                )
            }
        } else if (option.isEmbeddedTrack) {
            _uiState.update {
                it.copy(
                    selectedSubtitle = SubtitleTrack(
                        language = option.label,
                        code = option.code,
                        sampleCue = option.sampleCue,
                        url = ""
                    ),
                    selectedSubtitleId = option.id,
                    selectedEmbeddedSubId = option.id,
                    userExplicitlyDisabledSubtitle = false,
                    subtitleAutoFallbackAttempts = 0
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    selectedSubtitle = SubtitleTrack(
                        language = option.label,
                        code = option.code,
                        sampleCue = option.sampleCue,
                        url = option.url,
                        providerId = option.providerId,
                        referer = option.referer,
                        headers = option.headers
                    ),
                    selectedSubtitleId = option.id,
                    selectedEmbeddedSubId = null,
                    userExplicitlyDisabledSubtitle = false,
                    subtitleAutoFallbackAttempts = 0,
                    failedSubtitleUrls = it.failedSubtitleUrls - option.url
                )
            }
        }
    }

    private fun loadAnimeCommentsIfNeeded() {
        if (animeCommentsLoaded || animeCommentsLoading) return
        animeCommentsLoading = true
        _uiState.update { it.copy(commentsExtras = it.commentsExtras.copy(isAnimeCommentsLoading = true)) }
        viewModelScope.launch {
            try {
                val resp = repository.getAnimeComments(animeId).getOrNull()
                if (resp != null) {
                    animeCommentsLoaded = true
                    val loadedComments = resp.comments
                    _uiState.update { cur ->
                        cur.copy(
                            comments = if (cur.comments.isEmpty()) loadedComments else cur.comments,
                            likedCommentIds = if (cur.likedCommentIds.isEmpty()) {
                                resp.likedCommentIds.toSet()
                            } else {
                                cur.likedCommentIds
                            },
                            commentsExtras = cur.commentsExtras.copy(
                                totalCommentsCount = maxOf(resp.totalCount, loadedComments.size, cur.comments.size)
                            )
                        )
                    }
                }
            } finally {
                animeCommentsLoading = false
                _uiState.update { it.copy(commentsExtras = it.commentsExtras.copy(isAnimeCommentsLoading = false)) }
            }
        }
    }

    fun saveCommentDisplayName(raw: String, onSaved: (() -> Unit)? = null) {
        val cleaned = ProfileNameValidator.sanitizeInput(raw).trim()
        val error = ProfileNameValidator.validationError(cleaned)
        if (error != null) {
            _uiState.update { it.copy(commentsExtras = it.commentsExtras.copy(statusError = error)) }
            return
        }
        viewModelScope.launch {
            repository.setDisplayName(cleaned)
            _uiState.update {
                it.copy(
                    commentsExtras = it.commentsExtras.copy(
                        profileDisplayName = cleaned,
                        statusError = null
                    )
                )
            }
            onSaved?.invoke()
        }
    }

    fun switchCommentMode(mode: CommentTabMode) {
        _uiState.update {
            it.copy(commentsExtras = it.commentsExtras.copy(commentMode = mode, statusError = null))
        }
        if (mode == CommentTabMode.LIVE) {
            ensureLiveChatConnected()
        } else {
            loadAnimeCommentsIfNeeded()
        }
    }

    fun onCommentsPanelOpened() {
        viewModelScope.launch {
            val prefs = repository.preferencesFlow.first()
            val uid = repository.ensureCommentUserId()
            val configured = repository.commentsBackendClient.isConfigured(prefs.commentsBackendUrl)
            _uiState.update { cur ->
                cur.copy(
                    commentsExtras = cur.commentsExtras.copy(
                        isBackendConfigured = configured,
                        currentUserId = uid,
                        selectedAvatarUrl = prefs.commentAvatarUrl,
                        selectedAvatarName = prefs.commentAvatarName
                    )
                )
            }
            if (_uiState.value.commentsExtras.commentMode == CommentTabMode.LIVE) {
                ensureLiveChatConnected()
            } else {
                loadAnimeCommentsIfNeeded()
            }
        }
    }

    fun clearCommentError() {
        _uiState.update { it.copy(commentsExtras = it.commentsExtras.copy(statusError = null)) }
    }

    fun ensureLiveChatConnected() {
        if (liveChatConnection != null) return
        viewModelScope.launch {
            val prefs = repository.preferencesFlow.first()
            val configured = repository.commentsBackendClient.isConfigured(prefs.commentsBackendUrl)
            val uid = repository.ensureCommentUserId()
            _uiState.update { cur ->
                cur.copy(
                    commentsExtras = cur.commentsExtras.copy(
                        isBackendConfigured = configured,
                        currentUserId = uid,
                        selectedAvatarUrl = prefs.commentAvatarUrl,
                        selectedAvatarName = prefs.commentAvatarName,
                        profileDisplayName = prefs.displayName,
                        isLiveHistoryLoading = configured && cur.commentsExtras.liveMessages.isEmpty()
                    )
                )
            }
            if (!configured) return@launch
            liveChatConnection = repository.connectGlobalLiveChat { event ->
                when (event) {
                    is LiveChatEvent.Connected -> {
                        _uiState.update { cur ->
                            cur.copy(commentsExtras = cur.commentsExtras.copy(isLiveConnected = true, statusError = null))
                        }
                    }
                    is LiveChatEvent.History -> {
                        _uiState.update { cur ->
                            cur.copy(
                                commentsExtras = cur.commentsExtras.copy(
                                    isLiveConnected = true,
                                    isLiveHistoryLoading = false,
                                    liveMessages = event.messages.take(300),
                                    liveOnlineCount = event.onlineCount
                                )
                            )
                        }
                    }
                    is LiveChatEvent.NewMessage -> {
                        _uiState.update { cur ->
                            val updated = (listOf(event.message) + cur.commentsExtras.liveMessages)
                                .distinctBy { it.id }
                                .take(300)
                            cur.copy(
                                commentsExtras = cur.commentsExtras.copy(
                                    isLiveHistoryLoading = false,
                                    liveMessages = updated,
                                    liveOnlineCount = event.onlineCount
                                )
                            )
                        }
                    }
                    is LiveChatEvent.LikeUpdated -> {
                        _uiState.update { cur ->
                            cur.copy(
                                commentsExtras = cur.commentsExtras.copy(
                                    liveMessages = cur.commentsExtras.liveMessages.map { m ->
                                        if (m.id == event.messageId) m.copy(likes = event.likes) else m
                                    }
                                )
                            )
                        }
                    }
                    is LiveChatEvent.Deleted -> {
                        val toRemove = (event.deletedIds + event.messageId).toSet()
                        _uiState.update { cur ->
                            cur.copy(
                                commentsExtras = cur.commentsExtras.copy(
                                    liveMessages = cur.commentsExtras.liveMessages.filterNot { it.id in toRemove },
                                    ownLiveIds = cur.commentsExtras.ownLiveIds - toRemove,
                                    likedLiveIds = cur.commentsExtras.likedLiveIds - toRemove
                                )
                            )
                        }
                    }
                    is LiveChatEvent.Error -> {
                        _uiState.update { cur ->
                            cur.copy(
                                commentsExtras = cur.commentsExtras.copy(
                                    isLiveHistoryLoading = false,
                                    statusError = event.message
                                )
                            )
                        }
                    }
                    is LiveChatEvent.Disconnected -> {
                        liveChatConnection = null
                        _uiState.update { cur ->
                            cur.copy(
                                commentsExtras = cur.commentsExtras.copy(
                                    isLiveConnected = false,
                                    isLiveHistoryLoading = false
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun sendLiveMessage(
        content: String,
        gifUrl: String? = null,
        replyTo: LiveChatMessage? = null,
        attachAnimeCard: SharedAnimeCard? = null
    ) {
        val clean = content.trim()
        val safeGif = gifUrl?.takeIf { SafeGifFilter.isSafeGifUrl(it) }
        if (!gifUrl.isNullOrBlank() && safeGif == null) {
            _uiState.update {
                it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Only safe GIFs are allowed."))
            }
            return
        }
        if (clean.isNotEmpty() && ProfanityFilter.containsProfanity(clean)) {
            _uiState.update {
                it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Please keep chat respectful — profanity is not allowed."))
            }
            return
        }
        if (clean.isEmpty() && safeGif == null) return

        viewModelScope.launch {
            val prefs = repository.preferencesFlow.first()
            if (ReservedNameFilter.isPlaceholderOrEmpty(prefs.displayName)) {
                _uiState.update {
                    it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Please set a username before commenting."))
                }
                return@launch
            }
            val uid = repository.ensureCommentUserId()
            val author = repository.resolveCommentAuthor(prefs)
            if (ReservedNameFilter.isReserved(author)) {
                _uiState.update {
                    it.copy(commentsExtras = it.commentsExtras.copy(statusError = "That username is reserved. Please pick another name."))
                }
                return@launch
            }
            val avatarUrl = prefs.commentAvatarUrl.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
            val initials = author.split(" ").filter { it.isNotBlank() }.take(2)
                .joinToString("") { it.first().uppercase() }.ifBlank { "AL" }
            val replyPreview = replyTo?.let {
                it.content.ifBlank { if (!it.gifUrl.isNullOrBlank()) "[GIF]" else "" }.take(80)
            }
            val configured = repository.commentsBackendClient.isConfigured(prefs.commentsBackendUrl)
            if (configured) {
                var conn = liveChatConnection
                var sent = conn?.sendMessage(
                    userId = uid,
                    author = author,
                    avatarUrl = avatarUrl,
                    content = clean,
                    gifUrl = safeGif,
                    replyToId = replyTo?.id,
                    replyToAuthor = replyTo?.author,
                    replyToPreview = replyPreview,
                    attachedAnime = attachAnimeCard
                ) ?: false

                if (!sent) {
                    _uiState.update {
                        it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Reconnecting and retrying..."))
                    }
                    liveChatConnection = null
                    ensureLiveChatConnected()
                    var attempt = 0
                    while (attempt < 9 && !sent) {
                        delay(200L)
                        conn = liveChatConnection
                        if (conn != null && _uiState.value.commentsExtras.isLiveConnected) {
                            sent = conn.sendMessage(
                                userId = uid,
                                author = author,
                                avatarUrl = avatarUrl,
                                content = clean,
                                gifUrl = safeGif,
                                replyToId = replyTo?.id,
                                replyToAuthor = replyTo?.author,
                                replyToPreview = replyPreview,
                                attachedAnime = attachAnimeCard
                            )
                        }
                        attempt++
                    }
                }

                if (sent) {
                    _uiState.update { cur ->
                        cur.copy(
                            commentsExtras = cur.commentsExtras.copy(
                                statusError = null,
                                commentPostSuccessNonce = if (replyTo == null) {
                                    cur.commentsExtras.commentPostSuccessNonce + 1
                                } else {
                                    cur.commentsExtras.commentPostSuccessNonce
                                }
                            )
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Could not send message. Please try again."))
                    }
                }
                return@launch
            }
            val localMsg = LiveChatMessage(
                id = "live_local_${System.currentTimeMillis()}",
                userId = uid,
                author = author,
                avatarInitials = initials,
                content = clean,
                timeAgo = "Just now",
                likes = 0,
                gifUrl = safeGif,
                replyToId = replyTo?.id,
                replyToAuthor = replyTo?.author,
                replyToPreview = replyPreview,
                attachedAnime = attachAnimeCard,
                createdAtMs = System.currentTimeMillis(),
                avatarUrl = avatarUrl
            )
            _uiState.update { cur ->
                cur.copy(
                    commentsExtras = cur.commentsExtras.copy(
                        statusError = null,
                        ownLiveIds = cur.commentsExtras.ownLiveIds + localMsg.id,
                        liveMessages = (listOf(localMsg) + cur.commentsExtras.liveMessages).take(300),
                        commentPostSuccessNonce = if (replyTo == null) {
                            cur.commentsExtras.commentPostSuccessNonce + 1
                        } else {
                            cur.commentsExtras.commentPostSuccessNonce
                        }
                    )
                )
            }
        }
    }

    fun toggleLiveLike(messageId: String) {
        val alreadyLiked = messageId in _uiState.value.commentsExtras.likedLiveIds
        _uiState.update { cur ->
            val extras = cur.commentsExtras
            cur.copy(
                commentsExtras = extras.copy(
                    likedLiveIds = if (alreadyLiked) extras.likedLiveIds - messageId else extras.likedLiveIds + messageId,
                    liveMessages = extras.liveMessages.map { m ->
                        if (m.id == messageId) {
                            m.copy(likes = if (alreadyLiked) (m.likes - 1).coerceAtLeast(0) else m.likes + 1)
                        } else m
                    }
                )
            )
        }
        viewModelScope.launch {
            val uid = repository.ensureCommentUserId()
            liveChatConnection?.toggleLike(uid, messageId)
        }
    }

    fun deleteLiveMessage(messageId: String) {
        _uiState.update { cur ->
            val extras = cur.commentsExtras
            val toRemove = collectLiveDescendantIds(extras.liveMessages, messageId)
            cur.copy(
                commentsExtras = extras.copy(
                    liveMessages = extras.liveMessages.filterNot { it.id in toRemove },
                    ownLiveIds = extras.ownLiveIds - toRemove,
                    likedLiveIds = extras.likedLiveIds - toRemove
                )
            )
        }
        viewModelScope.launch {
            val uid = repository.ensureCommentUserId()
            liveChatConnection?.deleteMessage(uid, messageId)
        }
    }

    private fun collectLiveDescendantIds(messages: List<LiveChatMessage>, rootId: String): Set<String> {
        val toDelete = linkedSetOf(rootId)
        val queue = ArrayDeque<String>()
        queue.add(rootId)
        while (queue.isNotEmpty()) {
            val parentId = queue.removeFirst()
            for (msg in messages) {
                if (msg.replyToId == parentId && toDelete.add(msg.id)) {
                    queue.add(msg.id)
                }
            }
        }
        return toDelete
    }

    fun loadGifs(query: String = "") {
        gifFetchJob?.cancel()
        gifFetchJob = viewModelScope.launch {
            _uiState.update { cur ->
                cur.copy(
                    commentsExtras = cur.commentsExtras.copy(
                        gifPicker = cur.commentsExtras.gifPicker.copy(isLoading = true, blockedNsfw = false)
                    )
                )
            }
            val result = repository.fetchSfwGifs(category = "happy", query = query)
            _uiState.update { cur ->
                cur.copy(
                    commentsExtras = cur.commentsExtras.copy(
                        gifPicker = cur.commentsExtras.gifPicker.copy(
                            isLoading = false,
                            gifs = result.gifs,
                            keywordSearchEnabled = result.keywordSearchEnabled,
                            blockedNsfw = result.blockedNsfw
                        )
                    )
                )
            }
        }
    }

    fun addComment(
        content: String,
        gifUrl: String? = null,
        parentCommentId: String? = null,
        replyToAuthor: String? = null
    ) {
        val clean = content.trim()
        val safeGif = gifUrl?.takeIf { SafeGifFilter.isSafeGifUrl(it) }
        if (!gifUrl.isNullOrBlank() && safeGif == null) {
            _uiState.update {
                it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Only safe GIFs are allowed."))
            }
            return
        }
        if (clean.isNotEmpty() && ProfanityFilter.containsProfanity(clean)) {
            _uiState.update {
                it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Please keep chat respectful — profanity is not allowed."))
            }
            return
        }
        if (clean.isEmpty() && safeGif == null) return
        val episodeTag = "Ep ${_uiState.value.currentEpisodeNumber}"
        viewModelScope.launch {
            val prefs = repository.preferencesFlow.first()
            if (ReservedNameFilter.isPlaceholderOrEmpty(prefs.displayName)) {
                _uiState.update {
                    it.copy(commentsExtras = it.commentsExtras.copy(statusError = "Please set a username before commenting."))
                }
                return@launch
            }
            val author = repository.resolveCommentAuthor(prefs)
            if (ReservedNameFilter.isReserved(author)) {
                _uiState.update {
                    it.copy(commentsExtras = it.commentsExtras.copy(statusError = "That username is reserved. Please pick another name."))
                }
                return@launch
            }
            val avatarUrl = prefs.commentAvatarUrl.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
            val initials = author.split(" ").filter { it.isNotBlank() }.take(2)
                .joinToString("") { it.first().uppercase() }.ifBlank { "AL" }
            val remote = repository.postAnimeComment(
                animeId = animeId,
                content = clean,
                gifUrl = safeGif,
                parentCommentId = parentCommentId,
                replyToAuthor = replyToAuthor,
                episodeTag = episodeTag
            )
            if (remote != null) {
                if (remote.isSuccess) {
                    val posted = remote.getOrThrow()
                    if (parentCommentId == null) {
                        _uiState.update { cur ->
                            cur.copy(
                                comments = listOf(posted) + cur.comments,
                                ownCommentIds = cur.ownCommentIds + posted.id,
                                commentsExtras = cur.commentsExtras.copy(
                                    statusError = null,
                                    totalCommentsCount = cur.commentsExtras.totalCommentsCount + 1,
                                    commentPostSuccessNonce = cur.commentsExtras.commentPostSuccessNonce + 1
                                )
                            )
                        }
                    } else {
                        val replyObj = CommentReply(
                            id = posted.id,
                            author = posted.author,
                            avatarInitials = posted.avatarInitials,
                            content = posted.content,
                            timeAgo = posted.timeAgo,
                            likes = 0,
                            gifUrl = posted.gifUrl,
                            replyToAuthor = replyToAuthor,
                            userId = posted.userId,
                            createdAtMs = posted.createdAtMs,
                            avatarUrl = posted.avatarUrl
                        )
                        _uiState.update { cur ->
                            cur.copy(
                                ownReplyIds = cur.ownReplyIds + replyObj.id,
                                comments = cur.comments.map { c ->
                                    if (c.id == parentCommentId) c.copy(replies = c.replies + replyObj) else c
                                },
                                commentsExtras = cur.commentsExtras.copy(
                                    statusError = null,
                                    totalCommentsCount = cur.commentsExtras.totalCommentsCount + 1
                                )
                            )
                        }
                    }
                } else {
                    _uiState.update { cur ->
                        cur.copy(
                            commentsExtras = cur.commentsExtras.copy(
                                statusError = remote.exceptionOrNull()?.message ?: "Could not post comment"
                            )
                        )
                    }
                }
                return@launch
            }
            val newId = "player_${System.currentTimeMillis()}"
            if (parentCommentId == null) {
                val newComment = AnimeComment(
                    id = newId,
                    author = author,
                    avatarInitials = initials,
                    content = clean,
                    timeAgo = "Just now",
                    likes = 0,
                    episodeTag = episodeTag,
                    gifUrl = safeGif,
                    createdAtMs = System.currentTimeMillis(),
                    avatarUrl = avatarUrl
                )
                _uiState.update {
                    it.copy(
                        comments = listOf(newComment) + it.comments,
                        ownCommentIds = it.ownCommentIds + newId,
                        commentsExtras = it.commentsExtras.copy(
                            statusError = null,
                            totalCommentsCount = maxOf(it.commentsExtras.totalCommentsCount + 1, it.comments.size + 1),
                            commentPostSuccessNonce = it.commentsExtras.commentPostSuccessNonce + 1
                        )
                    )
                }
            } else {
                val reply = CommentReply(
                    id = newId,
                    author = author,
                    avatarInitials = initials,
                    content = clean,
                    timeAgo = "Just now",
                    likes = 0,
                    gifUrl = safeGif,
                    replyToAuthor = replyToAuthor,
                    createdAtMs = System.currentTimeMillis(),
                    avatarUrl = avatarUrl
                )
                _uiState.update { state ->
                    state.copy(
                        ownReplyIds = state.ownReplyIds + newId,
                        comments = state.comments.map { c ->
                            if (c.id == parentCommentId) c.copy(replies = c.replies + reply) else c
                        },
                        commentsExtras = state.commentsExtras.copy(
                            statusError = null,
                            totalCommentsCount = state.commentsExtras.totalCommentsCount + 1
                        )
                    )
                }
            }
        }
    }

    fun toggleCommentLike(commentId: String) {
        val alreadyLiked = commentId in _uiState.value.likedCommentIds
        _uiState.update { state ->
            val nextLiked = if (alreadyLiked) state.likedCommentIds - commentId else state.likedCommentIds + commentId
            state.copy(
                likedCommentIds = nextLiked,
                comments = state.comments.map { c ->
                    if (c.id == commentId) {
                        c.copy(likes = if (alreadyLiked) (c.likes - 1).coerceAtLeast(0) else c.likes + 1)
                    } else c
                }
            )
        }
        viewModelScope.launch {
            repository.toggleAnimeCommentLike(animeId, commentId)?.onSuccess { (liked, count) ->
                _uiState.update { state ->
                    state.copy(
                        likedCommentIds = if (liked) state.likedCommentIds + commentId else state.likedCommentIds - commentId,
                        comments = state.comments.map { c -> if (c.id == commentId) c.copy(likes = count) else c }
                    )
                }
            }
        }
    }

    fun deleteComment(commentId: String) {
        val state = _uiState.value
        val target = state.comments.firstOrNull { it.id == commentId } ?: return
        val uid = state.commentsExtras.currentUserId
        val isOwn = commentId in state.ownCommentIds ||
            target.author == "You" ||
            (uid.isNotBlank() && target.userId == uid)
        if (!isOwn) return
        val replyIds = target.replies.map { it.id }.toSet()
        val removedCount = 1 + replyIds.size
        _uiState.update { cur ->
            cur.copy(
                comments = cur.comments.filterNot { it.id == commentId },
                ownCommentIds = cur.ownCommentIds - commentId,
                likedCommentIds = cur.likedCommentIds - commentId,
                ownReplyIds = cur.ownReplyIds - replyIds,
                likedReplyIds = cur.likedReplyIds - replyIds,
                commentsExtras = cur.commentsExtras.copy(
                    totalCommentsCount = (cur.commentsExtras.totalCommentsCount - removedCount).coerceAtLeast(0)
                )
            )
        }
        viewModelScope.launch {
            repository.deleteAnimeComment(animeId, commentId)
        }
    }

    fun replyToComment(parentCommentId: String, content: String) {
        addComment(content = content, parentCommentId = parentCommentId)
    }

    fun toggleReplyLike(parentCommentId: String, replyId: String) {
        val alreadyLiked = replyId in _uiState.value.likedReplyIds
        _uiState.update { state ->
            val nextLiked = if (alreadyLiked) state.likedReplyIds - replyId else state.likedReplyIds + replyId
            state.copy(
                likedReplyIds = nextLiked,
                comments = state.comments.map { comment ->
                    if (comment.id == parentCommentId) {
                        comment.copy(
                            replies = comment.replies.map { reply ->
                                if (reply.id == replyId) {
                                    reply.copy(
                                        likes = if (alreadyLiked) (reply.likes - 1).coerceAtLeast(0) else reply.likes + 1
                                    )
                                } else reply
                            }
                        )
                    } else comment
                }
            )
        }
        viewModelScope.launch {
            repository.toggleAnimeCommentLike(animeId, replyId)?.onSuccess { (liked, count) ->
                _uiState.update { state ->
                    state.copy(
                        likedReplyIds = if (liked) state.likedReplyIds + replyId else state.likedReplyIds - replyId,
                        comments = state.comments.map { comment ->
                            if (comment.id == parentCommentId) {
                                comment.copy(
                                    replies = comment.replies.map { reply ->
                                        if (reply.id == replyId) reply.copy(likes = count) else reply
                                    }
                                )
                            } else comment
                        }
                    )
                }
            }
        }
    }

    fun deleteReply(parentCommentId: String, replyId: String) {
        val state = _uiState.value
        val parent = state.comments.firstOrNull { it.id == parentCommentId }
        val targetReply = parent?.replies?.firstOrNull { it.id == replyId } ?: return
        val uid = state.commentsExtras.currentUserId
        val isOwn = replyId in state.ownReplyIds ||
            targetReply.author == "You" ||
            (uid.isNotBlank() && targetReply.userId == uid)
        if (!isOwn) return
        _uiState.update { cur ->
            cur.copy(
                ownReplyIds = cur.ownReplyIds - replyId,
                likedReplyIds = cur.likedReplyIds - replyId,
                comments = cur.comments.map { comment ->
                    if (comment.id == parentCommentId) {
                        comment.copy(replies = comment.replies.filterNot { it.id == replyId })
                    } else comment
                },
                commentsExtras = cur.commentsExtras.copy(
                    totalCommentsCount = (cur.commentsExtras.totalCommentsCount - 1).coerceAtLeast(0)
                )
            )
        }
        viewModelScope.launch {
            repository.deleteAnimeComment(animeId, replyId)
        }
    }

    fun reportComment(commentId: String) {
        viewModelScope.launch {
            val res = repository.reportAnimeComment(animeId, commentId)
            _uiState.update { cur ->
                cur.copy(
                    commentsExtras = cur.commentsExtras.copy(
                        statusError = if (res == null || res.isSuccess) {
                            "Comment reported. Thank you for helping keep chat safe."
                        } else {
                            "Could not report comment right now."
                        }
                    )
                )
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.update { it.copy(playbackSpeed = speed) }
    }

    fun setSpeedOverride(speed: Float?) {
        _uiState.update { it.copy(speedOverride = speed) }
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)
        _uiState.update { state ->
            val idx = speeds.indexOf(state.playbackSpeed)
            val next = speeds[(idx + 1) % speeds.size]
            state.copy(playbackSpeed = next)
        }
    }

    fun toggleLock() {
        _uiState.update { it.copy(controlsLocked = !it.controlsLocked) }
    }

    fun toggleFullscreen() {
        _uiState.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _uiState.update { state ->
            if (state.isFullscreen == fullscreen) state else state.copy(isFullscreen = fullscreen)
        }
    }

    fun cycleAspectMode() {
        val all = VideoAspectMode.entries
        _uiState.update { state ->
            val nextIdx = (all.indexOf(state.aspectMode) + 1) % all.size
            state.copy(aspectMode = all[nextIdx])
        }
    }

    fun setVolume(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        if (clamped > 0.01f) {
            preMuteVolume = clamped
        }
        _uiState.update { it.copy(volume = clamped, isMuted = clamped <= 0.01f) }
    }

    fun toggleMute() {
        _uiState.update { state ->
            if (state.isMuted) {
                val restored = preMuteVolume.coerceIn(0.15f, 1f)
                state.copy(volume = restored, isMuted = false)
            } else {
                if (state.volume > 0.01f) {
                    preMuteVolume = state.volume
                }
                state.copy(isMuted = true)
            }
        }
    }

    fun syncSystemVolume(fraction: Float, muted: Boolean) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (!muted && clamped > 0.01f) {
            preMuteVolume = clamped
        }
        _uiState.update { state ->
            if (kotlin.math.abs(state.volume - clamped) < 0.01f && state.isMuted == muted) {
                state
            } else {
                state.copy(volume = clamped, isMuted = muted)
            }
        }
    }

    fun openSubtitleDelay() {
        _uiState.update { it.copy(pendingSubtitleDelaySeconds = it.subtitleDelaySeconds) }
    }

    fun adjustPendingSubtitleDelay(deltaSeconds: Float) {
        _uiState.update { state ->
            val raw = (state.pendingSubtitleDelaySeconds + deltaSeconds).coerceIn(-30f, 30f)
            val rounded = kotlin.math.round(raw * 10f) / 10f
            state.copy(pendingSubtitleDelaySeconds = rounded)
        }
    }

    fun applySubtitleDelay() {
        _uiState.update { it.copy(subtitleDelaySeconds = it.pendingSubtitleDelaySeconds) }
    }

    fun restoreNormalServerAndReload() {
        viewModelScope.launch {
            repository.setServerMode(ServerMode.NORMAL)
            loadEpisode(_uiState.value.currentEpisodeNumber)
        }
    }

    fun persistProgressNow() {
        val state = _uiState.value
        val stream = state.stream ?: return
        if (state.awaitingNewEpisodeMedia || stream.episodeNumber != state.currentEpisodeNumber) return
        saveProgressSnapshot(
            stream = stream,
            positionSec = _positionSeconds.value,
            durationSec = state.effectiveDurationSeconds,
            audio = state.selectedAudio
        )
    }

    private fun saveProgressSnapshot(
        stream: EpisodeStreamResponse,
        positionSec: Int,
        durationSec: Int,
        audio: AudioType
    ) {
        viewModelScope.launch {
            repository.saveWatchProgress(
                animeId = stream.animeId,
                title = stream.animeTitle,
                posterKey = stream.posterKey,
                accentColor = stream.accentColor,
                episodeNumber = stream.episodeNumber,
                episodeTitle = stream.episodeTitle,
                positionSeconds = positionSec,
                durationSeconds = durationSec.coerceAtLeast(1),
                audioType = audio
            )
        }
    }

    override fun onCleared() {
        liveChatConnection?.close()
        liveChatConnection = null
        persistProgressNow()
        super.onCleared()
    }
}

internal class SeekProgressGuard(
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val guardWindowMs: Long = 3_500L
) {
    @Volatile
    var pendingTargetSec: Int? = null
        private set

    @Volatile
    private var guardUntilMs: Long = 0L

    fun clear() {
        pendingTargetSec = null
        guardUntilMs = 0L
    }

    fun nextBasePosition(currentPositionSec: Int): Int {
        val target = pendingTargetSec
        return if (target != null && nowProvider() < guardUntilMs) target else currentPositionSec
    }

    fun onSeekDispatched(targetSec: Int) {
        pendingTargetSec = targetSec
        guardUntilMs = nowProvider() + guardWindowMs
    }

    fun shouldAcceptPolledPosition(polledPosSec: Int): Boolean {
        val target = pendingTargetSec ?: return true
        return when {
            kotlin.math.abs(polledPosSec - target) <= 2 -> {
                clear()
                true
            }
            nowProvider() < guardUntilMs -> false
            else -> {
                clear()
                true
            }
        }
    }
}
