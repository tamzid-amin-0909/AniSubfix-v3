package com.example.data.remote.providers

import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * MKissa / AllAnime dynamic bundle crypto + external host extractors ported from
 * anilifecommunity/android-and-tv (`AllAnimeMkissaCrypto`, `AllAnimeBundleParser`,
 * `AllAnimeExternalExtractor`, `AllAnimeProvider`).
 */
object AllAnimeMkissaCrypto {
    const val SEED_COUNT = 4
    private const val KEY_SIZE = 32
    private const val SEED_SIZE = KEY_SIZE / SEED_COUNT
    private const val IV_SIZE = 12
    private const val REQUEST_WINDOW_MS = 5L * 60L * 1_000L
    private const val EPOCH_WINDOW_MS = 7L * 24L * 60L * 60L * 1_000L
    private const val EPOCH_GRACE_MS = 24L * 60L * 60L * 1_000L

    data class Scheme(
        val saltMul: Int,
        val saltAdd: Int,
        val fragMul: Int,
        val fragAdd: Int,
        val bootPrefix: String,
        val join: String,
        val parts: List<String>,
        val omitEmptyLane: Boolean
    ) {
        companion object {
            val FIELDS = setOf("buildId", "group", "host", "epoch", "lane")
            val LEGACY = Scheme(
                saltMul = 17,
                saltAdd = 31,
                fragMul = 41,
                fragAdd = 7,
                bootPrefix = "aa-boot:",
                join = ":",
                parts = listOf("buildId", "group", "host", "epoch", "lane"),
                omitEmptyLane = false
            )
        }
    }

    fun deriveMask(buildId: String, seeds: List<String>, scheme: Scheme = Scheme.LEGACY): ByteArray? {
        if (buildId.isEmpty() || seeds.size != SEED_COUNT) return null
        val stream = ByteArray(KEY_SIZE) { index ->
            (buildId[index % buildId.length].code xor ((index * scheme.saltMul + scheme.saltAdd) and 0xff)).toByte()
        }
        val mask = ByteArray(KEY_SIZE)
        seeds.forEachIndexed { seedIndex, seed ->
            val bytes = runCatching { Base64Compat.decode(seed) }.getOrNull() ?: return null
            if (bytes.size < SEED_SIZE) return null
            val base = seedIndex * SEED_SIZE
            repeat(SEED_SIZE) { offset ->
                mask[base + offset] = (
                    (bytes[offset].toInt() and 0xff) xor
                        (stream[base + offset].toInt() and 0xff) xor
                        ((seedIndex * scheme.fragMul + offset * scheme.fragAdd) and 0xff)
                    ).toByte()
            }
        }
        return mask
    }

    fun deriveKey(mask: ByteArray, partB: ByteArray): ByteArray? {
        if (mask.isEmpty() || partB.size < KEY_SIZE) return null
        return ByteArray(KEY_SIZE) { index ->
            ((partB[index].toInt() and 0xff) xor (mask[index % mask.size].toInt() and 0xff)).toByte()
        }
    }

    fun bootToken(
        mask: ByteArray,
        buildId: String,
        epoch: Long,
        keyGroup: String,
        refererHost: String,
        lane: String,
        scheme: Scheme = Scheme.LEGACY
    ): String {
        val inner = hmac(mask, "${scheme.bootPrefix}$buildId")
        val fields = mapOf(
            "buildId" to buildId,
            "group" to keyGroup,
            "host" to refererHost,
            "epoch" to epoch.toString(),
            "lane" to lane
        )
        val parts = if (scheme.omitEmptyLane && lane.isEmpty()) scheme.parts - "lane" else scheme.parts
        val message = parts.joinToString(scheme.join) { fields[it].orEmpty() }
        return hmac(inner, message).joinToString("") { "%02x".format(it) }
    }

    fun epochCandidates(nowMs: Long = System.currentTimeMillis()): List<Long> {
        val current = nowMs / EPOCH_WINDOW_MS
        val inGrace = nowMs - current * EPOCH_WINDOW_MS < EPOCH_GRACE_MS && current > 0L
        return if (inGrace) listOf(current - 1L, current) else listOf(current)
    }

    fun skewedEpochCandidates(nowMs: Long = System.currentTimeMillis()): List<Long> {
        val current = nowMs / EPOCH_WINDOW_MS
        return listOf(current + 1L, current - 1L)
            .filter { it > 0L }
            .filterNot { it in epochCandidates(nowMs) }
    }

    fun signRequest(
        key: ByteArray,
        epoch: Long,
        buildId: String,
        queryHash: String,
        lane: String,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val timestamp = nowMs / REQUEST_WINDOW_MS * REQUEST_WINDOW_MS
        val iv = MessageDigest.getInstance("SHA-256")
            .digest("$epoch:$buildId:$queryHash:$timestamp:$lane".toByteArray(StandardCharsets.UTF_8))
            .copyOfRange(0, IV_SIZE)
        val plaintext =
            """{"v":1,"ts":$timestamp,"epoch":$epoch,"buildId":"$buildId","qh":"$queryHash","k":"$lane"}"""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return Base64Compat.encode(byteArrayOf(1) + iv + cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8)))
    }

    fun decrypt(payload: String, key: ByteArray): String? {
        val envelope = runCatching { Base64Compat.decode(payload) }.getOrNull() ?: return null
        if (envelope.size <= 29 || envelope[0].toInt() != 1) return null
        return runCatching {
            val iv = envelope.copyOfRange(1, 13)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.doFinal(envelope.copyOfRange(13, envelope.size)).toString(StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun hmac(key: ByteArray, message: String): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(message.toByteArray(StandardCharsets.UTF_8))
    }
}

internal object AllAnimeBundleParser {
    data class BuildInfo(
        val buildId: String,
        val seeds: List<String>,
        val scheme: AllAnimeMkissaCrypto.Scheme = AllAnimeMkissaCrypto.Scheme.LEGACY
    )

    private data class Base(val table: String, val offset: Int)
    private data class Alias(val base: String, val argumentIndex: Int, val delta: Int)

    private const val ID = """[A-Za-z0-9_$]+"""
    private val BUILD_ID_REGEX = Regex("""!==\s*["']string["']\s*\?\s*["'](\d+)["']\s*:\s*["']["']""")
    private val BUILD_ID_GETTER_REGEX = Regex("""function $ID\(\)\{return ($ID)\|\|""\}""")
    private val TABLE_HEAD_REGEX = Regex("""function ($ID)\(\)\s*\{\s*(?:const|let|var)\s+$ID\s*=\s*\[""")
    private val BASE_DECODER_REGEX =
        Regex("""function ($ID)\(($ID)(?:,$ID)*\)\{return \2=\2-\(?([-\d+*\s]+?)\)?,($ID)\(\)\[\2\]\}""")
    private val ALIAS_DECODER_REGEX = Regex(
        """function ($ID)\(($ID),($ID)\)\{return ($ID)\(($ID)(?:([-+][\d+*\s-]+)|-\{$ID:\s*(-?\d+)\s*\}\.$ID)?\)\}"""
    )
    private const val CALL_PATTERN = """($ID)\(\s*(-?\d+)\s*(?:,\s*(-?\d+)\s*)?\)"""
    private val CALL_REGEX = Regex(CALL_PATTERN)
    private const val SEED_ELEMENT = """$CALL_PATTERN(?:\+$CALL_PATTERN){0,7}"""
    private val SEED_ARRAY_REGEX = Regex("""=\[((?:$SEED_ELEMENT,){3}$SEED_ELEMENT)]""")
    private val SEED_REGEX = Regex("""[A-Za-z0-9+/]{11}=""")
    private val STATEMENT_HEAD_REGEX = Regex("""const\s+$ID\s*=\s*($CALL_PATTERN)\s*,""")
    private val SCHEME_KEY_REGEX = Regex("""[{,]\s*saltMul\s*:""")
    private val NUMBER_REGEX = Regex("""-?\d+(?:\s*[-+*]\s*-?\d+)*""")
    private val TERM_REGEX = Regex("""[-+]*[^-+]+""")

    fun parse(js: String): BuildInfo? {
        val tables = readTables(js)
        val bases = BASE_DECODER_REGEX.findAll(js).associate { match ->
            match.groupValues[1] to Base(match.groupValues[4], fold(match.groupValues[3]))
        }
        val aliases = buildMap {
            bases.keys.forEach { put(it, Alias(it, 0, 0)) }
            ALIAS_DECODER_REGEX.findAll(js).forEach { match ->
                val callee = match.groupValues[4]
                if (callee !in bases) return@forEach
                val numericDelta = match.groupValues[6]
                val objectDelta = match.groupValues[7]
                put(
                    match.groupValues[1],
                    Alias(
                        base = callee,
                        argumentIndex = if (match.groupValues[5] == match.groupValues[2]) 0 else 1,
                        delta = when {
                            numericDelta.isNotEmpty() -> fold(numericDelta)
                            objectDelta.isNotEmpty() -> -(objectDelta.toIntOrNull() ?: return@forEach)
                            else -> 0
                        }
                    )
                )
            }
        }
        val literalBuildId = BUILD_ID_REGEX.find(js)?.groupValues?.get(1)
        val buildIdCall = buildIdCall(js)
        val schemeSource = schemeSource(js)
        for (match in SEED_ARRAY_REGEX.findAll(js)) {
            val elements = splitTopLevel(match.groupValues[1])
            if (elements.size != AllAnimeMkissaCrypto.SEED_COUNT) continue
            val table = CALL_REGEX.find(elements.first())
                ?.let { aliases[it.groupValues[1]] }
                ?.let { tables[bases[it.base]?.table] }
                ?: continue
            val statementBuildIdCall = statementBuildIdCall(js, match.range.first)
            val candidates = table.indices.mapNotNull { rotation ->
                val seeds = seedsAt(elements, rotation, tables, bases, aliases) ?: return@mapNotNull null
                val buildId = literalBuildId
                    ?: buildIdCall?.let { resolve(it, rotation, tables, bases, aliases) }
                    ?: statementBuildIdCall?.let { resolve(it, rotation, tables, bases, aliases) }
                    ?: return@mapNotNull null
                if (buildId.isBlank() || !buildId.all(Char::isDigit)) return@mapNotNull null
                val scheme = if (schemeSource == null) {
                    AllAnimeMkissaCrypto.Scheme.LEGACY
                } else {
                    schemeAt(schemeSource, rotation, tables, bases, aliases) ?: return@mapNotNull null
                }
                BuildInfo(buildId, seeds, scheme)
            }
            candidates.singleOrNull()?.let { return it }
        }
        return null
    }

    private fun buildIdCall(js: String): String? {
        val variable = BUILD_ID_GETTER_REGEX.find(js)?.groupValues?.get(1) ?: return null
        val declaration = Regex("""(?<![A-Za-z0-9_$])${Regex.escape(variable)}\s*=\s*($CALL_PATTERN)""")
        return declaration.find(js)?.groupValues?.get(1)
    }

    private fun statementBuildIdCall(js: String, arrayAt: Int): String? {
        val statementAt = js.lastIndexOf("const ", arrayAt).takeIf { it >= 0 } ?: return null
        if (js.substring(statementAt, arrayAt).contains(';')) return null
        return STATEMENT_HEAD_REGEX.find(js, statementAt)
            ?.takeIf { it.range.first == statementAt }
            ?.groupValues?.get(1)
    }

    private fun schemeSource(js: String): String? {
        val key = SCHEME_KEY_REGEX.find(js) ?: return null
        val open = js.lastIndexOf('{', key.range.first).takeIf { it >= 0 } ?: return null
        var depth = 0
        var quote: Char? = null
        var index = open
        while (index < js.length) {
            val character = js[index]
            when {
                quote != null -> when (character) {
                    '\\' -> index++
                    quote -> quote = null
                }
                character == '"' || character == '\'' -> quote = character
                character == '{' || character == '[' || character == '(' -> depth++
                character == '}' || character == ']' || character == ')' -> {
                    depth--
                    if (depth == 0) return js.substring(open + 1, index)
                }
            }
            index++
        }
        return null
    }

    private fun schemeAt(
        source: String,
        rotation: Int,
        tables: Map<String, List<String>>,
        bases: Map<String, Base>,
        aliases: Map<String, Alias>
    ): AllAnimeMkissaCrypto.Scheme? {
        val fields = splitTopLevel(source).associate { entry ->
            entry.substringBefore(':').trim() to entry.substringAfter(':', "").trim()
        }
        fun number(name: String): Int? = fields[name]?.takeIf { NUMBER_REGEX.matches(it) }?.let(::fold)
        fun text(name: String): String? = fields[name]?.let { stringValue(it, rotation, tables, bases, aliases) }
        val parts = fields["parts"]
            ?.takeIf { it.startsWith('[') && it.endsWith(']') }
            ?.let { list -> splitTopLevel(list.substring(1, list.length - 1)) }
            ?.map { stringValue(it, rotation, tables, bases, aliases) ?: return null }
            ?.takeIf { it.isNotEmpty() && AllAnimeMkissaCrypto.Scheme.FIELDS.containsAll(it) }
            ?: return null
        val omitEmptyLane = fields["omitEmptyLane"]?.let { v ->
            v == "true" || v == "!0" || v == "1"
        } ?: false
        return AllAnimeMkissaCrypto.Scheme(
            saltMul = number("saltMul") ?: return null,
            saltAdd = number("saltAdd") ?: return null,
            fragMul = number("fragMul") ?: return null,
            fragAdd = number("fragAdd") ?: return null,
            bootPrefix = text("bootPrefix")?.takeIf(String::isNotEmpty) ?: return null,
            join = text("join") ?: return null,
            parts = parts,
            omitEmptyLane = omitEmptyLane
        )
    }

    private fun stringValue(
        expression: String,
        rotation: Int,
        tables: Map<String, List<String>>,
        bases: Map<String, Base>,
        aliases: Map<String, Alias>
    ): String? {
        val value = StringBuilder()
        for (term in splitTopLevel(expression, separator = '+')) {
            value.append(
                when {
                    term.length >= 2 && (term.first() == '"' || term.first() == '\'') && term.last() == term.first() ->
                        term.substring(1, term.length - 1)
                    CALL_REGEX.matches(term) -> resolve(term, rotation, tables, bases, aliases) ?: return null
                    else -> return null
                }
            )
        }
        return value.toString()
    }

    private fun splitTopLevel(body: String, separator: Char = ','): List<String> {
        val pieces = mutableListOf<String>()
        var depth = 0
        var quote: Char? = null
        var start = 0
        var index = 0
        while (index < body.length) {
            val character = body[index]
            when {
                quote != null -> when (character) {
                    '\\' -> index++
                    quote -> quote = null
                }
                character == '"' || character == '\'' -> quote = character
                character == '(' || character == '[' || character == '{' -> depth++
                character == ')' || character == ']' || character == '}' -> depth--
                character == separator && depth == 0 -> {
                    pieces += body.substring(start, index).trim()
                    start = index + 1
                }
            }
            index++
        }
        pieces += body.substring(start).trim()
        return pieces.filter(String::isNotEmpty)
    }

    private fun seedsAt(
        elements: List<String>,
        rotation: Int,
        tables: Map<String, List<String>>,
        bases: Map<String, Base>,
        aliases: Map<String, Alias>
    ): List<String>? {
        val seeds = elements.mapNotNull { element ->
            val parts = CALL_REGEX.findAll(element)
                .map { call -> resolve(call.value, rotation, tables, bases, aliases) }
                .toList()
            if (parts.isEmpty() || parts.any { it == null }) return@mapNotNull null
            parts.joinToString("").takeIf(SEED_REGEX::matches)
        }
        return seeds.takeIf { it.size == AllAnimeMkissaCrypto.SEED_COUNT }
    }

    private fun resolve(
        call: String,
        rotation: Int,
        tables: Map<String, List<String>>,
        bases: Map<String, Base>,
        aliases: Map<String, Alias>
    ): String? {
        val match = CALL_REGEX.matchEntire(call) ?: return null
        val alias = aliases[match.groupValues[1]] ?: return null
        val base = bases[alias.base] ?: return null
        val table = tables[base.table]?.takeIf(List<String>::isNotEmpty) ?: return null
        val arguments = listOfNotNull(
            match.groupValues[2].toIntOrNull(),
            match.groupValues[3].toIntOrNull()
        )
        val argument = arguments.getOrNull(alias.argumentIndex) ?: return null
        val index = argument + alias.delta - base.offset + rotation
        return table[((index % table.size) + table.size) % table.size]
    }

    private fun readTables(js: String): Map<String, List<String>> = buildMap {
        TABLE_HEAD_REGEX.findAll(js).forEach { match ->
            readStringArray(js, match.range.last)?.let { put(match.groupValues[1], it) }
        }
    }

    private fun readStringArray(js: String, open: Int): List<String>? {
        val items = mutableListOf<String>()
        var index = open + 1
        while (index < js.length) {
            when (val ch = js[index]) {
                ']' -> return items
                ',', ' ' -> index++
                '"', '\'' -> {
                    val value = StringBuilder()
                    index++
                    while (index < js.length && js[index] != ch) {
                        if (js[index] == '\\') {
                            if (index + 1 >= js.length) return null
                            value.append(js[index + 1])
                            index += 2
                        } else {
                            value.append(js[index++])
                        }
                    }
                    if (index >= js.length) return null
                    index++
                    items += value.toString()
                }
                else -> return null
            }
        }
        return null
    }

    private fun fold(expression: String): Int {
        var total = 0
        TERM_REGEX.findAll(expression.replace(" ", "")).map(MatchResult::value).forEach { term ->
            var sign = 1
            var body = term
            while (body.startsWith('+') || body.startsWith('-')) {
                if (body.startsWith('-')) sign = -sign
                body = body.substring(1)
            }
            var value = 1
            body.split('*').forEach { factor -> value *= factor.toIntOrNull() ?: return 0 }
            total += sign * value
        }
        return total
    }
}

internal class AllAnimeExternalExtractor(private val client: OkHttpClient) {
    private val GOGO_MARKERS = listOf("vidstreaming", "gogo", "playgo1.cc", "playtaku", "vidcloud")
    private val TOKEN_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Mobile Safari/537.36"

    fun supports(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return GOGO_MARKERS.any(lower::contains) ||
            "dood" in lower ||
            "ok.ru" in lower ||
            "okru" in lower ||
            "mp4upload.com" in lower ||
            "streamlare.com" in lower
    }

    fun resolve(url: String, sourceName: String, channel: String): List<StreamServer> = runCatching {
        val lower = url.lowercase(Locale.US)
        when {
            GOGO_MARKERS.any(lower::contains) -> resolveGogo(url, sourceName, channel)
            "dood" in lower -> listOfNotNull(resolveDood(url, sourceName, channel))
            "ok.ru" in lower || "okru" in lower -> resolveOkru(url, sourceName, channel)
            "mp4upload.com" in lower -> listOfNotNull(resolveMp4Upload(url, sourceName, channel))
            "streamlare.com" in lower -> resolveStreamlare(url, sourceName, channel)
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    private fun resolveGogo(url: String, sourceName: String, channel: String): List<StreamServer> {
        val html = get(url).second
        val iv = html.classValue("wrapper").digitsAfter("container-")
        val secretKey = html.classValue("body").digitsAfter("container-")
        val decryptKey = html.classValue("videocontent").digitsAfter("videocontent-")
        if (iv.isEmpty() || secretKey.isEmpty() || decryptKey.isEmpty()) return emptyList()
        val scriptTag = Regex("""<script\b[^>]*\bdata-value\s*=\s*(["']).*?\1[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.value ?: return emptyList()
        val encParams = ProviderCryptoAndParsers.attr(scriptTag, "data-value")
        val ajaxParams = aesCbc(encParams, iv, secretKey, encrypt = false).substringAfter('&')
        val parsed = url.toHttpUrl()
        val id = parsed.queryParameter("id") ?: return emptyList()
        val encId = aesCbc(id, iv, secretKey, encrypt = true)
        val host = "${parsed.scheme}://${parsed.host}"
        val respText = get("$host/encrypt-ajax.php?id=$encId&$ajaxParams&alias=$id", mapOf("X-Requested-With" to "XMLHttpRequest")).second
        val encData = runCatching { JSONObject(respText).optString("data") }.getOrNull().orEmpty()
        if (encData.isBlank()) return emptyList()
        val decrypted = JSONObject(aesCbc(encData, iv, decryptKey, encrypt = false))
        val sources = decrypted.optJSONArray("source") ?: return emptyList()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        return buildList {
            for (i in 0 until sources.length()) {
                val item = sources.optJSONObject(i) ?: continue
                val streamUrl = item.optString("file").trim()
                if (!streamUrl.startsWith("http", ignoreCase = true)) continue
                val kind = when {
                    item.optString("type").equals("hls", true) || streamUrl.contains(".m3u8", true) -> "hls"
                    streamUrl.contains(".mpd", true) -> "dash"
                    else -> "mp4"
                }
                add(
                    StreamServer(
                        id = "allanime_ext_${channel}_$i",
                        name = "MKissa ($sourceName)",
                        quality = item.optString("label").ifBlank { "1080p" },
                        audioType = audioLabel,
                        latencyMs = 85 + i * 5,
                        kind = kind,
                        url = streamUrl,
                        referer = url,
                        extraHeaders = mapOf("Referer" to url),
                        providerId = "allanime",
                        audioCode = channel
                    )
                )
            }
        }
    }

    private fun resolveDood(url: String, sourceName: String, channel: String): StreamServer? {
        val (finalUrl, body) = get(url)
        val path = Regex("""/pass_md5/[^'"\s<]+""").find(body)?.value ?: return null
        val base = URI(finalUrl).let { "${it.scheme}://${it.rawAuthority}" }
        val passUrl = ProviderCryptoAndParsers.absoluteUrl(base, path)
        val token = passUrl.substringAfterLast('/')
        val prefix = get(passUrl, mapOf("Referer" to finalUrl)).second.trim()
        if (!prefix.startsWith("http://") && !prefix.startsWith("https://")) return null
        val random = SecureRandom()
        val suffix = buildString(10) { repeat(10) { append(TOKEN_ALPHABET[random.nextInt(TOKEN_ALPHABET.length)]) } }
        val videoUrl = "$prefix$suffix?token=$token&expiry=${System.currentTimeMillis()}"
        return StreamServer(
            id = "allanime_dood_$channel",
            name = "MKissa ($sourceName Dood)",
            quality = "720p",
            audioType = if (channel == "dub") "Dub" else "Sub",
            latencyMs = 95,
            kind = "mp4",
            url = videoUrl,
            referer = "$base/",
            extraHeaders = mapOf("Referer" to "$base/"),
            providerId = "allanime",
            audioCode = channel
        )
    }

    private fun resolveOkru(url: String, sourceName: String, channel: String): List<StreamServer> {
        val body = get(url).second
        val tag = Regex("""<div\b[^>]*\bdata-options\s*=\s*(["']).*?\1[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(body)?.value ?: return emptyList()
        val options = ProviderCryptoAndParsers.attr(tag, "data-options")
            .replace("\\u0026", "&")
            .replace("\\/", "/")
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        Regex("""["\\]+ondemandHls["\\]+\s*:\s*["\\]+([^"\\]+)""", RegexOption.IGNORE_CASE).find(options)?.groupValues?.get(1)?.let { hls ->
            val clean = hls.replace("\\u0026", "&").replace("\\/", "/")
            if (clean.startsWith("http")) {
                return listOf(
                    StreamServer(
                        id = "allanime_okru_hls_$channel",
                        name = "MKissa ($sourceName Ok.ru)",
                        quality = "1080p",
                        audioType = audioLabel,
                        latencyMs = 90,
                        kind = "hls",
                        url = clean,
                        referer = url,
                        extraHeaders = mapOf("Referer" to url),
                        providerId = "allanime",
                        audioCode = channel
                    )
                )
            }
        }
        return Regex("""(?:\\?"name\\?"\s*:\s*\\?"([^"]+)\\?")[\s\S]*?(?:\\?"url\\?"\s*:\s*\\?"([^"]+)\\?")""", RegexOption.IGNORE_CASE)
            .findAll(options)
            .mapIndexedNotNull { idx, m ->
                val sUrl = m.groupValues[2].replace("\\u0026", "&").replace("\\/", "/")
                if (!sUrl.startsWith("http")) return@mapIndexedNotNull null
                StreamServer(
                    id = "allanime_okru_${channel}_$idx",
                    name = "MKissa ($sourceName Ok.ru)",
                    quality = m.groupValues[1].ifBlank { "720p" },
                    audioType = audioLabel,
                    latencyMs = 95 + idx * 5,
                    kind = if (sUrl.contains(".m3u8", true)) "hls" else "mp4",
                    url = sUrl,
                    referer = url,
                    extraHeaders = mapOf("Referer" to url),
                    providerId = "allanime",
                    audioCode = channel
                )
            }
            .toList()
    }

    private fun resolveMp4Upload(url: String, sourceName: String, channel: String): StreamServer? {
        val referer = "https://mp4upload.com/"
        val html = get(url, mapOf("Referer" to referer)).second
        val scripts = Regex("""<script\b[^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
            .findAll(html).map { it.groupValues[1] }.toList()
        val script = scripts.firstNotNullOfOrNull { cand ->
            when {
                ProviderCryptoAndParsers.JsUnpacker.detect(cand) -> ProviderCryptoAndParsers.extractPackedJs(cand)
                "player.src" in cand || ".src(" in cand -> cand
                else -> null
            }
        } ?: return null
        val videoUrl = listOf(
            Regex("""\.src\(\s*\{?[\s\S]*?src\s*:\s*["']([^"']+)"""),
            Regex("""\.src\(\s*["']([^"']+)"""),
            Regex("""\bfile\s*:\s*["']([^"']+)""")
        ).firstNotNullOfOrNull { it.find(script)?.groupValues?.get(1) }?.replace("\\/", "/") ?: return null
        return StreamServer(
            id = "allanime_mp4upload_$channel",
            name = "MKissa (${sourceName.ifBlank { "MP4Upload" }})",
            quality = "MP4Upload",
            audioType = if (channel == "dub") "Dub" else "Sub",
            latencyMs = 110,
            kind = if (videoUrl.contains(".m3u8", true)) "hls" else "mp4",
            url = videoUrl,
            referer = referer,
            extraHeaders = mapOf("Referer" to referer),
            providerId = "allanime",
            audioCode = channel
        )
    }

    private fun resolveStreamlare(url: String, sourceName: String, channel: String): List<StreamServer> {
        val id = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        if (id.isBlank()) return emptyList()
        val req = Request.Builder()
            .url("https://slwatch.co/api/video/stream/get")
            .post("""{"id":"$id"}""".toRequestBody("application/json".toMediaType()))
            .header("Content-Type", "application/json")
            .header("User-Agent", UA)
            .build()
        val respText = client.newCall(req).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
        val file = runCatching { JSONObject(respText).optString("file").replace("\\/", "/") }.getOrNull().orEmpty()
        if (!file.startsWith("http")) return emptyList()
        return listOf(
            StreamServer(
                id = "allanime_streamlare_$channel",
                name = "MKissa ($sourceName Streamlare)",
                quality = "1080p",
                audioType = if (channel == "dub") "Dub" else "Sub",
                latencyMs = 100,
                kind = if (file.contains(".m3u8", true)) "hls" else "mp4",
                url = file,
                referer = url,
                extraHeaders = mapOf("Referer" to url),
                providerId = "allanime",
                audioCode = channel
            )
        )
    }

    private fun get(url: String, headers: Map<String, String> = emptyMap()): Pair<String, String> {
        val req = Request.Builder().url(url).get().header("User-Agent", UA).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.request.url.toString() to resp.body?.string().orEmpty()
        }
    }

    private fun String.classValue(reqClass: String): String =
        Regex("""<(?:body|div)\b[^>]*\bclass\s*=\s*(["'])(.*?)\1[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(this)
            .firstOrNull { m ->
                (reqClass == "body" && m.value.startsWith("<body", true)) ||
                    m.groupValues[2].split(Regex("\\s+")).any { it.equals(reqClass, true) }
            }?.groupValues?.get(2).orEmpty()

    private fun String.digitsAfter(marker: String): ByteArray =
        substringAfter(marker, "").takeWhile(Char::isDigit).toByteArray()

    private fun aesCbc(value: String, iv: ByteArray, key: ByteArray, encrypt: Boolean): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(iv)
        )
        return if (encrypt) {
            Base64Compat.encode(cipher.doFinal(value.toByteArray()))
        } else {
            String(cipher.doFinal(Base64Compat.decode(value)))
        }
    }
}

/**
 * MKissa / AllAnime dynamic protocol + session resolver ported from anilifecommunity/android-and-tv
 * (`AllAnimeProtocolConfig`, `AllAnimeKeyManager`, `AllAnimeCurrentRouteGuard`, `AllAnimeProvider`).
 */
internal class AllAnimeSessionClient(private val http: ProviderHttpHelper) {
    private val externalExtractor by lazy { AllAnimeExternalExtractor(http.client) }
    private val showCache = java.util.concurrent.ConcurrentHashMap<Int, String>()

    @Volatile
    private var cachedBuild: AllAnimeBundleParser.BuildInfo? = null

    @Volatile
    private var cachedMaterial: CachedMaterial? = null

    @Volatile
    private var currentRouteBlockedUntilMs: Long = 0L

    private data class CachedMaterial(
        val epoch: Long,
        val buildId: String,
        val key: ByteArray,
        val expiresAtMs: Long
    )

    private data class ShowCandidate(
        val id: String,
        val title: String,
        val englishTitle: String?,
        val malId: Int?
    )

    suspend fun extractEpisode(
        media: ProviderResolveMedia,
        ep: Int,
        channel: String
    ): NativeProviderResult? {
        val showId = showCache[media.anilistId] ?: resolveShow(media, channel)?.also {
            showCache[media.anilistId] = it
        } ?: return null

        val payload = fetchSourcePayload(showId, channel, ep) ?: return null
        val sourceUrls = payload.sources
        val native = mutableListOf<StreamServer>()
        val embeds = mutableListOf<StreamServer>()
        val subs = payload.subtitles.toMutableList()
        val audioLabel = if (channel == "dub") "Dub" else "Sub"

        val ordered = buildList<JSONObject> {
            for (i in 0 until sourceUrls.length()) {
                sourceUrls.optJSONObject(i)?.let { add(it) }
            }
        }.sortedByDescending { it.optDouble("priority", 0.0) }

        for ((idx, sObj) in ordered.withIndex()) {
            val srcName = sObj.optString("sourceName").ifBlank { "MKissa" }
            if (srcName.equals("Ss-Hls", ignoreCase = true)) continue
            val rawUrl = sObj.optString("sourceUrl")
            val decoded = decodeSourceUrl(rawUrl)
            if (isEncodedSource(rawUrl)) {
                if (decoded.contains("/clock") || decoded.startsWith("/apivtwo/")) {
                    resolveClock(decoded, channel, srcName, native, subs)
                }
                continue
            }
            if (!decoded.startsWith("http://", ignoreCase = true) &&
                !decoded.startsWith("https://", ignoreCase = true)
            ) {
                continue
            }
            if (externalExtractor.supports(decoded)) {
                val extracted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    externalExtractor.resolve(decoded, srcName, channel)
                }
                if (extracted.isNotEmpty()) {
                    native += extracted
                } else {
                    embeds += StreamServer(
                        id = "allanime_${channel}_embed_$idx",
                        name = "MKissa ($srcName)",
                        quality = "Auto",
                        audioType = audioLabel,
                        latencyMs = 120 + idx * 5,
                        kind = "embed",
                        url = decoded,
                        referer = PLAYER_REFERER,
                        providerId = "allanime",
                        audioCode = channel
                    )
                }
                continue
            }
            val fileExt = sObj.optString("fileExtenstion").ifBlank { sObj.optString("fallBack") }
            val type = sObj.optString("type")
            val isDirect = MEDIA_URL_REGEX.containsMatchIn(decoded) ||
                (type.equals("player", true) && !HTML_PLAYER_URL_REGEX.containsMatchIn(decoded)) ||
                fileExt.equals("mp4", true) || fileExt.equals("m3u8", true)
            if (isDirect) {
                val isHls = decoded.contains(".m3u8", true) || fileExt.equals("m3u8", true)
                native += StreamServer(
                    id = "allanime_${channel}_$idx",
                    name = "MKissa ($srcName)",
                    quality = sObj.optString("resolutionStr").ifBlank { "1080p" },
                    audioType = audioLabel,
                    latencyMs = 80 + idx * 5,
                    kind = if (isHls) "hls" else "mp4",
                    url = decoded,
                    referer = PLAYER_REFERER,
                    extraHeaders = mapOf("Referer" to PLAYER_REFERER),
                    providerId = "allanime",
                    audioCode = channel
                )
            } else {
                embeds += StreamServer(
                    id = "allanime_${channel}_embed_$idx",
                    name = "MKissa ($srcName)",
                    quality = "Auto",
                    audioType = audioLabel,
                    latencyMs = 120 + idx * 5,
                    kind = "embed",
                    url = decoded,
                    referer = PLAYER_REFERER,
                    providerId = "allanime",
                    audioCode = channel
                )
            }
            if (native.size >= 6) break
        }

        val combined = (native.distinctBy { it.url } + embeds.distinctBy { it.url }).take(6)
        return if (combined.isNotEmpty()) {
            NativeProviderResult(combined, subs.distinctBy { it.url })
        } else {
            null
        }
    }

    private suspend fun resolveShow(media: ProviderResolveMedia, channel: String): String? {
        val candidates = media.titles.filter { it.isNotBlank() }.distinct().flatMap { q ->
            runCatching { searchShows(q, channel) }.getOrDefault(emptyList())
        }.distinctBy { it.id }
        if (candidates.isEmpty()) return null

        media.malId?.let { mal ->
            candidates.firstOrNull { it.malId == mal }?.let { return it.id }
        }
        val matchable = candidates.filter { cand ->
            media.malId == null || cand.malId == null || cand.malId == media.malId
        }
        val chosen = matchable.maxByOrNull { cand ->
            media.titles.maxOfOrNull { t ->
                maxOf(
                    ProviderCryptoAndParsers.titleSelectionScore(t, cand.title),
                    ProviderCryptoAndParsers.titleSelectionScore(t, cand.englishTitle.orEmpty())
                )
            } ?: 0.0
        } ?: return null
        val score = media.titles.maxOfOrNull { t ->
            maxOf(
                ProviderCryptoAndParsers.titleSelectionScore(t, chosen.title),
                ProviderCryptoAndParsers.titleSelectionScore(t, chosen.englishTitle.orEmpty())
            )
        } ?: 0.0
        return if (score >= 0.35) chosen.id else null
    }

    private suspend fun searchShows(query: String, channel: String): List<ShowCandidate> {
        val searchQuery = """
            query(${'$'}search: SearchInput, ${'$'}limit: Int, ${'$'}page: Int, ${'$'}translationType: VaildTranslationTypeEnumType, ${'$'}countryOrigin: VaildCountryOriginEnumType) {
              shows(search: ${'$'}search, limit: ${'$'}limit, page: ${'$'}page, translationType: ${'$'}translationType, countryOrigin: ${'$'}countryOrigin) {
                edges { _id name englishName malId }
              }
            }
        """.trimIndent()
        val body = JSONObject().apply {
            put("variables", JSONObject().apply {
                put("search", JSONObject().apply {
                    put("allowAdult", false)
                    put("allowUnknown", false)
                    put("query", query)
                })
                put("limit", 20)
                put("page", 1)
                put("translationType", channel)
                put("countryOrigin", "ALL")
            })
            put("query", searchQuery)
        }.toString()
        val resp = runCatching {
            http.postJson(LEGACY_API, body, referer = API_REFERER, headers = mapOf("Origin" to API_ORIGIN))
        }.getOrNull() ?: return emptyList()
        if (!resp.isSuccessful) return emptyList()
        val edges = runCatching {
            JSONObject(resp.text()).optJSONObject("data")?.optJSONObject("shows")?.optJSONArray("edges")
        }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until edges.length()) {
                val e = edges.optJSONObject(i) ?: continue
                val id = e.optString("_id").ifBlank { continue }
                val mal = e.optInt("malId", -1).takeIf { it > 0 }
                add(
                    ShowCandidate(
                        id = id,
                        title = e.optString("name"),
                        englishTitle = e.optString("englishName").takeIf { it.isNotBlank() },
                        malId = mal
                    )
                )
            }
        }
    }

    private data class EpisodeSourcePayload(
        val sources: JSONArray,
        val subtitles: List<SubtitleTrack>
    )

    private suspend fun fetchSourcePayload(
        showId: String,
        channel: String,
        ep: Int
    ): EpisodeSourcePayload? {
        if (System.currentTimeMillis() >= currentRouteBlockedUntilMs) {
            val currentResult = runCatching { fetchCurrentRoute(showId, channel, ep) }.getOrNull()
            if (currentResult != null && currentResult.sources.length() > 0) {
                currentRouteBlockedUntilMs = 0L
                return currentResult
            }
        }
        return fetchLegacyRoute(showId, channel, ep)
    }

    private suspend fun fetchCurrentRoute(
        showId: String,
        channel: String,
        ep: Int
    ): EpisodeSourcePayload? {
        val mat = getCurrentMaterial(forceRefresh = false)
            ?: getCurrentMaterial(forceRefresh = true)
            ?: return null
        val aaReq = AllAnimeMkissaCrypto.signRequest(
            key = mat.key,
            epoch = mat.epoch,
            buildId = mat.buildId,
            queryHash = CURRENT_SOURCES_HASH,
            lane = CONTENT_LANE
        )
        val variables = JSONObject().apply {
            put("showId", showId)
            put("translationType", channel)
            put("episodeString", ep.toString())
        }.toString()
        val extensions = JSONObject().apply {
            put("persistedQuery", JSONObject().apply {
                put("version", 1)
                put("sha256Hash", CURRENT_SOURCES_HASH)
            })
            put("k", CONTENT_LANE)
            put("aaReq", aaReq)
        }.toString()
        val url = "$CURRENT_API_ORIGIN/api".toHttpUrl().newBuilder()
            .addQueryParameter("variables", variables)
            .addQueryParameter("extensions", extensions)
            .build()
            .toString()
        val resp = runCatching {
            http.getBytes(
                url = url,
                referer = "$SITE_URL/anime/",
                headers = mapOf(
                    "Origin" to SITE_URL,
                    "X-Build-Id" to mat.buildId,
                    "Accept" to "application/json,*/*"
                )
            )
        }.getOrNull() ?: return null
        val bodyText = resp.text()
        if (!resp.isSuccessful) {
            if (resp.code in setOf(400, 401, 403, 404, 422) &&
                PROTOCOL_MARKERS.any { bodyText.contains(it, ignoreCase = true) }
            ) {
                cachedMaterial = null
                cachedBuild = null
                currentRouteBlockedUntilMs = System.currentTimeMillis() + 30L * 60L * 1_000L
            }
            return null
        }
        val root = runCatching { JSONObject(bodyText) }.getOrNull() ?: return null
        val data = root.optJSONObject("data") ?: return null
        val encrypted = data.optString("tobeparsed").trim()
        val decodedObj = if (encrypted.isNotBlank()) {
            val plain = AllAnimeMkissaCrypto.decrypt(encrypted, mat.key) ?: return null
            runCatching { JSONObject(plain) }.getOrNull()
        } else {
            data.optJSONObject("episode")
        } ?: return null
        val epObj = decodedObj.optJSONObject("episode") ?: decodedObj
        val sourceUrls = epObj.optJSONArray("sourceUrls") ?: return null
        val subs = mutableListOf<SubtitleTrack>()
        collectSubtitles(decodedObj, PLAYER_REFERER.trimEnd('/'), subs)
        return EpisodeSourcePayload(sourceUrls, subs)
    }

    private suspend fun getCurrentMaterial(forceRefresh: Boolean): CachedMaterial? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedMaterial?.takeIf { it.expiresAtMs > now }?.let { return it }
        }
        val build = (if (!forceRefresh) cachedBuild else null) ?: discoverBuildInfo()?.also {
            cachedBuild = it
        } ?: return null
        val mask = AllAnimeMkissaCrypto.deriveMask(build.buildId, build.seeds, build.scheme) ?: return null
        val bootUrl = "$CURRENT_API_ORIGIN/client-crypto/v1/bootstrap?buildId=${build.buildId}&k=$CONTENT_LANE"
        val host = URI(SITE_URL).host.orEmpty()
        for (epoch in (AllAnimeMkissaCrypto.epochCandidates(now) + AllAnimeMkissaCrypto.skewedEpochCandidates(now)).distinct()) {
            val bootToken = AllAnimeMkissaCrypto.bootToken(
                mask = mask,
                buildId = build.buildId,
                epoch = epoch,
                keyGroup = KEY_GROUP,
                refererHost = host,
                lane = CONTENT_LANE,
                scheme = build.scheme
            )
            val resp = runCatching {
                http.getBytes(
                    url = bootUrl,
                    referer = "$SITE_URL/",
                    headers = mapOf(
                        "Origin" to SITE_URL,
                        "X-Build-Id" to build.buildId,
                        "X-Boot-Token" to bootToken,
                        "Accept" to "application/json,*/*"
                    )
                )
            }.getOrNull() ?: continue
            if (!resp.isSuccessful) continue
            val root = runCatching { JSONObject(resp.text()) }.getOrNull() ?: continue
            val partBStr = root.optString("partB").trim().ifBlank { continue }
            val respEpoch = root.optLong("epoch", epoch)
            val partB = Base64Compat.decode(partBStr)
            val key = AllAnimeMkissaCrypto.deriveKey(mask, partB) ?: continue
            return CachedMaterial(
                epoch = respEpoch,
                buildId = build.buildId,
                key = key,
                expiresAtMs = now + 6L * 60L * 60L * 1_000L
            ).also { cachedMaterial = it }
        }
        return null
    }

    private suspend fun discoverBuildInfo(): AllAnimeBundleParser.BuildInfo? = runCatching {
        val html = http.getText("$SITE_URL/", referer = "$SITE_URL/")
        val entryPath = APP_ENTRY_REGEX.find(html)?.groupValues?.get(1) ?: return null
        val entryUrl = ProviderCryptoAndParsers.absoluteUrl("$SITE_URL/", entryPath)
        val appJs = http.getText(entryUrl, referer = "$SITE_URL/")
        val refs = CHUNK_REF_REGEX.findAll(appJs)
            .map { it.groupValues[1] }
            .distinct()
            .sortedByDescending { it.contains("/chunks/") }
            .take(36)
        for (ref in refs) {
            val chunkUrl = runCatching { entryUrl.toHttpUrl().resolve(ref)?.toString() }.getOrNull() ?: continue
            val body = runCatching { http.getText(chunkUrl, referer = "$SITE_URL/") }.getOrNull() ?: continue
            if (!body.contains("aaReq")) continue
            AllAnimeBundleParser.parse(body)?.let { return it }
        }
        null
    }.getOrNull()

    private suspend fun fetchLegacyRoute(
        showId: String,
        channel: String,
        ep: Int
    ): EpisodeSourcePayload? {
        val epQuery = """
            query(${'$'}showId: String!, ${'$'}translationType: VaildTranslationTypeEnumType!, ${'$'}episodeString: String!) {
              episode(showId: ${'$'}showId, translationType: ${'$'}translationType, episodeString: ${'$'}episodeString) {
                sourceUrls
              }
            }
        """.trimIndent()
        val body = JSONObject().apply {
            put("variables", JSONObject().apply {
                put("showId", showId)
                put("translationType", channel)
                put("episodeString", ep.toString())
            })
            put("query", epQuery)
        }.toString()
        val resp = runCatching {
            http.postJson(LEGACY_API, body, referer = API_REFERER, headers = mapOf("Origin" to API_ORIGIN))
        }.getOrNull() ?: return null
        if (!resp.isSuccessful) return null
        val data = runCatching { JSONObject(resp.text()).optJSONObject("data") }.getOrNull() ?: return null
        val encrypted = data.optString("tobeparsed").trim()
        val decodedNode: JSONObject? = if (encrypted.isNotBlank()) {
            decryptLegacyCtr(encrypted)
        } else {
            data.optJSONObject("episode")
        }
        val epObj = decodedNode?.optJSONObject("episode") ?: decodedNode ?: return null
        val sourceUrls = epObj.optJSONArray("sourceUrls") ?: return null
        val subs = mutableListOf<SubtitleTrack>()
        collectSubtitles(epObj, PLAYER_REFERER.trimEnd('/'), subs)
        return EpisodeSourcePayload(sourceUrls, subs)
    }

    private suspend fun resolveClock(
        path: String,
        channel: String,
        srcName: String,
        outServers: MutableList<StreamServer>,
        outSubs: MutableList<SubtitleTrack>
    ) {
        val playerOrigin = PLAYER_REFERER.trimEnd('/')
        val clockUrl = ProviderCryptoAndParsers.absoluteUrl(playerOrigin, path)
        val clockJson = runCatching {
            JSONObject(http.getText(clockUrl, referer = PLAYER_REFERER))
        }.getOrNull() ?: return
        collectSubtitles(clockJson, playerOrigin, outSubs)
        val links = clockJson.optJSONArray("links")
        val audioLabel = if (channel == "dub") "Dub" else "Sub"
        if (links != null) {
            for (j in 0 until links.length()) {
                val lObj = links.optJSONObject(j) ?: continue
                val link = lObj.optString("link").ifBlank { lObj.optString("src") }.trim()
                if (!link.startsWith("http", ignoreCase = true)) continue
                val portStreams = lObj.optJSONObject("portData")?.optJSONArray("streams")
                if (portStreams != null && portStreams.length() > 0) {
                    for (p in 0 until portStreams.length()) {
                        val pObj = portStreams.optJSONObject(p) ?: continue
                        val pUrl = pObj.optString("url").trim()
                        if (!pUrl.startsWith("http", ignoreCase = true)) continue
                        val isHls = pObj.optString("format").equals("hls", true) || pUrl.contains(".m3u8", true)
                        outServers += StreamServer(
                            id = "allanime_${channel}_${outServers.size}",
                            name = "MKissa ($srcName)",
                            quality = pObj.optString("resolutions").ifBlank { "1080p" },
                            audioType = audioLabel,
                            latencyMs = 80 + outServers.size * 6,
                            kind = if (isHls) "hls" else "mp4",
                            url = pUrl,
                            referer = PLAYER_REFERER,
                            extraHeaders = mapOf("Referer" to PLAYER_REFERER),
                            providerId = "allanime",
                            audioCode = channel
                        )
                    }
                } else {
                    val isHls = lObj.optBoolean("hls", false) || link.contains(".m3u8", true)
                    outServers += StreamServer(
                        id = "allanime_${channel}_${outServers.size}",
                        name = "MKissa ($srcName)",
                        quality = lObj.optString("resolutionStr").ifBlank { "1080p" },
                        audioType = audioLabel,
                        latencyMs = 85 + outServers.size * 6,
                        kind = if (isHls) "hls" else "mp4",
                        url = link,
                        referer = PLAYER_REFERER,
                        extraHeaders = mapOf("Referer" to PLAYER_REFERER),
                        providerId = "allanime",
                        audioCode = channel
                    )
                }
            }
        }
    }

    private fun decryptLegacyCtr(encoded: String): JSONObject? = runCatching {
        val bytes = Base64Compat.decode(encoded)
        if (bytes.size <= 29) return null
        val iv = bytes.copyOfRange(1, 13)
        val counter = iv + byteArrayOf(0, 0, 0, 2)
        val ciphertext = bytes.copyOfRange(13, bytes.size - 16)
        val key = MessageDigest.getInstance("SHA-256").digest("Xot36i3lK3:v1".toByteArray(StandardCharsets.UTF_8))
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(counter))
        val plaintext = cipher.doFinal(ciphertext).toString(StandardCharsets.UTF_8)
        JSONObject(plaintext)
    }.getOrNull()

    private fun collectSubtitles(
        node: Any?,
        baseUrl: String,
        out: MutableList<SubtitleTrack>,
        inSubCollection: Boolean = false
    ) {
        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectSubtitles(node.opt(i), baseUrl, out, inSubCollection)
                }
            }
            is JSONObject -> {
                val rawUrl = node.optString("url")
                    .ifBlank { node.optString("src") }
                    .ifBlank { node.optString("file") }
                    .ifBlank { node.optString("link") }
                    .trim()
                val kind = node.optString("kind")
                    .ifBlank { node.optString("type") }
                    .ifBlank { node.optString("trackType") }
                val isSub = rawUrl.isNotBlank() && (
                    inSubCollection ||
                        SUBTITLE_URL_REGEX.containsMatchIn(rawUrl) ||
                        kind.contains("sub", true) ||
                        kind.contains("caption", true)
                    )
                if (isSub && !kind.equals("thumbnails", true)) {
                    val clean = ProviderCryptoAndParsers.absoluteUrl(baseUrl, rawUrl).replace(" ", "%20")
                    if (clean.startsWith("http", ignoreCase = true)) {
                        val rawCode = node.optString("language")
                            .ifBlank { node.optString("lang") }
                            .ifBlank { node.optString("srclang") }
                            .ifBlank { node.optString("languageCode") }
                        val label = node.optString("label")
                            .ifBlank { node.optString("name") }
                            .ifBlank { node.optString("title") }
                            .ifBlank { rawCode }
                            .ifBlank { "English" }
                        out += SubtitleTrack(
                            language = label,
                            code = com.example.data.player.VttSubtitleParser.inferSubtitleCode(label, rawCode),
                            sampleCue = "",
                            url = clean,
                            providerId = "allanime",
                            referer = "$baseUrl/",
                            headers = mapOf("Referer" to "$baseUrl/")
                        )
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val norm = k.lowercase(Locale.US).replace(Regex("[^a-z]"), "")
                    val nextSub = inSubCollection || norm in SUBTITLE_KEYS
                    collectSubtitles(node.opt(k), baseUrl, out, nextSub)
                }
            }
        }
    }

    companion object {
        private const val SITE_URL = "https://mkissa.to"
        private const val CURRENT_API_ORIGIN = "https://api.mkissa.net"
        private const val LEGACY_API = "https://api.allanime.day/api"
        private const val API_REFERER = "https://youtu-chan.com/"
        private const val API_ORIGIN = "https://youtu-chan.com"
        private const val PLAYER_REFERER = "https://allanime.day/"
        private const val CONTENT_LANE = "k7"
        private const val KEY_GROUP = "mkissa"
        private const val CURRENT_SOURCES_HASH = "f4662f4b7510b26795dd53ef824a0bf1740fbbc5d1273fab18222ac831bca8d0"

        private val XOR_MASKS = arrayOf(
            "allanimenews",
            "1234567890123456789",
            "1234567890123456789012345",
            "s5feqxw21",
            "feqx1"
        ).map { key -> key.fold(0) { mask, ch -> mask xor ch.code } }.toIntArray()

        fun isEncodedSource(value: String): Boolean =
            value.startsWith("--") || value.startsWith("#-") || value.startsWith("##") ||
                value.startsWith("-#") || value.startsWith("#")

        fun decodeSourceUrl(value: String): String {
            val (payload, keyIndex) = when {
                value.startsWith("--") -> value.drop(2) to 3
                value.startsWith("#-") -> value.drop(2) to 2
                value.startsWith("##") -> value.drop(2) to 1
                value.startsWith("-#") -> value.drop(2) to 4
                value.startsWith('#') -> value.drop(1) to 0
                else -> return value
            }
            if (payload.isEmpty() || payload.length % 2 != 0) return value
            val bytes = runCatching { payload.chunked(2).map { it.toInt(16) } }.getOrNull() ?: return value
            val mask = XOR_MASKS[keyIndex]
            return String(CharArray(bytes.size) { index -> ((bytes[index] xor mask) and 0xff).toChar() })
                .replace("/clock?", "/clock.json?")
                .let { if (it.endsWith("/clock")) "$it.json" else it }
        }

        private val PROTOCOL_MARKERS = listOf(
            "missing_or_invalid_lane", "invalid lane", "boot token",
            "build id", "build-id", "persistedquery", "persisted query", "aa_req", "aareq"
        )
        private val SUBTITLE_KEYS = setOf("subtitles", "subtitle", "captions", "caption")
        private val SUBTITLE_URL_REGEX = Regex("""\.(?:vtt|srt|ass|ssa)(?:[?#]|$)""", RegexOption.IGNORE_CASE)
        private val MEDIA_URL_REGEX = Regex("""\.(?:m3u8|mp4|webm|mkv)(?:[?#]|$)""", RegexOption.IGNORE_CASE)
        private val HTML_PLAYER_URL_REGEX = Regex("""(?:embed|/e/|player)""", RegexOption.IGNORE_CASE)
        private val APP_ENTRY_REGEX = Regex("""import\("([^"]*/entry/app\.[^"]*\.js)"\)""")
        private val CHUNK_REF_REGEX = Regex("""["'](\.\.?/[\w./-]+\.js)["']""")
    }
}

