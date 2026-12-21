package com.example.data.player

import com.example.util.AniLabDiagnosticLogger
import com.example.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit

data class VttCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object VttSubtitleParser {

    private val cueTimingRegex = Regex(
        """^((?:\d{1,2}:)?\d{1,2}:\d{2}(?:[.,]\d{1,3})?)\s*-->\s*((?:\d{1,2}:)?\d{1,2}:\d{2}(?:[.,]\d{1,3})?)(.*)$"""
    )
    private val inlineTagRegex = Regex("""<[^>]+>|\{[^}]+\}""")
    private const val MPEGTS_TIMESCALE = 90_000.0
    private const val HEADER_SCAN_LINES = 10

    fun parse(rawContent: String): List<VttCue> = parseWithOffset(rawContent, offsetMs = 0L)

    internal fun parseWithOffset(rawContent: String, offsetMs: Long): List<VttCue> {
        if (rawContent.isBlank()) return emptyList()
        val normalized = rawContent
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        if (normalized.contains("Dialogue:", ignoreCase = true) &&
            (normalized.contains("[Events]", ignoreCase = true) || !normalized.contains("-->"))
        ) {
            return parseAssOrSsa(normalized, offsetMs)
        }
        val lines = normalized.lines()
        val cues = ArrayList<VttCue>(128)

        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val upper = line.uppercase()
            if (upper == "STYLE" || upper.startsWith("STYLE ") ||
                upper == "REGION" || upper.startsWith("REGION ") ||
                upper == "NOTE" || upper.startsWith("NOTE ") || upper.startsWith("NOTE\t")
            ) {
                i++
                while (i < lines.size && lines[i].isNotBlank()) {
                    i++
                }
                continue
            }
            val timingMatch = if (line.contains("-->")) cueTimingRegex.matchEntire(line) else null
            if (timingMatch != null) {
                val rawStart = parseTimestampMs(timingMatch.groupValues[1])
                val rawEnd = parseTimestampMs(timingMatch.groupValues[2])
                val startMs = (rawStart + offsetMs).coerceAtLeast(0L)
                val endMs = (rawEnd + offsetMs).coerceAtLeast(0L)
                i++
                val textBuilder = StringBuilder()
                while (i < lines.size && lines[i].isNotBlank()) {
                    val cleaned = decodeSubtitleText(
                        lines[i].replace(inlineTagRegex, "")
                    ).trim()
                    if (cleaned.isNotEmpty()) {
                        if (textBuilder.isNotEmpty()) textBuilder.append('\n')
                        textBuilder.append(cleaned)
                    }
                    i++
                }
                val cueText = textBuilder.toString().trim()
                if (rawStart >= 0L && rawEnd > rawStart && endMs > startMs && cueText.isNotEmpty()) {
                    cues.add(VttCue(startMs = startMs, endMs = endMs, text = cueText))
                }
            } else {
                i++
            }
        }
        return cues.sortedBy { it.startMs }
    }

    internal fun timestampMapAdjustmentSeconds(segment: String): Double {
        val headerLine = segment.lineSequence()
            .take(HEADER_SCAN_LINES)
            .firstOrNull { it.trimStart('\uFEFF').startsWith("X-TIMESTAMP-MAP", ignoreCase = true) }
            ?: return 0.0
        var mpegts: Double? = null
        var localSec: Double? = null
        headerLine.substringAfter('=').split(',').forEach { part ->
            val entry = part.trim()
            when {
                entry.startsWith("MPEGTS:", ignoreCase = true) ->
                    mpegts = entry.substringAfter(':').trim().toDoubleOrNull()
                entry.startsWith("LOCAL:", ignoreCase = true) -> {
                    val ms = parseTimestampMs(entry.substringAfter(':').trim())
                    if (ms >= 0L) localSec = ms / 1000.0
                }
            }
        }
        val ts = mpegts ?: return 0.0
        return ts / MPEGTS_TIMESCALE - (localSec ?: 0.0)
    }

    private fun decodeSubtitleText(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&#039;", "'")
        .replace("&#x27;", "'")
        .replace("\\N", "\n")
        .replace("\\n", "\n")
        .replace("\\h", " ")

    private fun parseAssOrSsa(normalized: String, offsetMs: Long = 0L): List<VttCue> {
        val cues = ArrayList<VttCue>(128)
        for (rawLine in normalized.lines()) {
            val line = rawLine.trim()
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val payload = line.substringAfter(':', "").trimStart()
            // Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            val parts = payload.split(',', limit = 10)
            if (parts.size < 10) continue
            val rawStart = parseTimestampMs(parts[1].trim())
            val rawEnd = parseTimestampMs(parts[2].trim())
            val cleanText = decodeSubtitleText(
                parts[9].replace(inlineTagRegex, "")
            ).trim()
            if (rawStart >= 0L && rawEnd > rawStart && cleanText.isNotEmpty()) {
                val startMs = (rawStart + offsetMs).coerceAtLeast(0L)
                val endMs = (rawEnd + offsetMs).coerceAtLeast(0L)
                if (endMs > startMs) {
                    cues.add(VttCue(startMs = startMs, endMs = endMs, text = cleanText))
                }
            }
        }
        return cues.sortedBy { it.startMs }
    }

    fun findActiveCueText(
        cues: List<VttCue>,
        positionMs: Long,
        delaySeconds: Float = 0f
    ): String? {
        if (cues.isEmpty()) return null
        val shiftedPosMs = positionMs - (delaySeconds * 1000f).toLong()
        if (shiftedPosMs < 0L) return null

        var low = 0
        var high = cues.lastIndex
        var candidate = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= shiftedPosMs) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (candidate < 0) return null

        val matching = ArrayList<String>(2)
        var idx = candidate
        var scanned = 0
        while (idx >= 0 && scanned < 32) {
            val cue = cues[idx]
            if (shiftedPosMs in cue.startMs..cue.endMs) {
                matching.add(0, cue.text)
            } else if (cue.startMs < shiftedPosMs - 120_000L && cue.endMs < shiftedPosMs) {
                break
            }
            idx--
            scanned++
        }
        return matching.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private val enJaWordRegex = Regex("""(?:^|[\s\-_/(\[])(en|eng|english|ja|jp|jpn|jap|japanese|romaji|nihongo)(?:$|[\s\-_/)\],.])""")
    private val genericSubtitleRegex = Regex("""^(?:default|subtitles?|sub|cc|und|auto|unknown|signs(?:\s*(?:&|and)\s*songs)?|songs|forced|full|track\s*\d*)$""")
    private val nonEnJaLanguageTokens = listOf(
        "spanish", "español", "espanol", "latino", "castellano",
        "portuguese", "português", "portugues", "brazilian", "brasil",
        "french", "français", "francais",
        "german", "deutsch",
        "italian", "italiano",
        "arabic", "العربية",
        "russian", "русский",
        "indonesian", "bahasa", "malay",
        "thai", "ไทย", "vietnamese", "tiếng việt",
        "turkish", "türkçe",
        "polish", "polski",
        "hindi", "korean", "한국어", "chinese", "中文", "mandarin", "cantonese",
        "dutch", "nederlands", "swedish", "norwegian", "danish", "finnish",
        "romanian", "hungarian", "czech", "greek", "hebrew", "ukrainian", "bengali",
        "persian", "farsi", "tagalog", "filipino"
    )
    private val nonEnJaCodes = setOf(
        "es", "spa", "sp", "esp", "la", "lat", "latam",
        "pt", "por", "po", "br", "pob", "ptb",
        "fr", "fre", "fra",
        "de", "ger", "deu",
        "it", "ita",
        "ar", "ara",
        "ru", "rus",
        "id", "ind",
        "ms", "may", "msa",
        "th", "tha",
        "vi", "vie", "vn",
        "tr", "tur",
        "pl", "pol",
        "hi", "hin",
        "ko", "kor", "kr",
        "zh", "chi", "zho", "cn",
        "nl", "dut", "nld",
        "sv", "swe", "se",
        "no", "nor",
        "da", "dan", "dk",
        "fi", "fin",
        "ro", "rum", "ron",
        "hu", "hun",
        "cs", "cze", "ces", "cz",
        "el", "gre", "ell", "gr",
        "he", "heb", "iw",
        "uk", "ukr", "ua",
        "bn", "ben",
        "fa", "per", "fas",
        "tl", "fil"
    )
    private val labelToIsoCode = listOf(
        "english" to "EN",
        "japanese" to "JA",
        "nihongo" to "JA",
        "romaji" to "JA",
        "日本語" to "JA",
        "spanish" to "ES",
        "español" to "ES",
        "espanol" to "ES",
        "latino" to "ES",
        "castellano" to "ES",
        "portuguese" to "PT",
        "português" to "PT",
        "portugues" to "PT",
        "brazilian" to "PT",
        "french" to "FR",
        "français" to "FR",
        "francais" to "FR",
        "german" to "DE",
        "deutsch" to "DE",
        "italian" to "IT",
        "italiano" to "IT",
        "arabic" to "AR",
        "russian" to "RU",
        "indonesian" to "ID",
        "bahasa" to "ID",
        "malay" to "MS",
        "thai" to "TH",
        "vietnamese" to "VI",
        "turkish" to "TR",
        "polish" to "PL",
        "hindi" to "HI",
        "korean" to "KO",
        "chinese" to "ZH",
        "mandarin" to "ZH",
        "cantonese" to "ZH",
        "dutch" to "NL",
        "swedish" to "SV",
        "norwegian" to "NO",
        "danish" to "DA",
        "finnish" to "FI",
        "romanian" to "RO",
        "hungarian" to "HU",
        "czech" to "CS",
        "greek" to "EL",
        "hebrew" to "HE",
        "ukrainian" to "UK",
        "bengali" to "BN",
        "filipino" to "TL",
        "tagalog" to "TL"
    )

    fun inferSubtitleCode(label: String, rawCode: String = ""): String {
        val cleanRaw = rawCode.trim().lowercase()
        if (cleanRaw.isNotBlank()) {
            val baseTag = cleanRaw.substringBefore('-').substringBefore('_')
            return when (baseTag) {
                "en", "eng" -> "EN"
                "ja", "jp", "jpn", "jap" -> "JA"
                "spa" -> "ES"
                "por" -> "PT"
                "fre", "fra" -> "FR"
                "ger", "deu" -> "DE"
                "ita" -> "IT"
                "ara" -> "AR"
                "rus" -> "RU"
                "ind" -> "ID"
                "may", "msa" -> "MS"
                "tha" -> "TH"
                "vie" -> "VI"
                "tur" -> "TR"
                "pol" -> "PL"
                "hin" -> "HI"
                "kor" -> "KO"
                "chi", "zho" -> "ZH"
                else -> cleanRaw.uppercase().take(4)
            }
        }
        val cleanLabel = label.trim().lowercase()
        if (cleanLabel.isBlank() || genericSubtitleRegex.matches(cleanLabel)) {
            return "UND"
        }
        for ((token, code) in labelToIsoCode) {
            if (cleanLabel.contains(token)) return code
        }
        val match = enJaWordRegex.find(cleanLabel)
        if (match != null) {
            return when (match.groupValues[1]) {
                "ja", "jp", "jpn", "jap", "japanese", "romaji", "nihongo" -> "JA"
                else -> "EN"
            }
        }
        return "UND"
    }

    fun isExplicitlyNonEnglishOrJapanese(language: String, code: String): Boolean {
        val rawCode = code.trim().lowercase()
        val rawLang = language.trim().lowercase()
        if (nonEnJaLanguageTokens.any { token -> rawLang.contains(token) }) {
            return true
        }
        if (rawCode.isNotBlank()) {
            val baseCode = rawCode.substringBefore('-').substringBefore('_')
            // Guard against legacy ".take(2)" on "Default" producing "DE" when label is generic
            val isBogusDefaultDe = baseCode == "de" &&
                (rawLang == "default" || rawLang.startsWith("default "))
            if (!isBogusDefaultDe && baseCode in nonEnJaCodes) {
                return true
            }
        }
        return false
    }

    fun isEnglishOrJapaneseSubtitle(language: String, code: String): Boolean {
        val rawCode = code.trim().lowercase()
        val rawLang = language.trim().lowercase()
        if (rawCode == "off") return false
        if (rawLang == "off" && rawCode.isBlank()) return false

        val baseCode = rawCode.substringBefore('-').substringBefore('_')
        if (baseCode in setOf("en", "eng", "ja", "jp", "jpn", "jap", "romaji")) {
            return true
        }
        if (rawLang.contains("日本語") || rawLang.contains("英語") || rawLang.contains("romaji") || rawLang.contains("nihongo")) {
            return true
        }
        if (enJaWordRegex.containsMatchIn(rawLang) || enJaWordRegex.containsMatchIn(rawCode)) {
            return true
        }
        if (isExplicitlyNonEnglishOrJapanese(language, code)) {
            return false
        }
        if (rawLang.isBlank() ||
            genericSubtitleRegex.matches(rawLang) ||
            rawLang.contains("signs") ||
            rawLang.contains("songs") ||
            rawLang.contains("forced") ||
            rawLang.contains("cc") ||
            baseCode in setOf("", "cc", "sub", "und", "auto")
        ) {
            return true
        }
        return false
    }

    fun isOfflineTrack(track: com.example.data.model.SubtitleTrack): Boolean {
        return track.url.startsWith("file://", ignoreCase = true) ||
            track.code.startsWith("OFFLINE", ignoreCase = true)
    }

    fun filterSubtitlesForMenu(
        tracks: List<com.example.data.model.SubtitleTrack>,
        onlyEnJa: Boolean
    ): List<com.example.data.model.SubtitleTrack> {
        val nonOff = tracks.filter { !it.code.equals("OFF", ignoreCase = true) }
        if (!onlyEnJa || nonOff.isEmpty()) return nonOff
        val offlineTracks = nonOff.filter { isOfflineTrack(it) }
        val enJa = nonOff.filter {
            isOfflineTrack(it) || isEnglishOrJapaneseSubtitle(it.language, it.code)
        }
        if (enJa.isNotEmpty()) return enJa
        val nonForeign = nonOff.filterNot { isExplicitlyNonEnglishOrJapanese(it.language, it.code) }
        return if (nonForeign.isNotEmpty()) (offlineTracks + nonForeign).distinct() else nonOff
    }

    fun serializeAsWebVtt(cues: List<VttCue>): String = buildString {
        appendLine("WEBVTT")
        appendLine()
        cues.sortedBy { it.startMs }.forEach { cue ->
            if (cue.text.isNotBlank() && cue.endMs > cue.startMs) {
                append(formatWebVttTimestamp(cue.startMs))
                append(" --> ")
                appendLine(formatWebVttTimestamp(cue.endMs))
                appendLine(cue.text.trim())
                appendLine()
            }
        }
    }

    private fun formatWebVttTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1000L
        val millis = safe % 1000L
        return "%02d:%02d:%02d.%03d".format(java.util.Locale.US, hours, minutes, seconds, millis)
    }

    internal fun looksLikeHtmlOrErrorPage(text: String): Boolean {
        val head = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').take(900).lowercase()
        if (head.isBlank()) return true
        if (head.startsWith("webvtt") || head.startsWith("[script info]") || head.startsWith("[events]")) {
            return false
        }
        if (head.startsWith("<!doctype html") ||
            head.startsWith("<html") ||
            head.startsWith("<head") ||
            head.startsWith("<body") ||
            head.startsWith("<script")
        ) {
            return true
        }
        val hasSubtitleMarkers = head.contains("-->") || head.contains("dialogue:") || head.startsWith("#extm3u")
        if (hasSubtitleMarkers) return false
        return head.contains("<html") ||
            head.contains("<title>") ||
            head.contains("cf-browser-verification") ||
            head.contains("just a moment...") ||
            head.contains("attention required! | cloudflare") ||
            head.contains("403 forbidden") ||
            head.contains("404 not found") ||
            head.contains("access denied")
    }

    internal fun normalizeSubtitleUrl(rawUrl: String): String {
        val clean = rawUrl.trim().replace(" ", "%20")
        return if (clean.startsWith("//")) "https:$clean" else clean
    }

    internal fun decodeSubtitleBytes(bytes: ByteArray, languageHint: String = ""): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 &&
                bytes[0] == 0xFE.toByte() &&
                bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> {
                val strictUtf8 = runCatching {
                    Charsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes))
                        .toString()
                }.getOrNull()
                if (strictUtf8 != null) return strictUtf8

                val hint = languageHint.trim().lowercase()
                val candidates = when {
                    hint.contains("ja") || hint.contains("jp") || hint.contains("jap") ->
                        listOf("Shift_JIS", "EUC-JP", "ISO-2022-JP", "windows-1252")
                    hint.contains("ko") || hint.contains("kor") ->
                        listOf("EUC-KR", "windows-949", "windows-1252")
                    hint.contains("zh") || hint.contains("chi") ->
                        listOf("GBK", "Big5", "windows-1252")
                    hint.contains("ru") || hint.contains("uk") || hint.contains("bg") ->
                        listOf("windows-1251", "KOI8-R", "windows-1252")
                    hint.contains("ar") ->
                        listOf("windows-1256", "windows-1252")
                    hint.contains("he") || hint.contains("iw") ->
                        listOf("ISO-8859-8", "windows-1252")
                    else ->
                        listOf("windows-1252", "ISO-8859-1", "Shift_JIS")
                }
                for (charsetName in candidates) {
                    val decoded = runCatching {
                        val cs = Charset.forName(charsetName)
                        cs.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes))
                            .toString()
                    }.getOrNull()
                    if (decoded != null) return decoded
                }
                val fallbackCharset = runCatching { Charset.forName(candidates.first()) }.getOrElse { Charsets.ISO_8859_1 }
                String(bytes, fallbackCharset)
            }
        }
    }

    internal fun parseHlsSubtitlePlaylistSegmentUrls(playlistUrl: String, m3u8Body: String): List<String> {
        val baseUri = runCatching { URI(normalizeSubtitleUrl(playlistUrl)) }.getOrNull()
        return m3u8Body.lines()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith('#') }
            .map { seg ->
                val cleanSeg = seg.replace(" ", "%20")
                if (cleanSeg.startsWith("http://", true) || cleanSeg.startsWith("https://", true)) {
                    cleanSeg
                } else if (cleanSeg.startsWith("//")) {
                    "https:$cleanSeg"
                } else if (baseUri != null) {
                    runCatching { baseUri.resolve(cleanSeg).toString() }.getOrDefault(cleanSeg)
                } else {
                    cleanSeg
                }
            }
            .distinct()
            .take(2000)
            .toList()
    }

    data class SubtitleValidationPreview(
        val cues: List<VttCue>,
        val isPartialPreview: Boolean,
        val coveredEndMs: Long
    )

    suspend fun fetchPreviewForValidation(
        client: OkHttpClient,
        url: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        languageHint: String = "",
        maxHlsPreviewSegments: Int = 6
    ): SubtitleValidationPreview = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeSubtitleUrl(url)
        if (normalizedUrl.isBlank()) return@withContext SubtitleValidationPreview(emptyList(), false, 0L)
        if (normalizedUrl.startsWith("file://") || normalizedUrl.startsWith("/")) {
            val cues = fetchAndParse(client, normalizedUrl, referer, headers, languageHint)
            return@withContext SubtitleValidationPreview(
                cues = cues,
                isPartialPreview = false,
                coveredEndMs = cues.maxOfOrNull { it.endMs } ?: 0L
            )
        }

        val probeClient = client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        val subOrigin = NetworkUtils.originFromUrl(normalizedUrl)
        val profiles = buildHeaderProfiles(normalizedUrl, referer, headers, subOrigin)

        for (profile in profiles) {
            val body = executeSubtitleGet(probeClient, normalizedUrl, profile, languageHint) ?: continue
            val trimmed = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            if (trimmed.startsWith("#EXTM3U", ignoreCase = true)) {
                val segmentUrls = parseHlsSubtitlePlaylistSegmentUrls(normalizedUrl, body)
                if (segmentUrls.isEmpty()) continue
                val isPartial = segmentUrls.size > maxHlsPreviewSegments
                val toFetch = segmentUrls.take(maxHlsPreviewSegments)
                val firstSegBody = executeSubtitleGet(probeClient, toFetch.first(), profile, languageHint)
                val (resolvedFirst, segHeaders) = if (firstSegBody != null) {
                    firstSegBody to profile
                } else {
                    executeSubtitleGet(probeClient, toFetch.first(), emptyMap(), languageHint) to emptyMap()
                }
                val collectedCues = ArrayList<VttCue>(toFetch.size * 8)
                var baseAdjSec: Double? = null
                if (!resolvedFirst.isNullOrBlank()) {
                    baseAdjSec = timestampMapAdjustmentSeconds(resolvedFirst)
                    collectedCues += parseWithOffset(resolvedFirst, offsetMs = 0L)
                }
                val remaining = toFetch.drop(1)
                if (remaining.isNotEmpty()) {
                    coroutineScope {
                        val bodies = remaining.map { segUrl ->
                            async {
                                executeSubtitleGet(probeClient, segUrl, segHeaders, languageHint)
                                    ?: if (segHeaders.isNotEmpty()) {
                                        executeSubtitleGet(probeClient, segUrl, emptyMap(), languageHint)
                                    } else {
                                        null
                                    }
                            }
                        }.awaitAll()
                        bodies.forEach { segBody ->
                            if (!segBody.isNullOrBlank()) {
                                val segAdj = timestampMapAdjustmentSeconds(segBody)
                                if (baseAdjSec == null) baseAdjSec = segAdj
                                val deltaMs = Math.round((segAdj - (baseAdjSec ?: 0.0)) * 1000.0)
                                collectedCues += parseWithOffset(segBody, offsetMs = deltaMs)
                            }
                        }
                    }
                }
                if (collectedCues.isNotEmpty()) {
                    val deduped = collectedCues
                        .distinctBy { Triple(it.startMs, it.endMs, it.text) }
                        .sortedBy { it.startMs }
                    return@withContext SubtitleValidationPreview(
                        cues = deduped,
                        isPartialPreview = isPartial,
                        coveredEndMs = deduped.maxOfOrNull { it.endMs } ?: 0L
                    )
                }
                continue
            }
            val parsed = parse(body)
            if (parsed.isNotEmpty()) {
                return@withContext SubtitleValidationPreview(
                    cues = parsed,
                    isPartialPreview = false,
                    coveredEndMs = parsed.maxOfOrNull { it.endMs } ?: 0L
                )
            }
        }
        SubtitleValidationPreview(emptyList(), false, 0L)
    }

    suspend fun fetchAndParse(
        client: OkHttpClient,
        url: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
        languageHint: String = ""
    ): List<VttCue> = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeSubtitleUrl(url)
        if (normalizedUrl.isBlank()) return@withContext emptyList()
        SubtitleValidator.getCachedFullCues(normalizedUrl)?.let { cachedCues ->
            AniLabDiagnosticLogger.logSubtitle(
                "SUB_CACHE_HIT",
                "cues=${cachedCues.size} lang='$languageHint' url=${normalizedUrl.take(110)}"
            )
            return@withContext cachedCues
        }
        if (normalizedUrl.startsWith("file://") || normalizedUrl.startsWith("/")) {
            val file = File(normalizedUrl.removePrefix("file://"))
            if (!file.exists()) {
                AniLabDiagnosticLogger.logSubtitle("SUB_LOCAL_MISSING", "url=${normalizedUrl.take(120)}")
                return@withContext emptyList()
            }
            val parsed = runCatching {
                parse(decodeSubtitleBytes(file.readBytes(), languageHint))
            }.getOrDefault(emptyList())
            AniLabDiagnosticLogger.logSubtitle(
                if (parsed.isNotEmpty()) "SUB_LOCAL_OK" else "SUB_LOCAL_EMPTY",
                "cues=${parsed.size} file=${file.name}"
            )
            return@withContext parsed
        }

        val subClient = client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        val subOrigin = NetworkUtils.originFromUrl(normalizedUrl)
        val profiles = buildHeaderProfiles(normalizedUrl, referer, headers, subOrigin)
        AniLabDiagnosticLogger.logSubtitle(
            "SUB_FETCH_START",
            "lang='$languageHint' url=${normalizedUrl.take(140)} ref='${referer.take(80)}' profiles=${profiles.size}"
        )

        for ((idx, profile) in profiles.withIndex()) {
            val body = executeSubtitleGet(subClient, normalizedUrl, profile, languageHint) ?: continue
            val trimmed = body.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            if (trimmed.startsWith("#EXTM3U", ignoreCase = true)) {
                val segmentUrls = parseHlsSubtitlePlaylistSegmentUrls(normalizedUrl, body)
                AniLabDiagnosticLogger.logSubtitle(
                    "SUB_HLS_PLAYLIST",
                    "segments=${segmentUrls.size} profile=$idx url=${normalizedUrl.take(100)}"
                )
                if (segmentUrls.isNotEmpty()) {
                    val allCues = ArrayList<VttCue>(segmentUrls.size * 8)
                    val firstSegBody = executeSubtitleGet(subClient, segmentUrls.first(), profile, languageHint)
                    val (resolvedFirst, segHeaders) = if (firstSegBody != null) {
                        firstSegBody to profile
                    } else {
                        val bareFirst = executeSubtitleGet(subClient, segmentUrls.first(), emptyMap(), languageHint)
                        bareFirst to emptyMap()
                    }
                    var baseAdjustmentSec: Double? = null
                    if (!resolvedFirst.isNullOrBlank()) {
                        baseAdjustmentSec = timestampMapAdjustmentSeconds(resolvedFirst)
                        allCues += parseWithOffset(resolvedFirst, offsetMs = 0L)
                    }
                    val remaining = segmentUrls.drop(1)
                    if (remaining.isNotEmpty()) {
                        coroutineScope {
                            remaining.chunked(12).forEach { chunk ->
                                val bodies = chunk.map { segUrl ->
                                    async {
                                        executeSubtitleGet(subClient, segUrl, segHeaders, languageHint)
                                            ?: if (segHeaders.isNotEmpty()) {
                                                executeSubtitleGet(subClient, segUrl, emptyMap(), languageHint)
                                            } else {
                                                null
                                            }
                                    }
                                }.awaitAll()
                                bodies.forEach { segBody ->
                                    if (!segBody.isNullOrBlank()) {
                                        val segAdj = timestampMapAdjustmentSeconds(segBody)
                                        if (baseAdjustmentSec == null) {
                                            baseAdjustmentSec = segAdj
                                        }
                                        val deltaMs = Math.round((segAdj - (baseAdjustmentSec ?: 0.0)) * 1000.0)
                                        allCues += parseWithOffset(segBody, offsetMs = deltaMs)
                                    }
                                }
                            }
                        }
                    }
                    if (allCues.isNotEmpty()) {
                        val deduped = allCues
                            .distinctBy { Triple(it.startMs, it.endMs, it.text) }
                            .sortedBy { it.startMs }
                        AniLabDiagnosticLogger.logSubtitle(
                            "SUB_PARSED_OK",
                            "kind=hls cues=${deduped.size} lang='$languageHint' url=${normalizedUrl.take(100)}"
                        )
                        return@withContext deduped
                    }
                }
                continue
            }
            val parsed = parse(body)
            if (parsed.isNotEmpty()) {
                AniLabDiagnosticLogger.logSubtitle(
                    "SUB_PARSED_OK",
                    "kind=text cues=${parsed.size} profile=$idx lang='$languageHint' sample='${parsed.first().text.take(45)}' url=${normalizedUrl.take(100)}"
                )
                return@withContext parsed
            } else {
                AniLabDiagnosticLogger.logSubtitle(
                    "SUB_PARSE_EMPTY",
                    "profile=$idx chars=${body.length} head='${trimmed.take(70).replace('\n', ' ')}' url=${normalizedUrl.take(100)}"
                )
            }
        }
        AniLabDiagnosticLogger.logSubtitle(
            "SUB_FETCH_FAILED",
            "lang='$languageHint' url=${normalizedUrl.take(140)}"
        )
        emptyList()
    }

    private fun buildHeaderProfiles(
        url: String,
        referer: String,
        headers: Map<String, String>,
        subOrigin: String
    ): List<Map<String, String>> {
        val firstProfile = linkedMapOf<String, String>()
        headers.forEach { (k, v) ->
            if (k.isBlank() || v.isBlank()) return@forEach
            firstProfile[k] = v
        }
        if (referer.isNotBlank() && firstProfile.keys.none { it.equals("Referer", ignoreCase = true) }) {
            firstProfile["Referer"] = referer
        }

        val secondProfile = if (subOrigin.isNotBlank()) {
            mapOf("Referer" to "$subOrigin/")
        } else {
            emptyMap()
        }

        val thirdProfile = emptyMap<String, String>()
        return listOf(firstProfile, secondProfile, thirdProfile).distinct()
    }

    private fun executeSubtitleGet(
        client: OkHttpClient,
        url: String,
        profileHeaders: Map<String, String>,
        languageHint: String = ""
    ): String? {
        val safeUrl = normalizeSubtitleUrl(url)
        if (safeUrl.isBlank()) return null
        val reqBuilder = Request.Builder()
            .url(safeUrl)
            .header("User-Agent", PlayerMediaCache.STREAM_USER_AGENT)
            .header("Accept", "text/vtt,application/x-subrip,text/plain,*/*")
        profileHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                reqBuilder.header(k, v)
            }
        }
        return runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_HTTP_FAIL",
                        "code=${resp.code} ref=${profileHeaders["Referer"]?.take(50).orEmpty()} url=${safeUrl.take(110)}"
                    )
                    return@use null
                }
                val bytes = resp.body?.bytes()
                if (bytes == null || bytes.isEmpty()) {
                    AniLabDiagnosticLogger.logSubtitle("SUB_EMPTY_BODY", "code=${resp.code} url=${safeUrl.take(110)}")
                    return@use null
                }
                val decoded = decodeSubtitleBytes(bytes, languageHint)
                if (decoded.isBlank() || looksLikeHtmlOrErrorPage(decoded)) {
                    AniLabDiagnosticLogger.logSubtitle(
                        "SUB_HTML_OR_INVALID",
                        "ct=${resp.header("Content-Type").orEmpty()} bytes=${bytes.size} url=${safeUrl.take(110)}"
                    )
                    return@use null
                }
                decoded
            }
        }.onFailure { err ->
            AniLabDiagnosticLogger.logSubtitle(
                "SUB_NET_ERR",
                "err=${err.javaClass.simpleName}:${err.message?.take(60).orEmpty()} url=${safeUrl.take(110)}"
            )
        }.getOrNull()
    }

    private fun parseTimestampMs(raw: String): Long {
        val clean = raw.replace(',', '.').trim()
        val segments = clean.split(':')
        return runCatching {
            when (segments.size) {
                3 -> {
                    val h = segments[0].toLong()
                    val m = segments[1].toLong()
                    val secParts = segments[2].split('.')
                    val s = secParts[0].toLong()
                    val ms = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLong() ?: 0L
                    ((h * 3600L) + (m * 60L) + s) * 1000L + ms
                }
                2 -> {
                    val m = segments[0].toLong()
                    val secParts = segments[1].split('.')
                    val s = secParts[0].toLong()
                    val ms = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLong() ?: 0L
                    ((m * 60L) + s) * 1000L + ms
                }
                else -> -1L
            }
        }.getOrDefault(-1L)
    }
}
