package com.example.data.player

import com.example.data.model.SubtitleTrack
import com.example.util.AniLabDiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class SubtitleCandidateTarget(
    val normalizedUrl: String,
    val language: String,
    val code: String,
    val referer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val providerId: String = ""
)

data class ParsedSubtitleSample(
    val normalizedUrl: String,
    val cues: List<VttCue>,
    val isPartialPreview: Boolean,
    val coveredEndMs: Long
) {
    fun hasCueNear(timestampMs: Long, toleranceMs: Long = 5_000L): Boolean {
        if (cues.isEmpty()) return false
        val winStart = (timestampMs - toleranceMs).coerceAtLeast(0L)
        val winEnd = timestampMs + toleranceMs
        var lo = 0
        var hi = cues.lastIndex
        var idx = cues.size
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].endMs >= winStart) {
                idx = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        for (i in idx until cues.size) {
            val cue = cues[i]
            if (cue.startMs > winEnd) break
            if (cue.text.isNotBlank() && cue.endMs >= winStart && cue.startMs <= winEnd) {
                return true
            }
        }
        return false
    }
}

data class SubtitleBatchValidationUpdate(
    val verifiedUrls: Set<String>,
    val rejectedUrls: Set<String>,
    val pendingUrls: Set<String>,
    val isComplete: Boolean
)

object SubtitleValidator {

    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val TOLERANCE_MS = 5_000L

    private data class CachedValidationEntry(
        val working: Boolean,
        val cues: List<VttCue>,
        val isPartialPreview: Boolean,
        val coveredEndMs: Long,
        val timestampMs: Long
    )

    private val validationCache = ConcurrentHashMap<String, CachedValidationEntry>()

    fun getCachedFullCues(normalizedUrl: String): List<VttCue>? {
        val norm = VttSubtitleParser.normalizeSubtitleUrl(normalizedUrl)
        val entry = validationCache[norm] ?: return null
        val age = System.currentTimeMillis() - entry.timestampMs
        if (age > CACHE_TTL_MS) return null
        if (!entry.working || entry.isPartialPreview || entry.cues.isEmpty()) return null
        return entry.cues
    }

    fun isCachedRejected(normalizedUrl: String): Boolean {
        val norm = VttSubtitleParser.normalizeSubtitleUrl(normalizedUrl)
        val entry = validationCache[norm] ?: return false
        val age = System.currentTimeMillis() - entry.timestampMs
        if (age > CACHE_TTL_MS) return false
        return !entry.working
    }

    fun isCachedVerified(normalizedUrl: String): Boolean {
        val norm = VttSubtitleParser.normalizeSubtitleUrl(normalizedUrl)
        val entry = validationCache[norm] ?: return false
        val age = System.currentTimeMillis() - entry.timestampMs
        if (age > CACHE_TTL_MS) return false
        return entry.working && entry.cues.isNotEmpty()
    }

    fun clearCacheForTesting() {
        validationCache.clear()
    }

    fun prioritizeCandidates(
        tracks: List<SubtitleTrack>,
        onlyEnJa: Boolean,
        preferredProviderId: String = ""
    ): List<SubtitleCandidateTarget> {
        val nonOff = tracks.filter {
            !it.code.equals("OFF", ignoreCase = true) &&
                it.url.isNotBlank() &&
                !VttSubtitleParser.isOfflineTrack(it)
        }
        val langFiltered = if (onlyEnJa) {
            val enJa = nonOff.filter {
                VttSubtitleParser.isEnglishOrJapaneseSubtitle(it.language, it.code)
            }
            if (enJa.isNotEmpty()) {
                enJa
            } else {
                nonOff.filterNot {
                    VttSubtitleParser.isExplicitlyNonEnglishOrJapanese(it.language, it.code)
                }.ifEmpty { nonOff }
            }
        } else {
            nonOff
        }
        return langFiltered
            .mapNotNull { t ->
                val norm = VttSubtitleParser.normalizeSubtitleUrl(t.url)
                if (!norm.startsWith("http://", true) && !norm.startsWith("https://", true)) {
                    null
                } else {
                    SubtitleCandidateTarget(
                        normalizedUrl = norm,
                        language = t.language,
                        code = t.code,
                        referer = t.referer,
                        headers = t.headers,
                        providerId = t.providerId
                    )
                }
            }
            .distinctBy { it.normalizedUrl }
            .sortedWith(
                compareBy<SubtitleCandidateTarget> { priorityRank(it, preferredProviderId) }
            )
    }

    private fun priorityRank(target: SubtitleCandidateTarget, preferredProviderId: String): Int {
        val isPrefProv = preferredProviderId.isNotBlank() &&
            target.providerId.equals(preferredProviderId, ignoreCase = true)
        val langLower = target.language.lowercase()
        val codeUpper = target.code.uppercase()
        val isEnglish = langLower.contains("eng") || codeUpper == "EN" || codeUpper == "ENG"
        val isJapanese = langLower.contains("jap") || langLower.contains("nihongo") ||
            langLower.contains("romaji") || codeUpper == "JA" || codeUpper == "JPN"
        return when {
            isPrefProv && isEnglish -> 0
            isEnglish -> 1
            isPrefProv && isJapanese -> 2
            isJapanese -> 3
            VttSubtitleParser.isEnglishOrJapaneseSubtitle(target.language, target.code) -> 4
            else -> 5
        }
    }

    suspend fun validateInBatchesOfFour(
        client: OkHttpClient,
        candidates: List<SubtitleCandidateTarget>,
        batchSize: Int = 4,
        maxValidationMs: Long = 7_500L,
        onBatchUpdate: suspend (SubtitleBatchValidationUpdate) -> Unit
    ) = withContext(Dispatchers.IO) {
        val cleanCandidates = candidates.distinctBy { it.normalizedUrl }
        if (cleanCandidates.isEmpty()) {
            onBatchUpdate(
                SubtitleBatchValidationUpdate(
                    verifiedUrls = emptySet(),
                    rejectedUrls = emptySet(),
                    pendingUrls = emptySet(),
                    isComplete = true
                )
            )
            return@withContext
        }

        val parsedSamples = LinkedHashMap<String, ParsedSubtitleSample>()
        val failedFetchUrls = LinkedHashSet<String>()
        val allUrls = cleanCandidates.map { it.normalizedUrl }.toSet()
        val processedUrls = LinkedHashSet<String>()
        var lastMajoritySurviving: Set<String> = emptySet()
        var lastRejectedByVote: Set<String> = emptySet()
        var emittedComplete = false

        val batches = cleanCandidates.chunked(batchSize.coerceAtLeast(1))
        val completedWithinBudget = kotlinx.coroutines.withTimeoutOrNull(maxValidationMs) {
            for ((index, batch) in batches.withIndex()) {
                val results = coroutineScope {
                    batch.map { target ->
                        async {
                            target to fetchSample(client, target)
                        }
                    }.awaitAll()
                }
                results.forEach { (target, sample) ->
                    processedUrls += target.normalizedUrl
                    if (sample == null || sample.cues.isEmpty()) {
                        failedFetchUrls += target.normalizedUrl
                    } else {
                        parsedSamples[target.normalizedUrl] = sample
                    }
                }

                val sampleList = parsedSamples.values.toList()
                val majoritySurvivingUrls = voteWorkingTracksByMajority(sampleList)
                val rejectedByVote = sampleList
                    .map { it.normalizedUrl }
                    .filter { it !in majoritySurvivingUrls }
                    .toSet()

                lastMajoritySurviving = majoritySurvivingUrls
                lastRejectedByVote = rejectedByVote

                val allRejected = failedFetchUrls + rejectedByVote
                val isLast = index == batches.lastIndex
                if (isLast) {
                    val now = System.currentTimeMillis()
                    rejectedByVote.forEach { badUrl ->
                        validationCache[badUrl] = CachedValidationEntry(
                            working = false,
                            cues = emptyList(),
                            isPartialPreview = false,
                            coveredEndMs = 0L,
                            timestampMs = now
                        )
                    }
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_VALIDATE_DONE",
                        "tested=${cleanCandidates.size} working=${majoritySurvivingUrls.size} failedFetch=${failedFetchUrls.size} voteEliminated=${rejectedByVote.size}"
                    )
                    emittedComplete = true
                } else {
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_VALIDATE_BATCH",
                        "batch=${index + 1}/${batches.size} working=${majoritySurvivingUrls.size} failed=${allRejected.size}"
                    )
                }

                onBatchUpdate(
                    SubtitleBatchValidationUpdate(
                        verifiedUrls = majoritySurvivingUrls,
                        rejectedUrls = allRejected,
                        pendingUrls = if (isLast) emptySet() else (allUrls - processedUrls),
                        isComplete = isLast
                    )
                )
            }
            true
        } ?: false

        if (!emittedComplete) {
            val remainingPending = allUrls - processedUrls
            val survivingOnBudget = (lastMajoritySurviving + remainingPending).toSet()
            AniLabDiagnosticLogger.logSubtitle(
                "SUB_VALIDATE_TIMEOUT",
                "withinBudget=$completedWithinBudget processed=${processedUrls.size}/${cleanCandidates.size} kept=${survivingOnBudget.size}"
            )
            onBatchUpdate(
                SubtitleBatchValidationUpdate(
                    verifiedUrls = survivingOnBudget,
                    rejectedUrls = failedFetchUrls + lastRejectedByVote,
                    pendingUrls = emptySet(),
                    isComplete = true
                )
            )
        }
    }

    private suspend fun fetchSample(
        client: OkHttpClient,
        target: SubtitleCandidateTarget
    ): ParsedSubtitleSample? {
        val norm = target.normalizedUrl
        val now = System.currentTimeMillis()
        validationCache[norm]?.let { cached ->
            if (now - cached.timestampMs < CACHE_TTL_MS) {
                return if (cached.working && cached.cues.isNotEmpty()) {
                    ParsedSubtitleSample(
                        normalizedUrl = norm,
                        cues = cached.cues,
                        isPartialPreview = cached.isPartialPreview,
                        coveredEndMs = cached.coveredEndMs
                    )
                } else {
                    null
                }
            }
        }

        val preview = VttSubtitleParser.fetchPreviewForValidation(
            client = client,
            url = norm,
            referer = target.referer,
            headers = target.headers,
            languageHint = target.language
        )
        if (preview.cues.isEmpty()) {
            validationCache[norm] = CachedValidationEntry(
                working = false,
                cues = emptyList(),
                isPartialPreview = preview.isPartialPreview,
                coveredEndMs = 0L,
                timestampMs = now
            )
            return null
        }

        validationCache[norm] = CachedValidationEntry(
            working = true,
            cues = preview.cues,
            isPartialPreview = preview.isPartialPreview,
            coveredEndMs = preview.coveredEndMs,
            timestampMs = now
        )
        return ParsedSubtitleSample(
            normalizedUrl = norm,
            cues = preview.cues,
            isPartialPreview = preview.isPartialPreview,
            coveredEndMs = preview.coveredEndMs
        )
    }

    /**
     * Majority timestamp-window dialogue voting:
     * - Does NOT require matching text (works across English, Japanese, Romaji, or mixed signs).
     * - Selects dialogue anchor timestamps where the strict majority (>50%) of tracks have ANY text within ±5s.
     * - Eliminates broken, watermark-only, spam, or badly desynced tracks that miss majority dialogue anchors.
     */
    internal fun voteWorkingTracksByMajority(samples: List<ParsedSubtitleSample>): Set<String> {
        val nonEmpty = samples.filter { it.cues.isNotEmpty() }
        if (nonEmpty.isEmpty()) return emptySet()

        val maxCueCount = nonEmpty.maxOf { it.cues.size }
        val nonSpam = if (maxCueCount >= 10) {
            nonEmpty.filter { s ->
                val isTinyWatermarkSpam = s.cues.size <= 2 &&
                    s.cues.any { (it.endMs - it.startMs) > 60_000L }
                !isTinyWatermarkSpam
            }.ifEmpty { nonEmpty }
        } else {
            nonEmpty
        }

        if (nonSpam.size < 3) {
            return nonSpam.map { it.normalizedUrl }.toSet()
        }

        // Gather candidate dialogue midpoints from each track
        val rawCandidateTimes = ArrayList<Long>()
        nonSpam.forEach { sample ->
            val normalCues = sample.cues.filter {
                it.text.isNotBlank() && (it.endMs - it.startMs) in 1L..45_000L
            }
            val usableCues = if (normalCues.size > 4) normalCues.drop(1) else normalCues
            if (usableCues.isNotEmpty()) {
                val sampleBudget = 12
                val step = (usableCues.size / sampleBudget).coerceAtLeast(1)
                var idx = 0
                while (idx < usableCues.size) {
                    val cue = usableCues[idx]
                    rawCandidateTimes += (cue.startMs + cue.endMs) / 2L
                    idx += step
                }
            }
        }
        if (rawCandidateTimes.isEmpty()) {
            return nonSpam.map { it.normalizedUrl }.toSet()
        }

        // Deduplicate candidate timestamps that are closer than 8 seconds
        rawCandidateTimes.sort()
        val dedupedTimes = ArrayList<Long>()
        for (t in rawCandidateTimes) {
            if (dedupedTimes.isEmpty() || abs(t - dedupedTimes.last()) >= 8_000L) {
                dedupedTimes += t
            }
        }

        data class ScoredAnchor(val timeMs: Long, val supportCount: Int, val eligibleCount: Int)

        val consensusAnchors = dedupedTimes.mapNotNull { t ->
            val eligible = nonSpam.filter { s ->
                !s.isPartialPreview || s.coveredEndMs + TOLERANCE_MS >= t
            }
            if (eligible.size < 3) return@mapNotNull null
            val supportCount = eligible.count { s -> s.hasCueNear(t, TOLERANCE_MS) }
            if (supportCount * 2 > eligible.size) {
                ScoredAnchor(t, supportCount, eligible.size)
            } else {
                null
            }
        }
            .sortedWith(compareByDescending<ScoredAnchor> { it.supportCount }.thenBy { it.timeMs })

        // Pick up to 10 spaced consensus anchors across the episode
        val chosenAnchors = ArrayList<Long>()
        for (anchor in consensusAnchors) {
            if (chosenAnchors.none { abs(it - anchor.timeMs) < 10_000L }) {
                chosenAnchors += anchor.timeMs
                if (chosenAnchors.size >= 10) break
            }
        }

        if (chosenAnchors.size < 2) {
            return nonSpam.map { it.normalizedUrl }.toSet()
        }

        val trackHitScores = nonSpam.associateWith { sample ->
            val relevantAnchors = chosenAnchors.filter { t ->
                !sample.isPartialPreview || t <= sample.coveredEndMs + TOLERANCE_MS
            }
            if (relevantAnchors.size < 2) {
                1.0
            } else {
                val hits = relevantAnchors.count { t -> sample.hasCueNear(t, TOLERANCE_MS) }
                hits.toDouble() / relevantAnchors.size.toDouble()
            }
        }

        val surviving = trackHitScores
            .filterValues { ratio -> ratio >= 0.40 }
            .keys
            .map { it.normalizedUrl }
            .toSet()

        if (surviving.isEmpty()) {
            val bestRatio = trackHitScores.values.maxOrNull() ?: return nonSpam.map { it.normalizedUrl }.toSet()
            return trackHitScores
                .filterValues { it >= bestRatio - 0.05 }
                .keys
                .map { it.normalizedUrl }
                .toSet()
        }
        return surviving
    }
}
