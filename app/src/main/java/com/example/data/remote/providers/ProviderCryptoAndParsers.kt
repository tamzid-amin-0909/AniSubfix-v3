package com.example.data.remote.providers

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

data class ExtractedStreamCandidate(
    val url: String,
    val kind: String = "hls",
    val quality: String = "Auto",
    val audioType: String = "Sub",
    val referer: String = "",
    val extraHeaders: Map<String, String> = emptyMap(),
    val providerId: String = "",
    val isEmbed: Boolean = false
)

data class ExtractedSubtitleCandidate(
    val label: String,
    val code: String,
    val url: String
)

data class ProviderSkipCandidate(
    val introStart: Int? = null,
    val introEnd: Int? = null,
    val outroStart: Int? = null,
    val outroEnd: Int? = null,
    val recapStart: Int? = null,
    val recapEnd: Int? = null
) {
    val intro: Pair<Int, Int>?
        get() = if (introStart != null && introEnd != null) introStart to introEnd else null
    val outro: Pair<Int, Int>?
        get() = if (outroStart != null && outroEnd != null) outroStart to outroEnd else null
    val recap: Pair<Int, Int>?
        get() = if (recapStart != null && recapEnd != null) recapStart to recapEnd else null
}

data class MiruroEmbedSubtitle(
    val label: String,
    val language: String,
    val url: String
)

data class MiruroEmbedStream(
    val streamUrl: String,
    val kind: String = "hls",
    val subtitles: List<MiruroEmbedSubtitle> = emptyList(),
    val referer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val playlistKey: String = ""
)

data class ProviderSourcesResult(
    val streams: List<ExtractedStreamCandidate>,
    val subtitles: List<ExtractedSubtitleCandidate> = emptyList(),
    val skip: ProviderSkipCandidate? = null
)

/**
 * Pure-Kotlin standard + URL-safe Base64 codec safe across Android API 24 and JVM unit tests
 * (without relying on `java.util.Base64` API 26+ or stubbed `android.util.Base64`).
 */
object Base64Compat {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(256) { -1 }.apply {
        ALPHABET.forEachIndexed { idx, ch -> this[ch.code] = idx }
        this['-'.code] = 62
        this['_'.code] = 63
    }

    fun encode(data: ByteArray, urlSafe: Boolean = false, padding: Boolean = true): String {
        if (data.isEmpty()) return ""
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val has1 = i + 1 < data.size
            val has2 = i + 2 < data.size
            val b1 = if (has1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) data[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            out.append(ALPHABET[(n ushr 18) and 0x3F])
            out.append(ALPHABET[(n ushr 12) and 0x3F])
            out.append(if (has1) ALPHABET[(n ushr 6) and 0x3F] else if (padding) '=' else "")
            out.append(if (has2) ALPHABET[n and 0x3F] else if (padding) '=' else "")
            i += 3
        }
        val raw = out.toString()
        return if (urlSafe) raw.replace('+', '-').replace('/', '_') else raw
    }

    fun decode(input: String): ByteArray {
        val clean = input.trim()
            .replace('-', '+')
            .replace('_', '/')
            .replace("\n", "")
            .replace("\r", "")
            .replace(" ", "")
        if (clean.isEmpty()) return ByteArray(0)
        val out = ArrayList<Byte>((clean.length * 3) / 4)
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            val code = ch.code
            val value = if (code < DECODE_TABLE.size) DECODE_TABLE[code] else -1
            if (value < 0) continue
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer ushr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}

/**
 * Cap proof-of-work solver (ported from anilifecommunity/android-and-tv CapProofOfWork.kt).
 * Uses UTF-16 char iteration for FNV-1a + xorshift32 and byte-prefix comparison on SHA-256.
 */
object CapProofOfWork {
    data class CapProof(val index: Int, val salt: String, val target: String)

    fun expectedDigests(count: Int, difficulty: Int): Long =
        count.toLong() * 16.0.pow(difficulty.toDouble()).toLong()

    fun capSeededHex(value: String, length: Int): String {
        var state = 2166136261u
        for (char in value) {
            state = state xor char.code.toUInt()
            state += (state shl 1) + (state shl 4) + (state shl 7) + (state shl 8) + (state shl 24)
        }
        val out = StringBuilder(length + 8)
        while (out.length < length) {
            state = state xor (state shl 13)
            state = state xor (state shr 17)
            state = state xor (state shl 5)
            out.append(state.toString(16).padStart(8, '0'))
        }
        return out.substring(0, length)
    }

    fun capProofs(token: String, count: Int, saltLength: Int, difficulty: Int): List<CapProof> =
        (1..count).map { counter ->
            CapProof(
                index = counter - 1,
                salt = capSeededHex("$token$counter", saltLength),
                target = capSeededHex("${token}${counter}d", difficulty)
            )
        }

    fun solveCapProof(
        proof: CapProof,
        digest: MessageDigest = MessageDigest.getInstance("SHA-256")
    ): Long {
        val wholeBytes = proof.target.length / 2
        val expected = ByteArray(wholeBytes) {
            proof.target.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }
        val hasHalfByte = proof.target.length % 2 == 1
        val halfByte = if (hasHalfByte) proof.target.last().digitToInt(16) else 0
        var counter = 0L
        while (true) {
            digest.reset()
            val hash = digest.digest("${proof.salt}$counter".toByteArray(Charsets.UTF_8))
            var matches = true
            for (index in 0 until wholeBytes) {
                if (hash[index] != expected[index]) {
                    matches = false
                    break
                }
            }
            if (matches && hasHalfByte) {
                matches = (hash[wholeBytes].toInt() ushr 4 and 0xF) == halfByte
            }
            if (matches) return counter
            counter++
        }
    }
}

/**
 * Bracket-safe ReAnime/Flixcloud JS parser (ported from anilifecommunity/android-and-tv
 * ReanimeFlixcloudParser.kt). Handles nested brackets in labels like
 * `English (Signs & Songs [ParanDark modified])`.
 */
object ReanimeFlixcloudParser {
    private val CHAPTER_RE = Regex(
        """\{\s*start\s*:\s*(\d+(?:\.\d+)?)\s*,\s*end\s*:\s*(\d+(?:\.\d+)?)\s*,\s*title\s*:\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val UNICODE_ESCAPE_RE = Regex("""\\u([0-9a-fA-F]{4})""")
    private val SUBTITLE_EXT_LANG_RE = Regex("""_([a-z]{3})_\d+\.(?:ass|vtt|srt)""", RegexOption.IGNORE_CASE)

    private val threeLetterLanguage = mapOf(
        "ara" to "ar", "chi" to "zh", "zho" to "zh", "eng" to "en",
        "fre" to "fr", "fra" to "fr", "ger" to "de", "deu" to "de",
        "ind" to "id", "ita" to "it", "may" to "ms", "msa" to "ms",
        "por" to "pt", "rus" to "ru", "spa" to "es", "tha" to "th",
        "vie" to "vi", "jpn" to "ja"
    )

    private val languageNames = mapOf(
        "arabic" to "ar", "chinese" to "zh", "english" to "en", "french" to "fr",
        "german" to "de", "indonesian" to "id", "italian" to "it", "malay" to "ms",
        "portuguese" to "pt", "russian" to "ru", "spanish" to "es", "thai" to "th",
        "vietnamese" to "vi", "japanese" to "ja"
    )

    private data class FlixSub(
        val url: String,
        val label: String,
        val code: String,
        val isDefault: Boolean
    )

    fun subtitles(html: String, audio: String): List<ExtractedSubtitleCandidate> {
        val arrayBody = jsArray(html, "subtitles") ?: return emptyList()
        val parsed = jsObjects(arrayBody).mapNotNull { block ->
            val url = jsField(block, "file").takeIf { it.startsWith("http", ignoreCase = true) }
                ?: return@mapNotNull null
            val label = jsField(block, "label").ifBlank { "Subtitle" }
            val code = language(label, url)
            val isDefault = jsBoolean(block, "default")
            FlixSub(url = url, label = label, code = code, isDefault = isDefault)
        }
        return parsed
            .sortedBy { subtitleRank(it, audio.lowercase(Locale.US)) }
            .distinctBy { it.url }
            .map { ExtractedSubtitleCandidate(label = it.label, code = it.code, url = it.url) }
    }

    fun skip(html: String): ProviderSkipCandidate? {
        val intro = chapter(html, "intro_chapter")
        val outro = chapter(html, "outro_chapter")
        if (intro == null && outro == null) return null
        return ProviderSkipCandidate(
            introStart = intro?.first,
            introEnd = intro?.second,
            outroStart = outro?.first,
            outroEnd = outro?.second
        )
    }

    private fun chapter(html: String, title: String): Pair<Int, Int>? =
        CHAPTER_RE.findAll(html)
            .firstOrNull { it.groupValues[3].equals(title, ignoreCase = true) }
            ?.let { match ->
                val start = match.groupValues[1].toDoubleOrNull()?.toInt() ?: return@let null
                val end = match.groupValues[2].toDoubleOrNull()?.toInt() ?: return@let null
                start to end
            }

    private fun jsArray(source: String, name: String): String? {
        val opening = Regex("""\b${Regex.escape(name)}\s*[:=]\s*\[""", RegexOption.IGNORE_CASE)
            .find(source)?.range?.last ?: return null
        val closing = matchingBracket(source, opening) ?: return null
        return source.substring(opening + 1, closing)
    }

    private fun jsObjects(array: String): List<String> {
        val blocks = mutableListOf<String>()
        var index = 0
        var quote: Char? = null
        while (index < array.length) {
            val ch = array[index]
            when {
                quote != null -> if (ch == '\\') index++ else if (ch == quote) quote = null
                ch == '"' || ch == '\'' || ch == '`' -> quote = ch
                ch == '{' -> {
                    val end = matchingBracket(array, index) ?: return blocks
                    blocks += array.substring(index + 1, end)
                    index = end
                }
            }
            index++
        }
        return blocks
    }

    private fun matchingBracket(source: String, openIndex: Int): Int? {
        val opener = source[openIndex]
        val closer = when (opener) {
            '[' -> ']'
            '{' -> '}'
            else -> return null
        }
        var depth = 0
        var quote: Char? = null
        var index = openIndex
        while (index < source.length) {
            val ch = source[index]
            when {
                quote != null -> if (ch == '\\') index++ else if (ch == quote) quote = null
                ch == '"' || ch == '\'' || ch == '`' -> quote = ch
                ch == opener -> depth++
                ch == closer -> {
                    depth--
                    if (depth == 0) return index
                }
            }
            index++
        }
        return null
    }

    private fun jsField(block: String, name: String): String =
        Regex("""${Regex.escape(name)}\s*:\s*"((?:\\.|[^"\\])*)"""")
            .find(block)?.groupValues?.get(1)?.let(::decodeJsString).orEmpty()

    private fun jsBoolean(block: String, name: String): Boolean =
        Regex("""${Regex.escape(name)}\s*:\s*true\b""", RegexOption.IGNORE_CASE).containsMatchIn(block)

    private fun decodeJsString(value: String): String {
        val unicode = UNICODE_ESCAPE_RE.replace(value) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
        return unicode
            .replace("\\/", "/")
            .replace("\\\"", "\"")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\\\", "\\")
    }

    private fun language(label: String, url: String): String {
        SUBTITLE_EXT_LANG_RE.find(url)?.groupValues?.get(1)?.lowercase(Locale.US)?.let { code ->
            threeLetterLanguage[code]?.let { return it }
        }
        val normalized = label.substringBefore('(').trim().lowercase(Locale.US)
        return languageNames[normalized] ?: "und"
    }

    private fun subtitleRank(sub: FlixSub, audio: String): Int {
        val label = sub.label.lowercase(Locale.US)
        val englishPenalty = if (sub.code == "en" || label.startsWith("english")) 0 else 100
        val defaultBonus = if (sub.isDefault) -5 else 0
        val isForced = label.contains("forced") || label.contains("signs") ||
            label.contains("songs") || label.contains("episode name")
        val isFull = label.contains("full") || label.contains("dialogue") ||
            label.contains("cr") || label.contains("track")
        val kind = if (audio == "dub") {
            when {
                isForced -> -10
                isFull -> 10
                else -> 0
            }
        } else {
            when {
                isFull -> -10
                isForced -> 20
                else -> 0
            }
        }
        return englishPenalty + defaultBonus + kind
    }
}

object ProviderCryptoAndParsers {

    private val MIRURO_CATALOG_KEY = "miruro/catalog".toByteArray(Charsets.US_ASCII)
    private val ZOKO_KEY = "otaku-embed-v1".toByteArray(Charsets.US_ASCII)
    private const val MEGAPLAY_ENC_KEY = "i?LMTAx0Q6,:}50U"
    private const val MEGAPLAY_ENC_IV = "W0;27ToaUpl_P%'c"
    private val MEGAPLAY_POOL_PATH = Regex("""^/anime/[0-9a-f]{32}/[0-9a-f]{32}/""", RegexOption.IGNORE_CASE)
    private val SUBTITLE_FILENAME_LANG_RE = Regex("""_(?:sub|dub)_([a-z]{2,3})(?:[-_.]|$)""", RegexOption.IGNORE_CASE)

    val MIRURO_SUBTITLE_LANGUAGES: Map<String, Pair<String, String>> = mapOf(
        "eng" to ("en" to "English"),
        "en" to ("en" to "English"),
        "spa" to ("es" to "Spanish"),
        "es" to ("es" to "Spanish"),
        "por" to ("pt" to "Portuguese"),
        "pt" to ("pt" to "Portuguese"),
        "fre" to ("fr" to "French"),
        "fra" to ("fr" to "French"),
        "fr" to ("fr" to "French"),
        "ger" to ("de" to "German"),
        "deu" to ("de" to "German"),
        "de" to ("de" to "German"),
        "ara" to ("ar" to "Arabic"),
        "ar" to ("ar" to "Arabic"),
        "rus" to ("ru" to "Russian"),
        "ru" to ("ru" to "Russian"),
        "ita" to ("it" to "Italian"),
        "it" to ("it" to "Italian"),
        "jpn" to ("ja" to "Japanese"),
        "ja" to ("ja" to "Japanese"),
        "kor" to ("ko" to "Korean"),
        "ko" to ("ko" to "Korean"),
        "chi" to ("zh" to "Chinese"),
        "zho" to ("zh" to "Chinese"),
        "zh" to ("zh" to "Chinese"),
        "ind" to ("id" to "Indonesian"),
        "vie" to ("vi" to "Vietnamese"),
        "tha" to ("th" to "Thai"),
        "tur" to ("tr" to "Turkish"),
        "pol" to ("pl" to "Polish")
    )

    fun subtitleLanguageFromFilename(url: String): String? =
        SUBTITLE_FILENAME_LANG_RE
            .find(url.substringBefore('?').substringAfterLast('/'))
            ?.groupValues
            ?.get(1)
            ?.lowercase(Locale.US)

    /** Miruro binary catalog decoder: handles plain JSON, raw GZIP, or XOR "miruro/catalog" + GZIP. */
    fun decodeMiruroCatalogBody(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (isGzip(bytes)) {
            return GZIPInputStream(ByteArrayInputStream(bytes)).use { String(it.readBytes(), Charsets.UTF_8) }
        }
        val rawTrimmed = bytes.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (rawTrimmed.startsWith("{") || rawTrimmed.startsWith("[")) {
            return rawTrimmed
        }
        val unmasked = ByteArray(bytes.size) { i ->
            (bytes[i].toInt() xor MIRURO_CATALOG_KEY[i % MIRURO_CATALOG_KEY.size].toInt()).toByte()
        }
        if (isGzip(unmasked)) {
            return GZIPInputStream(ByteArrayInputStream(unmasked)).use {
                String(it.readBytes(), Charsets.UTF_8)
            }
        }
        val unmaskedText = unmasked.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (unmaskedText.startsWith("{") || unmaskedText.startsWith("[")) {
            return unmaskedText
        }
        return runCatching {
            val decodedB64 = Base64Compat.decode(rawTrimmed)
            if (isGzip(decodedB64)) {
                GZIPInputStream(ByteArrayInputStream(decodedB64)).use { String(it.readBytes(), Charsets.UTF_8) }
            } else {
                String(decodedB64, Charsets.UTF_8)
            }
        }.getOrDefault(rawTrimmed)
    }

    private fun isGzip(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()

    /** MegaPlay `enc` AES-256-CBC decryptor (key zero-padded to 32 bytes). */
    fun decryptMegaPlayEnc(enc: String): String? = runCatching {
        val ciphertext = Base64Compat.decode(enc)
        if (ciphertext.isEmpty()) return null
        val keyBytes = MEGAPLAY_ENC_KEY.toByteArray(Charsets.UTF_8)
        val key = ByteArray(32)
        keyBytes.copyInto(key, endIndex = minOf(key.size, keyBytes.size))
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(MEGAPLAY_ENC_IV.toByteArray(Charsets.UTF_8))
        )
        String(cipher.doFinal(ciphertext), Charsets.UTF_8).takeIf { it.isNotBlank() }
    }.getOrNull()

    fun megaPlaySiblingRenditionUrl(masterUrl: String): String? {
        val queryIdx = masterUrl.indexOfFirst { it == '?' || it == '#' }.takeIf { it >= 0 } ?: masterUrl.length
        val path = masterUrl.substring(0, queryIdx)
        if (!path.endsWith("/master.m3u8")) return null
        return path.removeSuffix("master.m3u8") + "index-f1-v1-a1.m3u8" + masterUrl.substring(queryIdx)
    }

    fun megaPlaySubtitleOnStreamHost(subtitleUrl: String, streamUrl: String?): String {
        val sub = runCatching { URI(subtitleUrl) }.getOrNull() ?: return subtitleUrl
        val str = streamUrl?.let { runCatching { URI(it) }.getOrNull() } ?: return subtitleUrl
        if (sub.scheme != "https" || str.scheme != "https") return subtitleUrl
        if (sub.rawAuthority.isNullOrBlank() || str.rawAuthority.isNullOrBlank()) return subtitleUrl
        if (!MEGAPLAY_POOL_PATH.containsMatchIn(sub.rawPath.orEmpty())) return subtitleUrl
        if (!MEGAPLAY_POOL_PATH.containsMatchIn(str.rawPath.orEmpty())) return subtitleUrl
        if (sub.rawAuthority == str.rawAuthority) return subtitleUrl
        return "https://${str.rawAuthority}" + subtitleUrl.substringAfter(sub.rawAuthority)
    }

    /** Zoko `window.__P` base64 + XOR `"otaku-embed-v1"` decoder. */
    fun decodeZokoPayload(html: String): JSONObject? {
        val blob = Regex("""window\.__P\s*=\s*"([A-Za-z0-9+/=_-]+)"""")
            .find(html)?.groupValues?.get(1) ?: return null
        val bytes = runCatching { Base64Compat.decode(blob) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        for (i in bytes.indices) {
            bytes[i] = (bytes[i].toInt() xor ZOKO_KEY[i % ZOKO_KEY.size].toInt()).toByte()
        }
        return runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
    }

    /** AllAnime legacy `--` hex-XOR source URL decoder. */
    private val ALLANIME_HEX_MAP = mapOf(
        "79" to 'A', "7a" to 'B', "7b" to 'C', "7c" to 'D', "7d" to 'E', "7e" to 'F', "7f" to 'G',
        "70" to 'H', "71" to 'I', "72" to 'J', "73" to 'K', "74" to 'L', "75" to 'M', "76" to 'N',
        "77" to 'O', "68" to 'P', "69" to 'Q', "6a" to 'R', "6b" to 'S', "6c" to 'T', "6d" to 'U',
        "6e" to 'V', "6f" to 'W', "60" to 'X', "61" to 'Y', "62" to 'Z', "59" to 'a', "5a" to 'b',
        "5b" to 'c', "5c" to 'd', "5d" to 'e', "5e" to 'f', "5f" to 'g', "50" to 'h', "51" to 'i',
        "52" to 'j', "53" to 'k', "54" to 'l', "55" to 'm', "56" to 'n', "57" to 'o', "48" to 'p',
        "49" to 'q', "4a" to 'r', "4b" to 's', "4c" to 't', "4d" to 'u', "4e" to 'v', "4f" to 'w',
        "40" to 'x', "41" to 'y', "42" to 'z', "08" to '0', "09" to '1', "0a" to '2', "0b" to '3',
        "0c" to '4', "0d" to '5', "0e" to '6', "0f" to '7', "00" to '8', "01" to '9', "15" to '-',
        "16" to '.', "67" to '_', "46" to '~', "02" to ':', "17" to '/', "07" to '?', "1b" to '#',
        "63" to '[', "65" to ']', "78" to '@', "19" to '!', "1c" to '$', "1e" to '&', "10" to '(',
        "11" to ')', "12" to '*', "13" to '+', "14" to ',', "03" to ';', "05" to '=', "1d" to '%'
    )

    fun decodeAllAnimeSourceUrl(raw: String): String {
        if (!raw.startsWith("--")) return raw
        val hex = raw.removePrefix("--")
        val sb = StringBuilder(hex.length / 2)
        var i = 0
        while (i + 1 < hex.length) {
            val pair = hex.substring(i, i + 2).lowercase(Locale.US)
            sb.append(ALLANIME_HEX_MAP[pair] ?: pair.toIntOrNull(16)?.toChar() ?: '?')
            i += 2
        }
        return sb.toString()
    }

    /** Dean Edwards P.A.C.K.E.R. unpacker (for VidHide / EarnVids / Kwik / FileMoon / MP4Upload embeds). */
    object JsUnpacker {
        private val PACKED_RE = Regex("""eval\(function\(p,a,c,k,e,[rd]?""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        private val EXTRACT_RE = Regex(
            """\}\s*\(\s*(['"])((?:\\.|(?!\1)[^\\])*)\1\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(['"])((?:\\.|(?!\5)[^\\])*)\5\.split\s*\(\s*['"]\|['"]\s*\)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)
        )
        private val WORD_RE = Regex("""\b\w+\b""")
        private const val ALPHABET_52 = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOP"
        private const val ALPHABET_54 = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQR"
        private const val ALPHABET_62 = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        private const val ALPHABET_95 = " !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~"

        fun detect(script: String): Boolean = PACKED_RE.containsMatchIn(script)

        fun unpackAndCombine(script: String): String? {
            val pass1 = unpackOnce(script) ?: return null
            if (!detect(pass1)) return pass1
            val pass2 = unpackOnce(pass1)
            return if (!pass2.isNullOrBlank()) "$pass1\n$pass2" else pass1
        }

        private fun unpackOnce(script: String): String? = EXTRACT_RE.findAll(script).mapNotNull { m ->
            val payload = m.groupValues[2]
            val radix = m.groupValues[3].toIntOrNull()?.coerceIn(2, 95) ?: return@mapNotNull null
            val count = m.groupValues[4].toIntOrNull() ?: return@mapNotNull null
            val symbols = m.groupValues[6].split('|')
            if (symbols.isEmpty() || count <= 0) return@mapNotNull null
            val alphabet = when {
                radix > 62 -> ALPHABET_95
                radix > 54 -> ALPHABET_62
                radix > 52 -> ALPHABET_54
                else -> ALPHABET_52
            }
            val lookup = alphabet.indices.associateBy(alphabet::get)
            fun decodeToken(token: String): Int {
                if (radix in 2..36) return token.toIntOrNull(radix) ?: 0
                return token.reversed().foldIndexed(0) { idx, acc, ch ->
                    acc + (radix.toDouble().pow(idx) * (lookup[ch] ?: 0)).toInt()
                }
            }
            val unpacked = payload.replace(WORD_RE) { tok ->
                symbols.getOrNull(decodeToken(tok.value)).orEmpty().ifEmpty { tok.value }
            }
            unescape(unpacked)
        }.joinToString("\n").takeIf { it.isNotBlank() }

        private fun unescape(value: String): String = buildString(value.length) {
            var i = 0
            while (i < value.length) {
                val ch = value[i]
                if (ch != '\\' || i == value.lastIndex) {
                    append(ch)
                    i++
                    continue
                }
                when (val next = value[i + 1]) {
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    '/', '\\', '\'', '"' -> append(next)
                    else -> append(ch).append(next)
                }
                i += 2
            }
        }
    }

    /** Extracts playable HLS/MP4, VTT/ASS/SRT subtitles & Referer/Origin headers from embed pages. */
    fun extractMiruroEmbedStream(embedUrl: String, html: String): MiruroEmbedStream? {
        if (html.isBlank()) return null
        val unpacked = if (JsUnpacker.detect(html)) JsUnpacker.unpackAndCombine(html).orEmpty() else ""
        val atobDecoded = extractAtobMediaSnippets(if (unpacked.isNotBlank()) "$html\n$unpacked" else html)
        val combined = buildString {
            append(html)
            if (unpacked.isNotBlank()) {
                append('\n').append(unpacked)
            }
            if (atobDecoded.isNotBlank()) {
                append('\n').append(atobDecoded)
            }
        }

        val candidateStream = extractVidHideUrl(combined, embedUrl)
            ?: extractVibePlayerUrl(combined)
            ?: extractSourcesFieldUrl(combined, embedUrl)
            ?: extractJsMediaFieldUrl(combined, embedUrl)
            ?: hlsUrls(combined).firstOrNull()
            ?: extractM3u8ProxyUrl(combined, embedUrl)
            ?: extractVideoSourceTagUrl(combined, embedUrl)
            ?: AnimeAv1SvelteParser.voeSource(combined)
            ?: AnimeAv1SvelteParser.ogVideo(combined)
            ?: mp4Urls(combined).firstOrNull()
            ?: return null

        val resolvedStreamUrl = absoluteUrl(embedUrl, candidateStream)
        if (!resolvedStreamUrl.startsWith("http", ignoreCase = true)) return null

        val subs = extractEmbedSubtitles(embedUrl, html, if (atobDecoded.isNotBlank()) "$unpacked\n$atobDecoded" else unpacked)
        val kind = when {
            resolvedStreamUrl.contains(".mpd", ignoreCase = true) && !resolvedStreamUrl.contains(".m3u8", ignoreCase = true) -> "dash"
            resolvedStreamUrl.contains(".mp4", ignoreCase = true) && !resolvedStreamUrl.contains(".m3u8", ignoreCase = true) -> "mp4"
            else -> "hls"
        }
        val origin = originOf(embedUrl)
        val referer = if (origin.isNotBlank()) "$origin/" else embedUrl
        val headers = if (origin.isNotBlank()) {
            mapOf("Referer" to referer, "Origin" to origin)
        } else if (referer.isNotBlank()) {
            mapOf("Referer" to referer)
        } else {
            emptyMap()
        }
        val playlistKey = Regex("""(?:window\.__pk|playlistKey)\s*=\s*["']([^"']+)["']""")
            .find(combined)?.groupValues?.get(1)?.trim().orEmpty()

        return MiruroEmbedStream(
            streamUrl = resolvedStreamUrl,
            kind = kind,
            subtitles = subs,
            referer = referer,
            headers = headers,
            playlistKey = playlistKey
        )
    }

    fun extractEmbedSubtitles(
        embedUrl: String,
        html: String,
        unpacked: String = if (JsUnpacker.detect(html)) JsUnpacker.unpackAndCombine(html).orEmpty() else ""
    ): List<MiruroEmbedSubtitle> {
        val combined = if (unpacked.isNotBlank()) "$html\n$unpacked" else html
        val subs = mutableListOf<MiruroEmbedSubtitle>()
        extractVibePlayerSubtitleUrl(embedUrl, combined)?.let { subUrl ->
            val abs = absoluteUrl(embedUrl, subUrl).replace(" ", "%20")
            val fileLang = subtitleLanguageFromFilename(abs)
            val mapped = fileLang?.let { MIRURO_SUBTITLE_LANGUAGES[it] }
            subs += MiruroEmbedSubtitle(
                label = mapped?.second ?: fileLang?.uppercase(Locale.US) ?: "Subtitle",
                language = mapped?.first ?: fileLang ?: "und",
                url = abs
            )
        }
        Regex(
            """(?:file|src|url)\s*:\s*["']([^"']+\.(?:vtt|srt|ass)[^"']*)["'](?:[\s\S]{0,160}?(?:label|language|lang|srclang)\s*:\s*["']([^"']*)["'])?""",
            RegexOption.IGNORE_CASE
        )
            .findAll(combined)
            .forEach { m ->
                val url = absoluteUrl(embedUrl, m.groupValues[1]).replace(" ", "%20")
                val fileLang = subtitleLanguageFromFilename(url)
                val mapped = fileLang?.let { MIRURO_SUBTITLE_LANGUAGES[it] }
                val label = m.groupValues[2].ifBlank { mapped?.second ?: "English" }
                val lang = mapped?.first ?: label.take(2).uppercase(Locale.US)
                if (url.startsWith("http", ignoreCase = true) && !url.contains("sprite", true) && !url.contains("thumbnail", true)) {
                    subs += MiruroEmbedSubtitle(label = label, language = lang, url = url)
                }
            }
        Regex("""<track[^>]+src=["']([^"']+\.(?:vtt|srt|ass)[^"']*)["'][^>]*>""", RegexOption.IGNORE_CASE)
            .findAll(combined)
            .forEach { m ->
                val url = absoluteUrl(embedUrl, m.groupValues[1]).replace(" ", "%20")
                val label = attr(m.value, "label").ifBlank { "English" }
                val lang = attr(m.value, "srclang").ifBlank { label.take(2) }.uppercase(Locale.US)
                if (url.startsWith("http", ignoreCase = true)) {
                    subs += MiruroEmbedSubtitle(label = label, language = lang, url = url)
                }
            }
        return subs.distinctBy { it.url }
    }

    private fun extractAtobMediaSnippets(html: String): String =
        Regex("""\batob\s*\(\s*["']([A-Za-z0-9+/=_-]{16,})["']\s*\)""")
            .findAll(html)
            .mapNotNull { m ->
                runCatching {
                    val decoded = String(Base64Compat.decode(m.groupValues[1]), Charsets.UTF_8)
                    decoded.takeIf {
                        it.contains("http", true) || it.contains(".m3u8", true) ||
                            it.contains(".mp4", true) || it.contains(".vtt", true)
                    }
                }.getOrNull()
            }
            .joinToString("\n")

    private fun extractSourcesFieldUrl(html: String, baseUrl: String): String? {
        val m = Regex(
            """\bsources\s*[:=]\s*\[\s*\{[\s\S]{0,240}?(?:["']?(?:file|src|url)["']?\s*[:=]\s*["'])([^"'\s]+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html) ?: return null
        val raw = decodeEntities(m.groupValues[1]).trim()
        if (raw.isBlank() || raw.contains("novideo.mp4", true) || raw.endsWith(".jpg", true) || raw.endsWith(".png", true)) {
            return null
        }
        val resolved = absoluteUrl(baseUrl, raw)
        return resolved.takeIf { it.startsWith("http", ignoreCase = true) }
    }

    private fun extractM3u8ProxyUrl(html: String, baseUrl: String): String? {
        val raw = Regex("""["']((?:https?:)?//[^"'\s]*m3u8-proxy[^"'\s]*|/[^"'\s]*m3u8-proxy[^"'\s]*)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1) ?: return null
        val resolved = absoluteUrl(baseUrl, raw)
        return resolved.takeIf { it.startsWith("http", ignoreCase = true) }
    }

    private fun extractVideoSourceTagUrl(html: String, baseUrl: String): String? {
        val raw = Regex("""<(?:video|source)[^>]+src\s*=\s*["']([^"'\s]+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1) ?: return null
        val cleaned = decodeEntities(raw).trim()
        if (cleaned.isBlank() || cleaned.contains("novideo.mp4", true) || cleaned.startsWith("blob:", true)) return null
        val resolved = absoluteUrl(baseUrl, cleaned)
        return resolved.takeIf { it.startsWith("http", ignoreCase = true) }
    }

    private fun extractJsMediaFieldUrl(html: String, baseUrl: String): String? {
        val m = Regex(
            """(?:["']?(?:file|hls2|hls4|hls3|hls|src|source|video_url|streamUrl)["']?\s*[:=]\s*["'])([^"'\s]+\.(?:m3u8|mpd|mp4)(?:[^"'\s]*)?)["']""",
            RegexOption.IGNORE_CASE
        ).find(html) ?: return null
        val raw = decodeEntities(m.groupValues[1]).trim()
        if (raw.isBlank() || raw.contains("novideo.mp4", ignoreCase = true)) return null
        return absoluteUrl(baseUrl, raw)
    }

    private fun originOf(url: String): String = runCatching {
        val uri = URI(url)
        if (!uri.scheme.isNullOrBlank() && !uri.authority.isNullOrBlank()) {
            "${uri.scheme}://${uri.authority}"
        } else {
            ""
        }
    }.getOrDefault("")

    fun vidHideLinks(html: String, baseUrl: String = ""): Map<String, String> {
        val unpacked = if (JsUnpacker.detect(html)) JsUnpacker.unpackAndCombine(html).orEmpty() else html
        val combined = if (unpacked != html && unpacked.isNotBlank()) "$html\n$unpacked" else html
        val out = LinkedHashMap<String, String>()
        fun normalizeVidHideValue(rawVal: String): String? {
            val cleaned = decodeEntities(rawVal).trim()
            if (cleaned.isBlank() || cleaned.contains("novideo.mp4", ignoreCase = true)) return null
            val resolved = when {
                cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true) -> cleaned
                cleaned.startsWith("//") -> "https:$cleaned"
                cleaned.startsWith("/") && baseUrl.isNotBlank() -> absoluteUrl(baseUrl, cleaned)
                else -> return null
            }
            return resolved.takeIf { it.startsWith("http", ignoreCase = true) }
        }
        val linksLiteral = Regex("""\blinks\s*=\s*(\{[^{}]*\})""").find(unpacked)?.groupValues?.get(1)
            ?: Regex("""\blinks\s*=\s*(\{[^{}]*\})""").find(html)?.groupValues?.get(1)
        if (!linksLiteral.isNullOrBlank()) {
            val obj = runCatching { JSONObject(linksLiteral) }.getOrNull()
            if (obj != null) {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    normalizeVidHideValue(obj.optString(k))?.let { out[k] = it }
                }
            }
        }
        Regex("""["'](hls[234]?)["']\s*:\s*["']((?:https?:)?//[^"'\s]+|/[^"'\s]+)["']""", RegexOption.IGNORE_CASE)
            .findAll(combined)
            .forEach { m ->
                normalizeVidHideValue(m.groupValues[2])?.let { out.putIfAbsent(m.groupValues[1], it) }
            }
        return out
    }

    fun extractVidHideUrl(html: String, baseUrl: String = ""): String? =
        vidHideLinks(html, baseUrl).entries.maxByOrNull { (key, url) ->
            val hls2Bonus = if (key.equals("hls2", ignoreCase = true)) 4 else if (key.equals("hls4", ignoreCase = true)) 3 else 0
            val signed = if (url.substringAfter('?', "").isNotEmpty()) 2 else 0
            val manifest = if (url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) 1 else 0
            hls2Bonus + signed + manifest
        }?.value

    fun extractVibePlayerUrl(html: String): String? =
        Regex("""["'](https?://[^"'\s]+\.m3u8[^"'\s]*)["']""").find(html)?.groupValues?.get(1)?.let(::decodeEntities)

    fun extractVibePlayerSubtitleUrl(embedUrl: String, html: String? = null): String? {
        val raw = Regex("""[?&]sub=([^&]+)""").find(embedUrl)?.groupValues?.get(1)
            ?: html?.let { Regex("""subtitle\s*=\s*["']([^"']+)["']""").find(it)?.groupValues?.get(1) }
        val clean = raw?.takeIf { it.isNotBlank() } ?: return null
        val decoded = if (clean.contains('%')) {
            runCatching { URLDecoder.decode(clean, "UTF-8") }.getOrDefault(clean)
        } else {
            clean
        }
        return decoded.trim().replace(" ", "%20")
    }

    /** Normalized fuzzy title match score between 0.0 and 1.0. */
    fun titleSelectionScore(reference: String, candidate: String): Double {
        val a = normalizeTitle(reference)
        val b = normalizeTitle(candidate)
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        val tokensA = a.split(' ').filter { it.isNotBlank() }.toSet()
        val tokensB = b.split(' ').filter { it.isNotBlank() }.toSet()
        val intersection = tokensA.intersect(tokensB).size.toDouble()
        val union = tokensA.union(tokensB).size.coerceAtLeast(1).toDouble()
        val jaccard = intersection / union
        val containsBoost = if (a.contains(b) || b.contains(a)) 0.15 else 0.0
        return (jaccard + containsBoost).coerceAtMost(0.98)
    }

    fun normalizeTitle(input: String): String =
        input.lowercase(Locale.US)
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    fun baseSeriesTitle(title: String): String =
        title
            .replace(Regex("""\b(?:season|cour|part|series)\s*\d+\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b\d+(?:st|nd|rd|th)\s*season\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    fun seasonHint(titles: List<String>): Int? {
        val seasonRe = Regex("""\b(?:season|s)\s*(\d+)\b|\b(\d+)(?:st|nd|rd|th)\s*season\b""", RegexOption.IGNORE_CASE)
        titles.forEach { t ->
            val m = seasonRe.find(t) ?: return@forEach
            val n = (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull()
            if (n != null && n > 0) return n
        }
        return null
    }

    fun decodeEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&#038;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("\\/", "/")

    fun absoluteUrl(baseUrl: String, relativeOrAbsolute: String): String {
        val clean = decodeEntities(relativeOrAbsolute.trim())
        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            return clean
        }
        val uri = runCatching { URI(baseUrl) }.getOrNull() ?: return clean
        return runCatching { uri.resolve(clean).toString() }.getOrDefault(clean)
    }

    fun extractPackedJs(html: String): String? = JsUnpacker.unpackAndCombine(html)

    fun hlsUrls(html: String): List<String> =
        Regex("""["']((?:https?:|\\?/)[^"'\s]*?\.m3u8[^"'\s]*)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { decodeEntities(it.groupValues[1]) }
            .map { if (it.startsWith("//")) "https:$it" else it }
            .filter { it.startsWith("http", ignoreCase = true) || it.startsWith("/") }
            .distinct()
            .toList()

    fun extractHlsUrls(html: String): List<String> = hlsUrls(html)

    fun mp4Urls(html: String): List<String> =
        Regex("""["']((?:https?:)?//[^"'\s]+\.mp4[^"'\s]*)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { decodeEntities(it.groupValues[1]) }
            .map { if (it.startsWith("//")) "https:$it" else it }
            .filter { !it.contains("novideo.mp4", ignoreCase = true) }
            .distinct()
            .toList()

    fun extractMp4Urls(html: String): List<String> = mp4Urls(html)

    fun extractIframeSrcs(html: String): List<String> =
        Regex("""<iframe[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { decodeEntities(it.groupValues[1].trim()) }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()

    fun attr(tagHtml: String, name: String): String =
        Regex("""\b${Regex.escape(name)}\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
            .find(tagHtml)?.groupValues?.get(1).orEmpty()

    fun stripTags(html: String): String =
        decodeEntities(html.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim())

    fun extractAstroProps(html: String): JSONObject? {
        val raw = Regex("""\bprops\s*=\s*["'](\{[^"']*\})["']""").find(html)?.groupValues?.get(1)
            ?: Regex("""<astro-island[^>]+props=["']([^"']+)["']""").find(html)?.groupValues?.get(1)
            ?: return null
        val decoded = decodeEntities(raw)
        return runCatching { JSONObject(decoded) }.getOrNull()
    }
}
