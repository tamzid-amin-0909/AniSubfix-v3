package com.example.data.remote.providers

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * Pure parsers ported from anilifecommunity/android-and-tv:
 * - UniqueStreamParser (multi-saga season selection + hard_subs burnt-in fallback)
 * - KartoonsParser (NFD searchable, channel cleanup, Part-safe season hints)
 * - AnimeAv1SvelteParser (__data.json devalue hydration + VOE ROT13/shift-3/Base64 + YourUpload)
 * - PaheParser (ANILIST/MAL meta, episodeOffset, #resolutionMenu variants)
 */
object UniqueStreamParser {
    data class SearchCandidate(
        val contentId: String,
        val title: String,
        val subbed: Boolean,
        val dubbed: Boolean
    )

    data class Season(
        val contentId: String,
        val title: String,
        val seasonNumber: Int?,
        val episodeCount: Int?,
        val malId: String?
    )

    data class Episode(
        val number: Int,
        val contentId: String,
        val audioLocales: Set<String>
    )

    data class MediaResult(
        val mediaId: String?,
        val playlist: String?,
        val hardSubEn: String?,
        val subtitles: List<ExtractedSubtitleCandidate>
    )

    data class Playback(
        val url: String,
        val subtitles: List<ExtractedSubtitleCandidate>,
        val burntIn: Boolean
    )

    private const val MIN_SEASON_TITLE_SCORE = 0.50

    fun parseSearch(text: String): List<SearchCandidate> {
        val trimmed = text.trimStart()
        val arr = when {
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
            trimmed.startsWith("{") -> runCatching { JSONObject(trimmed).optJSONArray("series") }.getOrNull()
            else -> null
        } ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val cid = obj.optString("content_id").trim()
                if (cid.isBlank()) continue
                add(
                    SearchCandidate(
                        contentId = cid,
                        title = obj.optString("title").trim(),
                        subbed = obj.optBoolean("subbed", true),
                        dubbed = obj.optBoolean("dubbed", false)
                    )
                )
            }
        }
    }

    fun parseSeasons(root: JSONObject?): List<Season> {
        val arr = root?.optJSONArray("seasons") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val cid = obj.optString("content_id").trim()
                if (cid.isBlank()) continue
                val malRaw = obj.optString("mal_id").trim().ifBlank { null }
                val sNum = if (obj.has("season_number") && !obj.isNull("season_number")) obj.optInt("season_number") else null
                val epCnt = if (obj.has("episode_count") && !obj.isNull("episode_count")) obj.optInt("episode_count") else null
                add(
                    Season(
                        contentId = cid,
                        title = obj.optString("title").trim(),
                        seasonNumber = sNum,
                        episodeCount = epCnt,
                        malId = malRaw
                    )
                )
            }
        }
    }

    fun selectSeasons(seasons: List<Season>, malId: String?, titles: List<String>): List<Season> {
        if (seasons.isEmpty()) return emptyList()
        if (!malId.isNullOrBlank()) {
            seasons.firstOrNull { it.malId == malId }?.let { return listOf(it) }
        }
        val best = seasons.maxByOrNull { s ->
            titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, s.title) } ?: 0.0
        } ?: return emptyList()
        val bestScore = titles.maxOfOrNull { ProviderCryptoAndParsers.titleSelectionScore(it, best.title) } ?: 0.0
        return if (bestScore >= MIN_SEASON_TITLE_SCORE) listOf(best) else seasons
    }

    fun seasonForEpisode(seasons: List<Season>, number: Int): Season? {
        if (seasons.size < 2 || seasons.any { (it.episodeCount ?: 0) <= 0 }) return null
        var start = 1
        for (season in seasons) {
            val end = start + (season.episodeCount ?: 0) - 1
            if (number in start..end) return season
            start = end + 1
        }
        return null
    }

    fun parseEpisodes(arr: JSONArray?): List<Episode> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("is_clip", false)) continue
                val rawNum = obj.optDouble("episode_number", -1.0)
                if (rawNum < 1.0 || rawNum % 1.0 != 0.0) continue
                val cid = obj.optString("content_id").trim()
                if (cid.isBlank()) continue
                val locales = buildSet {
                    val la = obj.optJSONArray("audio_locales")
                    if (la != null) {
                        for (j in 0 until la.length()) {
                            la.optString(j).trim().takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                }
                add(Episode(number = rawNum.toInt(), contentId = cid, audioLocales = locales))
            }
        }
    }

    fun parseMedia(root: JSONObject?): MediaResult? {
        if (root == null) return null
        val mediaId = root.optString("media_id").trim().ifBlank { null }
        val hls = root.optJSONObject("hls")
        if (hls != null) {
            val playlist = hls.optString("playlist").trim().ifBlank { null }
            val hardSubs = hls.optJSONArray("hard_subs")
            var hardSubEn: String? = null
            if (hardSubs != null) {
                for (i in 0 until hardSubs.length()) {
                    val hs = hardSubs.optJSONObject(i) ?: continue
                    if (hs.optString("locale").equals("en-US", ignoreCase = true)) {
                        hardSubEn = hs.optString("playlist").trim().ifBlank { null }
                        if (hardSubEn != null) break
                    }
                }
            }
            val subs = parseSubtitlesArray(hls.optJSONArray("subtitles"))
            return MediaResult(mediaId = mediaId, playlist = playlist, hardSubEn = hardSubEn, subtitles = subs)
        }
        val versions = root.optJSONArray("versions") ?: return null
        val firstUrl = (0 until versions.length()).firstNotNullOfOrNull { idx ->
            versions.optJSONObject(idx)?.optString("url")?.trim()?.takeIf { it.startsWith("http") }
        }
        val subs = parseSubtitlesArray(versions.optJSONObject(0)?.optJSONArray("subtitles"))
        return MediaResult(mediaId = mediaId, playlist = firstUrl, hardSubEn = null, subtitles = subs)
    }

    private fun parseSubtitlesArray(arr: JSONArray?): List<ExtractedSubtitleCandidate> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").ifBlank { obj.optString("file") }.trim()
                if (!url.startsWith("http", ignoreCase = true)) continue
                val label = obj.optString("language").ifBlank { obj.optString("label") }.ifBlank { "Subtitle" }
                add(
                    ExtractedSubtitleCandidate(
                        label = label,
                        code = label.substringBefore('-').lowercase(Locale.US),
                        url = url
                    )
                )
            }
        }
    }

    fun choosePlayback(media: MediaResult, audio: String): Playback? {
        val clean = media.playlist
        if (audio.equals("dub", ignoreCase = true)) {
            val url = clean ?: media.hardSubEn ?: return null
            return Playback(url = url, subtitles = media.subtitles, burntIn = clean == null)
        }
        if (clean != null && media.subtitles.isNotEmpty()) {
            return Playback(url = clean, subtitles = media.subtitles, burntIn = false)
        }
        media.hardSubEn?.let { return Playback(url = it, subtitles = emptyList(), burntIn = true) }
        return clean?.let { Playback(url = it, subtitles = media.subtitles, burntIn = false) }
    }
}

object KartoonsParser {
    private val CHANNEL_TAG = Regex("""\s*[(\[][^()\[\]]{1,24}[)\]]\s*""")
    private val DUB_SUFFIX = Regex("""\s+[-–—|]\s+.*\b(?:hindi|dub|fan\s*edit)\b.*$""", RegexOption.IGNORE_CASE)
    private val PART_SUFFIX = Regex("""[\s:-]*\b(?:part|cour)\s*\d+\s*$""", RegexOption.IGNORE_CASE)
    private val WHITESPACE = Regex("""\s+""")

    fun isAnimeCategory(category: String?): Boolean =
        category.isNullOrBlank() || category.equals("Anime", ignoreCase = true)

    fun cleanTitle(title: String): String = title
        .replace(DUB_SUFFIX, "")
        .replace(CHANNEL_TAG, " ")
        .replace(WHITESPACE, " ")
        .trim()

    fun searchable(query: String): String =
        Normalizer.normalize(query, Normalizer.Form.NFD)
            .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

    fun isChannelVariant(title: String): Boolean =
        cleanTitle(title) != title.replace(WHITESPACE, " ").trim()

    fun seasonHint(titles: List<String>): Int? =
        ProviderCryptoAndParsers.seasonHint(titles.map { it.replace(PART_SUFFIX, "").trim() })

    fun parseLinks(body: String): List<Pair<String, String>> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONObject("data")?.optJSONArray("links")
            ?: root.optJSONArray("links")
            ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").trim()
                if (url.startsWith("http", ignoreCase = true)) {
                    val label = obj.optString("name").ifBlank { obj.optString("quality") }.ifBlank { "1080p" }
                    add(url to label)
                }
            }
        }
    }
}

object AnimeAv1SvelteParser {
    private const val LOCATION_HREF = "window.location.href"
    private const val VOE_CONFIG_TAG = "<script type=\"application/json\">"
    private val VOE_JUNK = listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")
    private const val MAX_DEPTH = 64

    data class Hit(val slug: String, val title: String)
    data class Embed(val server: String, val url: String)

    fun pageData(jsonText: String): JSONObject? {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val nodes = root.optJSONArray("nodes") ?: return null
        var flat: JSONArray? = null
        for (i in nodes.length() - 1 downTo 0) {
            val node = nodes.optJSONObject(i) ?: continue
            if (node.optString("type") == "data") {
                flat = node.optJSONArray("data")
                if (flat != null) break
            }
        }
        val array = flat ?: return null
        return hydrate(array, 0, 0) as? JSONObject
    }

    private fun hydrate(flat: JSONArray, index: Int, depth: Int): Any? {
        if (index < 0 || index >= flat.length() || depth > MAX_DEPTH) return null
        val value = flat.opt(index)
        return when (value) {
            is JSONObject -> {
                val out = JSONObject()
                val keys = value.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val ref = value.opt(k)
                    out.put(k, resolveRef(flat, ref, depth) ?: JSONObject.NULL)
                }
                out
            }
            is JSONArray -> {
                if (value.length() > 0 && value.opt(0) is String) {
                    value
                } else {
                    val out = JSONArray()
                    for (i in 0 until value.length()) {
                        out.put(resolveRef(flat, value.opt(i), depth) ?: JSONObject.NULL)
                    }
                    out
                }
            }
            else -> value
        }
    }

    private fun resolveRef(flat: JSONArray, ref: Any?, depth: Int): Any? {
        val index = (ref as? Number)?.toInt() ?: return null
        return hydrate(flat, index, depth + 1)
    }

    fun searchResults(page: JSONObject): List<Hit> {
        val arr = page.optJSONArray("results") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val slug = obj.optString("slug").trim().ifBlank { continue }
                val title = obj.optString("title").trim()
                add(Hit(slug = slug, title = title))
            }
        }
    }

    fun mediaMalId(page: JSONObject): Int? {
        val media = page.optJSONObject("media") ?: return null
        return if (media.has("malId") && !media.isNull("malId")) media.optInt("malId") else null
    }

    fun embeds(page: JSONObject, category: String): List<Embed> {
        val arr = page.optJSONObject("embeds")?.optJSONArray(category) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val server = obj.optString("server").trim().ifBlank { continue }
                val url = obj.optString("url").trim().ifBlank { continue }
                add(Embed(server = server, url = url))
            }
        }
    }

    fun hostRank(server: String): Int = when (server.trim().lowercase(Locale.US)) {
        "voe" -> 0
        "yourupload" -> 1
        "mp4upload" -> 2
        else -> Int.MAX_VALUE
    }

    fun voeSource(html: String): String? = runCatching {
        val open = html.indexOf(VOE_CONFIG_TAG)
        if (open < 0) return null
        val start = open + VOE_CONFIG_TAG.length
        val end = html.indexOf("</script>", start)
        if (end <= start) return null
        val encoded = JSONArray(html.substring(start, end)).optString(0).takeIf { it.isNotBlank() }
            ?: return null
        var text = rot13(encoded)
        VOE_JUNK.forEach { text = text.replace(it, "") }
        val shifted = String(Base64Compat.decode(text), Charsets.ISO_8859_1)
            .map { (it.code - 3).toChar() }
            .joinToString("")
            .reversed()
        val decoded = String(Base64Compat.decode(shifted), Charsets.UTF_8)
        JSONObject(decoded).optString("source").takeIf { it.startsWith("http", ignoreCase = true) }
    }.getOrNull()

    fun voeRedirect(html: String): String? {
        var from = 0
        while (true) {
            val marker = html.indexOf(LOCATION_HREF, from)
            if (marker < 0) return null
            from = marker + LOCATION_HREF.length
            var i = from
            while (i < html.length && html[i].isWhitespace()) i++
            if (i >= html.length || html[i] != '=' || html.getOrNull(i + 1) == '=') continue
            i++
            while (i < html.length && html[i].isWhitespace()) i++
            val quote = html.getOrNull(i)?.takeIf { it == '\'' || it == '"' } ?: continue
            val end = html.indexOf(quote, i + 1)
            if (end < 0) return null
            html.substring(i + 1, end).takeIf { it.startsWith("https://", ignoreCase = true) }?.let { return it }
        }
    }

    fun ogVideo(html: String): String? {
        val marker = html.indexOf("og:video\"")
        if (marker < 0) return null
        val content = html.indexOf("content=\"", marker)
        if (content < 0) return null
        val start = content + "content=\"".length
        val end = html.indexOf('"', start)
        if (end <= start) return null
        return html.substring(start, end).takeIf {
            it.startsWith("http", ignoreCase = true) && !it.endsWith("/novideo.mp4", ignoreCase = true)
        }
    }

    private fun rot13(value: String): String = buildString(value.length) {
        value.forEach { c ->
            append(
                when (c) {
                    in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
                    in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
                    else -> c
                }
            )
        }
    }
}

object PaheParser {
    private val ANILIST_ID = Regex("""anilist\.co/anime/(\d+)""")
    private val MAL_ID = Regex("""myanimelist\.net/anime/(\d+)""")
    private val ANILIST_META = Regex("""<meta\b[^>]*\bname=["']anilist["'][^>]*\bcontent=["'](\d+)["']""", RegexOption.IGNORE_CASE)
    private val MAL_META = Regex("""<meta\b[^>]*\bname=["']mal["'][^>]*\bcontent=["'](\d+)["']""", RegexOption.IGNORE_CASE)
    private val RESOLUTION_BUTTON = Regex("""<button\b([^>]*\bdata-src\s*=[^>]*)>""", RegexOption.IGNORE_CASE)
    private val KWIK_URL = Regex("""let\s+url\s*=\s*["']([^"']+)["']""")

    const val AUDIO_JAPANESE = "jpn"
    const val AUDIO_ENGLISH = "eng"

    data class Variant(
        val kwikUrl: String,
        val fansub: String,
        val resolution: Int?,
        val audio: String,
        val av1: Boolean
    )

    fun parseIds(html: String): Pair<Int?, Int?> {
        fun findId(linkRe: Regex, metaRe: Regex): Int? =
            (linkRe.find(html) ?: metaRe.find(html))?.groupValues?.get(1)?.toIntOrNull()
        return findId(ANILIST_ID, ANILIST_META) to findId(MAL_ID, MAL_META)
    }

    fun resolveEpisodeOffset(epData: JSONArray, requestedOffset: Int? = null): Int {
        if (requestedOffset != null) return requestedOffset
        var minNum: Int? = null
        for (i in 0 until epData.length()) {
            val num = epData.optJSONObject(i)?.optDouble("episode", -1.0)?.toInt() ?: -1
            if (num > 0 && (minNum == null || num < minNum)) {
                minNum = num
            }
        }
        return ((minNum ?: 1) - 1).coerceAtLeast(0)
    }

    fun findEpisodeSession(epData: JSONArray, targetEpisode: Int, episodeOffset: Int = 0): String? {
        for (i in 0 until epData.length()) {
            val obj = epData.optJSONObject(i) ?: continue
            val rawNum = obj.optDouble("episode", -1.0).toInt()
            if (rawNum <= 0) continue
            if (rawNum == targetEpisode || (rawNum - episodeOffset) == targetEpisode) {
                return obj.optString("session").trim().ifBlank { null }
            }
        }
        return null
    }

    fun variants(playHtml: String): List<Variant> =
        RESOLUTION_BUTTON.findAll(playHtml).mapNotNull { match ->
            val attrs = match.groupValues[1]
            val kwik = ProviderCryptoAndParsers.attr(attrs, "data-src")
                .takeIf { it.contains("kwik", ignoreCase = true) }
                ?: return@mapNotNull null
            Variant(
                kwikUrl = kwik,
                fansub = ProviderCryptoAndParsers.attr(attrs, "data-fansub"),
                resolution = ProviderCryptoAndParsers.attr(attrs, "data-resolution").toIntOrNull(),
                audio = ProviderCryptoAndParsers.attr(attrs, "data-audio").lowercase(Locale.US)
                    .ifBlank { AUDIO_JAPANESE },
                av1 = ProviderCryptoAndParsers.attr(attrs, "data-av1") == "1"
            )
        }.toList()

    fun variantFor(variants: List<Variant>, audio: String, avoidAv1: Boolean = true): Variant? {
        val wantsDub = audio.equals("dub", ignoreCase = true)
        return variants
            .filter { (it.audio != AUDIO_JAPANESE) == wantsDub }
            .maxWithOrNull(
                compareBy<Variant> { if (wantsDub && it.audio == AUDIO_ENGLISH) 1 else 0 }
                    .thenBy { if (avoidAv1 && it.av1) 0 else 1 }
                    .thenBy { it.resolution ?: 0 }
            )
    }

    fun kwikUrl(playHtml: String): String? =
        KWIK_URL.find(playHtml)?.groupValues?.get(1)?.takeIf { it.contains("kwik", ignoreCase = true) }
}
