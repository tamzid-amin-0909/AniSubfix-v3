package com.example.data.remote.comments

import com.example.BuildConfig
import com.example.data.model.AnimeComment
import com.example.data.model.CommentReply
import com.example.data.model.CommentsResponse
import com.example.data.model.GifItem
import com.example.data.model.LiveChatMessage
import com.example.data.model.MalCharacterItem
import com.example.data.model.SharedAnimeCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object SafeGifFilter {
    val SAFE_CATEGORIES: List<Pair<String, String>> = listOf(
        "happy" to "Happy",
        "smile" to "Smile",
        "laugh" to "Laugh",
        "cry" to "Cry",
        "hug" to "Hug",
        "wave" to "Wave",
        "pat" to "Pat",
        "blush" to "Blush",
        "dance" to "Dance",
        "clap" to "Clap",
        "think" to "Think",
        "facepalm" to "Facepalm",
        "sleep" to "Sleep",
        "wink" to "Wink",
        "shrug" to "Shrug",
        "thumbsup" to "Nice",
        "nope" to "Nope",
        "nod" to "Nod",
        "smug" to "Smug",
        "stare" to "Stare"
    )

    private val NEKOS_SAFE_CATEGORIES = setOf(
        "happy", "smile", "laugh", "cry", "hug", "wave", "pat", "blush",
        "dance", "clap", "think", "facepalm", "sleep", "wink", "shrug",
        "thumbsup", "nope", "nod", "baka", "smug", "stare", "yawn", "angry"
    )

    private val ALLOWED_HOSTS = setOf(
        "nekos.best",
        "api.nekos.best",
        "otakugifs.xyz",
        "cdn.otakugifs.xyz",
        "klipy.com",
        "static.klipy.com",
        "media.klipy.com"
    )

    private val NSFW_TERMS = listOf(
        "nsfw", "hentai", "ecchi", "porn", "xxx", "nude", "naked", "sex",
        "boob", "tit", "ass", "butt", "pussy", "dick", "cock", "fuck",
        "lewd", "ahegao", "oppai", "gore", "blood", "fetish", "bdsm",
        "cum", "penis", "vagina", "strip", "bikini", "lingerie", "r18", "18+"
    )

    fun containsNsfw(text: String): Boolean {
        val lower = text.lowercase()
        return NSFW_TERMS.any { lower.contains(it) }
    }

    fun isSafeGifUrl(raw: String?): Boolean {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty() || clean.length > 500) return false
        if (containsNsfw(clean)) return false
        val uri = runCatching { URI(clean) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase().orEmpty()
        val hostAllowed = host in ALLOWED_HOSTS ||
            host.endsWith(".klipy.com") ||
            host.endsWith(".otakugifs.xyz")
        if (!hostAllowed) return false
        val path = uri.path?.lowercase().orEmpty()
        return path.endsWith(".gif") || path.endsWith(".webp") ||
            path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg")
    }

    fun isSafeCategory(category: String): Boolean {
        val clean = category.trim().lowercase()
        return clean.isNotEmpty() && !containsNsfw(clean) && clean in NEKOS_SAFE_CATEGORIES
    }

    fun isSafeMalAvatarUrl(raw: String?): Boolean {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty() || clean.length > 400) return false
        val lower = clean.lowercase()
        if (lower.contains("questionmark") ||
            lower.contains("apple-touch-icon") ||
            lower.contains("/na.") ||
            lower.contains("/default.")
        ) {
            return false
        }
        val uri = runCatching { URI(clean) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase().orEmpty()
        return host == "cdn.myanimelist.net" ||
            host == "myanimelist.net" ||
            host.endsWith(".myanimelist.net") ||
            host == "s4.anilist.co" ||
            host.endsWith(".anilist.co")
    }

    private val SEARCH_ALIASES = mapOf(
        "lol" to "laugh", "funny" to "laugh", "haha" to "laugh", "meme" to "smug",
        "sad" to "cry", "tear" to "cry", "hi" to "wave", "hello" to "wave", "hey" to "wave",
        "bye" to "wave", "love" to "hug", "cute" to "pat", "shy" to "blush", "angry" to "mad",
        "mad" to "angry", "wow" to "surprised", "shock" to "shock", "ok" to "thumbsup",
        "nice" to "thumbsup", "cool" to "cool", "good" to "thumbsup", "yes" to "yes",
        "no" to "nope", "nah" to "nope", "sleepy" to "sleep", "tired" to "yawn",
        "run" to "run", "panic" to "panic", "scary" to "scared", "party" to "dance",
        "yay" to "celebrate", "hype" to "excited", "cringe" to "facepalm", "idiot" to "baka",
        "thinking" to "think", "idk" to "shrug", "bravo" to "clap", "gg" to "salute"
    )

    fun mapQueryToCategory(query: String, fallback: String = "laugh"): String {
        val mapped = query.trim().lowercase().split(Regex("\\s+"))
            .map { SEARCH_ALIASES[it] ?: it }
            .firstOrNull { isSafeCategory(it) }
        return mapped ?: if (isSafeCategory(fallback)) fallback else "laugh"
    }
}

object ProfanityFilter {
    private fun normalize(raw: String): String = raw
        .lowercase()
        .replace(Regex("[@4]"), "a")
        .replace('3', 'e')
        .replace(Regex("[1!|]"), "i")
        .replace('0', 'o')
        .replace(Regex("[$5]"), "s")
        .replace(Regex("[7+]"), "t")
        .replace(Regex("[*•#?]+"), "*")

    private val BANNED_PATTERNS: List<Regex> = listOf(
        // Censored / wildcard variants (e.g. puss*, f*ck, sh*t, b*tch, c*nt, d*ck, n*gg*, a*s)
        """(?<![a-z])p[\W_]*u[\W_]*s[\W_]*s[\W_]*[*y1i]""",
        """(?<![a-z])p[\W_]*[*][\W_]*s[\W_]*s[\W_]*y""",
        """(?<![a-z])f[\W_]*[u*][\W_]*c[\W_]*k""",
        """(?<![a-z])f[\W_]*u[\W_]*[*][\W_]*k""",
        """(?<![a-z])f[\W_]*c[\W_]*k(?![a-z])""",
        """(?<![a-z])s[\W_]*h[\W_]*[i*][\W_]*t""",
        """(?<![a-z])b[\W_]*[i*][\W_]*t[\W_]*c[\W_]*h""",
        """(?<![a-z])b[\W_]*t[\W_]*c[\W_]*h(?![a-z])""",
        """(?<![a-z])c[\W_]*[u*][\W_]*n[\W_]*t""",
        """(?<![a-z])d[\W_]*[i*][\W_]*c[\W_]*k""",
        """(?<![a-z])n[\W_]*[i*][\W_]*g[\W_]*g[\W_]*[a*e]""",
        """(?<![a-z])a[\W_]*[*][\W_]*s(?![a-z])""",
        // Strong curse words & NSFW terms (caught even with digits/suffixes like pussy123, fuckboy)
        """motherfuck""",
        """bullshit""",
        """dipshit""",
        """asshole""",
        """dumbass""",
        """jackass""",
        """fatass""",
        """dickhead""",
        """cocksuck""",
        """blowjob""",
        """handjob""",
        """boobjob""",
        """pornhub""",
        """hentai""",
        """ahegao""",
        """ecchi""",
        """nsfw""",
        """onlyfans""",
        """dildo""",
        """vibrator""",
        """orgasm""",
        """masturbat""",
        """ejaculat""",
        """penis""",
        """vagina""",
        """clitor""",
        """testicl""",
        """nipple""",
        """boob(?:s|ies|y)?""",
        """titt(?:y|ies)""",
        """whore""",
        """retard""",
        """faggot""",
        """nigger""",
        """nigga""",
        """pussy""",
        """bastard""",
        """porno(?:graphy)?""",
        """nude(?:s|ity)?(?![a-z])""",
        """naked(?![a-z])""",
        """sext(?:ing|s)?""",
        // Short words strictly letter-bounded so digits (sex69, ass99) are caught without flagging 'classic', 'title', 'grape', 'document'
        """(?<![a-z])fuck(?:s|ed|er|ers|ing|in|tard|boy|face|wit|off)?(?![a-z])""",
        """(?<![a-z])shit(?:s|ty|ted|ting|head|hole|face)?(?![a-z])""",
        """(?<![a-z])bitch(?:es|ed|ing|y)?(?![a-z])""",
        """(?<![a-z])cunt(?:s)?(?![a-z])""",
        """(?<![a-z])dick(?:s)?(?![a-z])""",
        """(?<![a-z])cock(?:s)?(?![a-z])""",
        """(?<![a-z])ass(?:es)?(?![a-z])""",
        """(?<![a-z])arse(?:s|hole)?(?![a-z])""",
        """(?<![a-z])sex(?:y|ual)?(?![a-z])""",
        """(?<![a-z])porn(?![a-z])""",
        """(?<![a-z])xxx+(?![a-z])""",
        """(?<![a-z])tit(?:s)?(?![a-z])""",
        """(?<![a-z])cum(?:s|ming|shot)?(?![a-z])""",
        """(?<![a-z])jizz(?![a-z])""",
        """(?<![a-z])anal(?![a-z])""",
        """(?<![a-z])fap(?:s|ping)?(?![a-z])""",
        """(?<![a-z])milf(?:s)?(?![a-z])""",
        """(?<![a-z])rape(?:s|d|ist)?(?![a-z])""",
        """(?<![a-z])rapist(?:s)?(?![a-z])""",
        """(?<![a-z])slut(?:s|ty)?(?![a-z])""",
        """(?<![a-z])hoe(?:s)?(?![a-z])""",
        """(?<![a-z])fag(?:s)?(?![a-z])""",
        """(?<![a-z])stfu(?![a-z])""",
        """(?<![a-z])gtfo(?![a-z])""",
        """(?<![a-z])kys(?![a-z])""",
        """(?<![a-z])bdsm(?![a-z])""",
        """(?<![a-z])fetish(?:es)?(?![a-z])""",
        """(?<![a-z])horny(?![a-z])""",
        """(?<![a-z])lewd(?![a-z])""",
        """(?<![a-z])oppai(?![a-z])""",
        """(?<![a-z])thot(?:s)?(?![a-z])""",
        """(?<![a-z])simp(?![a-z])""",
        """(?<![a-z])r18(?![a-z])"""
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    fun containsProfanity(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val normalized = normalize(clean)
        if (BANNED_PATTERNS.any { it.containsMatchIn(clean) || it.containsMatchIn(normalized) }) {
            return true
        }
        val collapsed = normalized.replace(Regex("""[\s._-]+"""), "")
        return collapsed != normalized && BANNED_PATTERNS.any { it.containsMatchIn(collapsed) }
    }
}

object ReservedNameFilter {
    private val RESERVED_EXACT = setOf(
        "demo", "admin", "administrator", "owner", "mod", "moderator",
        "staff", "dev", "developer", "official", "system", "support",
        "anilab", "founder", "creator", "ceo", "boss", "root", "sysadmin",
        "superuser", "team", "bot", "automod", "manager", "security",
        "verified", "verify", "helpdesk", "gm", "anonymous", "anilabviewer"
    )

    private val RESERVED_PATTERNS = listOf(
        """admin(?:istrator)?""",
        """moderator""",
        """(?<![a-z])owner(?![a-z])""",
        """(?<![a-z])staff(?![a-z])""",
        """(?<![a-z])mod(?:s)?(?![a-z])""",
        """(?<![a-z])dev(?:eloper|s)?(?![a-z])""",
        """(?<![a-z])official(?![a-z])""",
        """(?<![a-z])system(?![a-z])""",
        """(?<![a-z])support(?![a-z])""",
        """anilab""",
        """(?<![a-z])founder(?![a-z])""",
        """(?<![a-z])sysadmin(?![a-z])""",
        """(?<![a-z])superuser(?![a-z])""",
        """(?<![a-z])automod(?![a-z])""",
        """(?<![a-z])security(?![a-z])""",
        """(?<![a-z])verified(?![a-z])"""
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private fun normalize(raw: String): String = raw
        .lowercase()
        .replace(Regex("[@4]"), "a")
        .replace('3', 'e')
        .replace(Regex("[1!|]"), "i")
        .replace('0', 'o')
        .replace(Regex("[$5]"), "s")
        .replace(Regex("[7+]"), "t")

    fun isPlaceholderOrEmpty(raw: String): Boolean {
        val clean = raw.trim()
        return clean.isEmpty() || clean.equals("Demo", ignoreCase = true)
    }

    fun isReserved(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        val lower = clean.lowercase()
        val normalized = normalize(clean)
        val collapsed = normalized.replace(Regex("""[\s._-]+"""), "")
        if (lower in RESERVED_EXACT || collapsed in RESERVED_EXACT) return true
        return RESERVED_PATTERNS.any { it.containsMatchIn(clean) || it.containsMatchIn(normalized) }
    }
}

object AniListCharacterCache {
    private val cache = ConcurrentHashMap<String, List<MalCharacterItem>>()
    @Volatile
    private var defaultAvatars: List<MalCharacterItem> = emptyList()

    fun peek(malId: Int?, anilistId: Int?, title: String): List<MalCharacterItem>? {
        if (anilistId != null && anilistId > 0) {
            cache["al:$anilistId"]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        if (malId != null && malId > 0) {
            cache["mal:$malId"]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val cleanTitle = title.replace(Regex("""\s*\([^)]*\)\s*"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase()
        if (cleanTitle.length >= 2) {
            cache["title:$cleanTitle"]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun store(
        characters: List<MalCharacterItem>,
        malId: Int? = null,
        anilistId: Int? = null,
        titles: List<String> = emptyList()
    ) {
        if (characters.isEmpty()) return
        if (anilistId != null && anilistId > 0) cache["al:$anilistId"] = characters
        if (malId != null && malId > 0) cache["mal:$malId"] = characters
        for (t in titles) {
            val clean = t.replace(Regex("""\s*\([^)]*\)\s*"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .lowercase()
            if (clean.length >= 2) cache["title:$clean"] = characters
        }
    }

    fun parseCharactersFromMedia(mediaObj: JSONObject?): List<MalCharacterItem> {
        val edges = mediaObj?.optJSONObject("characters")?.optJSONArray("edges") ?: return emptyList()
        return buildList {
            for (i in 0 until edges.length()) {
                val edge = edges.optJSONObject(i) ?: continue
                val node = edge.optJSONObject("node") ?: continue
                val id = node.optInt("id", 0)
                val name = node.optJSONObject("name")?.optString("full")?.trim().orEmpty()
                val imgObj = node.optJSONObject("image")
                val imgUrl = imgObj?.optString("large")
                    ?.takeIf { it.isNotBlank() && SafeGifFilter.isSafeMalAvatarUrl(it) }
                    ?: imgObj?.optString("medium")
                        ?.takeIf { it.isNotBlank() && SafeGifFilter.isSafeMalAvatarUrl(it) }
                    ?: ""
                if (id > 0 && name.isNotBlank() && imgUrl.isNotBlank()) {
                    add(
                        MalCharacterItem(
                            id = 1_000_000_000 + id,
                            name = name,
                            role = edge.optString("role"),
                            imageUrl = imgUrl
                        )
                    )
                }
                if (size >= 24) break
            }
        }
    }

    fun parseAndCacheFromMedia(mediaObj: JSONObject?, extraTitles: List<String> = emptyList()): List<MalCharacterItem> {
        if (mediaObj == null) return emptyList()
        val parsed = parseCharactersFromMedia(mediaObj)
        if (parsed.isEmpty()) return emptyList()
        val alId = mediaObj.optInt("id", 0).takeIf { it > 0 }
        val malId = mediaObj.optInt("idMal", 0).takeIf { it > 0 }
        val titleObj = mediaObj.optJSONObject("title")
        val titles = buildList {
            addAll(extraTitles)
            titleObj?.optString("english")?.takeIf { it.isNotBlank() }?.let(::add)
            titleObj?.optString("romaji")?.takeIf { it.isNotBlank() }?.let(::add)
            titleObj?.optString("userPreferred")?.takeIf { it.isNotBlank() }?.let(::add)
        }
        store(parsed, malId = malId, anilistId = alId, titles = titles)
        return parsed
    }

    fun peekDefaultAvatars(): List<MalCharacterItem> = defaultAvatars
    fun storeDefaultAvatars(list: List<MalCharacterItem>) {
        if (list.isNotEmpty()) defaultAvatars = list
    }
}

sealed interface LiveChatEvent {
    data object Connected : LiveChatEvent
    data class History(val messages: List<LiveChatMessage>, val onlineCount: Int) : LiveChatEvent
    data class NewMessage(val message: LiveChatMessage, val onlineCount: Int) : LiveChatEvent
    data class LikeUpdated(val messageId: String, val likes: Int) : LiveChatEvent
    data class Deleted(val messageId: String, val deletedIds: List<String> = listOf(messageId)) : LiveChatEvent
    data class Error(val message: String) : LiveChatEvent
    data object Disconnected : LiveChatEvent
}

data class GifFetchResult(
    val gifs: List<GifItem>,
    val keywordSearchEnabled: Boolean,
    val blockedNsfw: Boolean = false
)

class LiveChatConnection(private val ws: WebSocket) {
    fun sendMessage(
        userId: String,
        author: String,
        avatarUrl: String? = null,
        content: String,
        gifUrl: String? = null,
        replyToId: String? = null,
        replyToAuthor: String? = null,
        replyToPreview: String? = null,
        attachedAnime: SharedAnimeCard? = null
    ): Boolean {
        val payload = JSONObject().apply {
            put("type", "send")
            put("userId", userId)
            put("author", author.take(32))
            if (SafeGifFilter.isSafeMalAvatarUrl(avatarUrl)) {
                put("avatarUrl", avatarUrl)
            }
            put("content", content.take(500))
            if (!gifUrl.isNullOrBlank() && SafeGifFilter.isSafeGifUrl(gifUrl)) {
                put("gifUrl", gifUrl)
            }
            if (!replyToId.isNullOrBlank()) put("replyToId", replyToId)
            if (!replyToAuthor.isNullOrBlank()) put("replyToAuthor", replyToAuthor.take(32))
            if (!replyToPreview.isNullOrBlank()) put("replyToPreview", replyToPreview.take(90))
            if (attachedAnime != null) {
                put(
                    "attachedAnime",
                    JSONObject().apply {
                        put("id", attachedAnime.id)
                        put("title", attachedAnime.title.take(120))
                        put("posterUrl", attachedAnime.posterUrl.take(400))
                        put("type", attachedAnime.type.take(24))
                        if (!attachedAnime.episodeTag.isNullOrBlank()) {
                            put("episodeTag", attachedAnime.episodeTag.take(24))
                        }
                    }
                )
            }
        }
        return ws.send(payload.toString())
    }

    fun toggleLike(userId: String, messageId: String): Boolean {
        val payload = JSONObject().apply {
            put("type", "like")
            put("userId", userId)
            put("messageId", messageId)
        }
        return ws.send(payload.toString())
    }

    fun deleteMessage(userId: String, messageId: String): Boolean {
        val payload = JSONObject().apply {
            put("type", "delete")
            put("userId", userId)
            put("messageId", messageId)
        }
        return ws.send(payload.toString())
    }

    fun close() {
        runCatching { ws.close(1000, "closed") }
    }
}

class CommentsBackendClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(45, TimeUnit.SECONDS)
        .build()

    fun isConfigured(baseUrl: String): Boolean {
        val clean = baseUrl.trim()
        return clean.startsWith("https://", ignoreCase = true) && clean.length > 12
    }

    private fun normalizeBase(baseUrl: String): String = baseUrl.trim().trimEnd('/')

    private fun encode(v: String): String = URLEncoder.encode(v, "UTF-8")

    private val characterClient: OkHttpClient = client.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    private val commentsCache = ConcurrentHashMap<String, Pair<Long, CommentsResponse>>()
    private val commentsCacheTtlMs = 90_000L

    fun invalidateCommentsCache(animeId: String) {
        commentsCache.remove(animeId)
    }

    private fun configuredKlipyKey(): String? {
        val raw = runCatching { BuildConfig.KLIPY_API_KEY }.getOrNull()?.trim().orEmpty()
        return if (raw.length >= 16 && raw != "MY_KLIPY_API_KEY") raw else null
    }

    private fun fetchKlipyDirect(apiKey: String, query: String): List<GifItem> {
        val endpoint = if (query.isNotEmpty()) "search" else "trending"
        val url = buildString {
            append("https://api.klipy.com/api/v1/").append(encode(apiKey)).append("/gifs/").append(endpoint)
            append("?per_page=24&limit=24&content_filter=high&customer_id=anilab")
            if (query.isNotEmpty()) append("&q=").append(encode(query))
        }
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "AniLab-Android/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val obj = JSONObject(resp.body?.string().orEmpty())
                val rawArr = when {
                    obj.optJSONArray("results") != null -> obj.optJSONArray("results")
                    obj.optJSONObject("data")?.optJSONArray("data") != null -> obj.optJSONObject("data")?.optJSONArray("data")
                    obj.optJSONArray("data") != null -> obj.optJSONArray("data")
                    else -> null
                } ?: JSONArray()
                buildList {
                    for (i in 0 until rawArr.length()) {
                        val item = rawArr.optJSONObject(i) ?: continue
                        val title = item.optString("title").ifBlank { item.optString("content_description") }.trim()
                        if (title.isNotEmpty() && SafeGifFilter.containsNsfw(title)) continue
                        val file = item.optJSONObject("file")
                        val mediaFormats = item.optJSONObject("media_formats")
                        val candidateUrl = file?.optJSONObject("sm")?.optJSONObject("gif")?.optString("url")
                            ?.takeIf { it.isNotBlank() }
                            ?: file?.optJSONObject("xs")?.optJSONObject("gif")?.optString("url")
                                ?.takeIf { it.isNotBlank() }
                            ?: file?.optJSONObject("md")?.optJSONObject("gif")?.optString("url")
                                ?.takeIf { it.isNotBlank() }
                            ?: file?.optJSONObject("hd")?.optJSONObject("gif")?.optString("url")
                                ?.takeIf { it.isNotBlank() }
                            ?: file?.optJSONObject("sm")?.optJSONObject("webp")?.optString("url")
                                ?.takeIf { it.isNotBlank() }
                            ?: mediaFormats?.optJSONObject("tinygif")?.optString("url")
                                ?.takeIf { it.isNotBlank() }
                            ?: mediaFormats?.optJSONObject("gif")?.optString("url")
                                ?.takeIf { it.isNotBlank() }
                            ?: mediaFormats?.optJSONObject("nanogif")?.optString("url")
                                ?.takeIf { it.isNotBlank() }
                        if (SafeGifFilter.isSafeGifUrl(candidateUrl)) {
                            add(
                                GifItem(
                                    url = candidateUrl!!,
                                    label = title.ifBlank { query.ifBlank { "GIF" } },
                                    source = "klipy"
                                )
                            )
                        }
                    }
                }.distinctBy { it.url }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchGifs(
        baseUrl: String,
        category: String = "happy",
        query: String = ""
    ): GifFetchResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        val cleanCat = category.trim().lowercase().ifBlank { "happy" }
        if ((cleanQuery.isNotEmpty() && SafeGifFilter.containsNsfw(cleanQuery)) ||
            SafeGifFilter.containsNsfw(cleanCat)
        ) {
            return@withContext GifFetchResult(
                gifs = emptyList(),
                keywordSearchEnabled = false,
                blockedNsfw = true
            )
        }

        // 1. Prefer Cloudflare Worker /api/gifs proxy (unlocks server-side KLIPY_API_KEY secret without exposing it)
        var workerFallback: GifFetchResult? = null
        if (isConfigured(baseUrl)) {
            val workerUrl = buildString {
                append(normalizeBase(baseUrl))
                append("/api/gifs?category=").append(encode(cleanCat))
                if (cleanQuery.isNotEmpty()) append("&q=").append(encode(cleanQuery))
            }
            val workerRes = runCatching {
                val req = Request.Builder().url(workerUrl).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    val obj = JSONObject(body)
                    val source = obj.optString("source")
                    val keywordEnabled = obj.optBoolean("keywordSearchEnabled", false)
                    val arr = obj.optJSONArray("gifs") ?: JSONArray()
                    val list = parseGifArray(arr)
                    source to GifFetchResult(gifs = list, keywordSearchEnabled = keywordEnabled)
                }
            }.getOrNull()
            if (workerRes != null && workerRes.second.gifs.isNotEmpty()) {
                if (workerRes.first.equals("klipy", ignoreCase = true)) {
                    return@withContext workerRes.second
                }
                workerFallback = workerRes.second
            }
        }

        // 2. Optional test/prototype Klipy key from AI Studio Secrets panel (BuildConfig.KLIPY_API_KEY)
        configuredKlipyKey()?.let { klipyKey ->
            val klipyGifs = fetchKlipyDirect(klipyKey, cleanQuery)
            if (klipyGifs.isNotEmpty()) {
                return@withContext GifFetchResult(gifs = klipyGifs, keywordSearchEnabled = true)
            }
        }

        if (workerFallback != null) {
            return@withContext workerFallback
        }

        // 3. Direct keyless SFW anime reaction GIFs (nekos.best + otakugifs.xyz) with keyword alias mapping
        val safeCat = if (cleanQuery.isNotEmpty()) {
            SafeGifFilter.mapQueryToCategory(cleanQuery, cleanCat)
        } else if (SafeGifFilter.isSafeCategory(cleanCat)) {
            cleanCat
        } else {
            "laugh"
        }
        val items = coroutineScope {
            val nekosDeferred = async {
                runCatching {
                    val req = Request.Builder()
                        .url("https://nekos.best/api/v2/${encode(safeCat)}?amount=8")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val obj = JSONObject(resp.body?.string().orEmpty())
                        val arr = obj.optJSONArray("results") ?: JSONArray()
                        buildList {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                val url = item.optString("url")
                                if (SafeGifFilter.isSafeGifUrl(url)) {
                                    add(
                                        GifItem(
                                            url = url,
                                            label = item.optString("anime_name").ifBlank { safeCat },
                                            source = "nekos.best"
                                        )
                                    )
                                }
                            }
                        }
                    }
                }.getOrDefault(emptyList())
            }

            val otakuDeferred = (0 until 4).map {
                async {
                    runCatching {
                        val req = Request.Builder()
                            .url("https://api.otakugifs.xyz/gif?reaction=${encode(safeCat)}&format=gif")
                            .get()
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val obj = JSONObject(resp.body?.string().orEmpty())
                            val url = obj.optString("url")
                            if (SafeGifFilter.isSafeGifUrl(url)) {
                                GifItem(url = url, label = safeCat, source = "otakugifs")
                            } else {
                                null
                            }
                        }
                    }.getOrNull()
                }
            }

            val nekos = nekosDeferred.await()
            val otaku = otakuDeferred.awaitAll().filterNotNull()
            (nekos + otaku).distinctBy { it.url }
        }
        GifFetchResult(gifs = items, keywordSearchEnabled = true)
    }

    private fun normalizeTitleForSearch(title: String): String =
        title
            .replace(Regex("""\s*\([^)]*\)\s*"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    /**
     * Fetches anime CHARACTERS ONLY (never staff) strictly from AniList GraphQL.
     * Staff is excluded at the query level.
     */
    private fun fetchAniListCharacters(
        malId: Int?,
        anilistId: Int?,
        searchTitle: String
    ): List<MalCharacterItem> {
        val cleanTitle = searchTitle.trim()
        val hasId = (malId != null && malId > 0) || (anilistId != null && anilistId > 0)
        if (!hasId && cleanTitle.length < 2) return emptyList()

        val query = """
            query (${'$'}id: Int, ${'$'}idMal: Int, ${'$'}search: String) {
              Media(id: ${'$'}id, idMal: ${'$'}idMal, search: ${'$'}search, type: ANIME) {
                id
                idMal
                title { english romaji userPreferred }
                characters(sort: [ROLE, FAVOURITES_DESC], perPage: 24) {
                  edges {
                    role
                    node {
                      id
                      name { full }
                      image { large medium }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val vars = JSONObject().apply {
            if (anilistId != null && anilistId > 0) {
                put("id", anilistId)
            } else if (malId != null && malId > 0) {
                put("idMal", malId)
            } else {
                put("search", cleanTitle)
            }
        }
        val payload = JSONObject().apply {
            put("query", query)
            put("variables", vars)
        }.toString()

        return runCatching {
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Referer", "https://anilist.co/")
                .header("Origin", "https://anilist.co")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 AniLab/1.0")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
            characterClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val mediaObj = root.optJSONObject("data")?.optJSONObject("Media") ?: return@use emptyList()
                AniListCharacterCache.parseAndCacheFromMedia(
                    mediaObj,
                    extraTitles = if (cleanTitle.length >= 2) listOf(cleanTitle) else emptyList()
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Fetches default Profile avatar characters strictly from AniList in exact order:
     * 1. Demon Slayer, 2. One Piece, 3. Jujutsu Kaisen, 4. Naruto
     */
    suspend fun fetchDefaultProfileAvatars(): List<MalCharacterItem> = withContext(Dispatchers.IO) {
        AniListCharacterCache.peekDefaultAvatars().takeIf { it.isNotEmpty() }?.let { return@withContext it }

        val query = """
            query {
              ds: Media(id: 101922, type: ANIME) {
                id
                characters(sort: [ROLE, FAVOURITES_DESC], perPage: 9) {
                  edges { role node { id name { full } image { large medium } } }
                }
              }
              op: Media(id: 21, type: ANIME) {
                id
                characters(sort: [ROLE, FAVOURITES_DESC], perPage: 9) {
                  edges { role node { id name { full } image { large medium } } }
                }
              }
              jjk: Media(id: 113415, type: ANIME) {
                id
                characters(sort: [ROLE, FAVOURITES_DESC], perPage: 9) {
                  edges { role node { id name { full } image { large medium } } }
                }
              }
              naruto: Media(id: 20, type: ANIME) {
                id
                characters(sort: [ROLE, FAVOURITES_DESC], perPage: 9) {
                  edges { role node { id name { full } image { large medium } } }
                }
              }
            }
        """.trimIndent()

        val payload = JSONObject().put("query", query).toString()
        val fetched = runCatching {
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Referer", "https://anilist.co/")
                .header("Origin", "https://anilist.co")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 AniLab/1.0")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
            characterClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val data = JSONObject(resp.body?.string().orEmpty()).optJSONObject("data")
                    ?: return@use emptyList()
                val ordered = listOf("ds", "op", "jjk", "naruto")
                ordered.flatMap { alias ->
                    AniListCharacterCache.parseCharactersFromMedia(data.optJSONObject(alias))
                }.distinctBy { it.id }
            }
        }.getOrDefault(emptyList())

        if (fetched.isNotEmpty()) {
            AniListCharacterCache.storeDefaultAvatars(fetched)
        }
        fetched
    }

    /**
     * Always fetches anime CHARACTERS only (never staff) from AniList GraphQL.
     * Returns immediately from AniListCharacterCache when already fetched with anime details.
     */
    suspend fun fetchMalCharacters(
        malId: Int?,
        fallbackTitle: String = "",
        anilistId: Int? = null
    ): List<MalCharacterItem> = withContext(Dispatchers.IO) {
        val cleanTitle = normalizeTitleForSearch(fallbackTitle)
        AniListCharacterCache.peek(malId, anilistId, cleanTitle)?.let { return@withContext it }

        var chars = fetchAniListCharacters(malId, anilistId, cleanTitle)
        if (chars.isEmpty() && cleanTitle.length >= 2 &&
            ((malId != null && malId > 0) || (anilistId != null && anilistId > 0))
        ) {
            chars = fetchAniListCharacters(null, null, cleanTitle)
        }
        if (chars.isNotEmpty()) {
            AniListCharacterCache.store(
                chars,
                malId = malId,
                anilistId = anilistId,
                titles = if (cleanTitle.length >= 2) listOf(cleanTitle) else emptyList()
            )
        }
        chars
    }

    suspend fun fetchComments(
        baseUrl: String,
        animeId: String,
        viewerId: String,
        forceRefresh: Boolean = false
    ): Result<CommentsResponse> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            commentsCache[animeId]?.let { (ts, cached) ->
                if (now - ts < commentsCacheTtlMs) {
                    return@withContext Result.success(cached)
                }
            }
        }
        runCatching {
            val url = "${normalizeBase(baseUrl)}/api/comments/${encode(animeId)}?viewerId=${encode(viewerId)}"
            val req = Request.Builder()
                .url(url)
                .header("x-user-id", viewerId)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(parseErrorMessage(text, "Failed to load comments", resp.code))
                }
                val obj = JSONObject(text)
                val commentsArr = obj.optJSONArray("comments") ?: JSONArray()
                val comments = buildList {
                    for (i in 0 until commentsArr.length()) {
                        commentsArr.optJSONObject(i)?.let { add(parseComment(it)) }
                    }
                }
                val likedArr = obj.optJSONArray("likedCommentIds") ?: JSONArray()
                val likedIds = buildList {
                    for (i in 0 until likedArr.length()) {
                        likedArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
                val result = CommentsResponse(
                    animeId = obj.optString("animeId", animeId),
                    totalCount = obj.optInt("totalCount", comments.size),
                    comments = comments,
                    likedCommentIds = likedIds
                )
                commentsCache[animeId] = System.currentTimeMillis() to result
                result
            }
        }
    }

    suspend fun postComment(
        baseUrl: String,
        animeId: String,
        userId: String,
        author: String,
        avatarUrl: String? = null,
        content: String,
        gifUrl: String? = null,
        parentCommentId: String? = null,
        replyToAuthor: String? = null,
        episodeTag: String? = null
    ): Result<AnimeComment> = withContext(Dispatchers.IO) {
        runCatching {
            if (ReservedNameFilter.isPlaceholderOrEmpty(author) || ReservedNameFilter.isReserved(author)) {
                error("Please set a valid username (Admin, Owner, Mod, Demo, etc. are reserved).")
            }
            if (ProfanityFilter.containsProfanity(content) || ProfanityFilter.containsProfanity(author)) {
                error("Please keep chat respectful — profanity is not allowed.")
            }
            if (!gifUrl.isNullOrBlank() && !SafeGifFilter.isSafeGifUrl(gifUrl)) {
                error("Only SFW GIFs from approved providers are allowed.")
            }
            val payload = JSONObject().apply {
                put("userId", userId)
                put("author", author.take(32))
                if (SafeGifFilter.isSafeMalAvatarUrl(avatarUrl)) {
                    put("avatarUrl", avatarUrl)
                }
                put("content", content.take(500))
                if (!gifUrl.isNullOrBlank()) put("gifUrl", gifUrl)
                if (!parentCommentId.isNullOrBlank()) put("parentCommentId", parentCommentId)
                if (!replyToAuthor.isNullOrBlank()) put("replyToAuthor", replyToAuthor.take(32))
                if (!episodeTag.isNullOrBlank()) put("episodeTag", episodeTag.take(24))
            }
            val url = "${normalizeBase(baseUrl)}/api/comments/${encode(animeId)}"
            val bodyBytes = payload.toString()
            val retryDelaysMs = longArrayOf(0L, 400L, 950L)
            var lastError: Throwable? = null
            for (attempt in retryDelaysMs.indices) {
                val waitMs = retryDelaysMs[attempt]
                if (waitMs > 0L) delay(waitMs)
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("x-user-id", userId)
                        .post(bodyBytes.toRequestBody(jsonMediaType))
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val text = resp.body?.string().orEmpty()
                        if (resp.isSuccessful) {
                            invalidateCommentsCache(animeId)
                            return@runCatching parseComment(JSONObject(text))
                        }
                        val errMsg = parseErrorMessage(text, "Could not post comment", resp.code)
                        if (resp.code in 500..599 && attempt < retryDelaysMs.lastIndex) {
                            lastError = IllegalStateException(errMsg)
                        } else {
                            throw IllegalArgumentException(errMsg)
                        }
                    }
                } catch (e: IllegalArgumentException) {
                    // Non-retryable client/validation/rate-limit error
                    throw e
                } catch (e: Throwable) {
                    lastError = e
                    if (attempt == retryDelaysMs.lastIndex) throw e
                }
            }
            throw (lastError ?: IllegalStateException("Could not post comment"))
        }
    }

    suspend fun toggleLike(
        baseUrl: String,
        animeId: String,
        commentId: String,
        userId: String
    ): Result<Pair<Boolean, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBase(baseUrl)}/api/comments/${encode(animeId)}/${encode(commentId)}/like"
            val req = Request.Builder()
                .url(url)
                .header("x-user-id", userId)
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error(parseErrorMessage(text, "Like failed", resp.code))
                val obj = JSONObject(text)
                obj.optBoolean("liked", false) to obj.optInt("likes", 0)
            }
        }
    }

    suspend fun deleteComment(
        baseUrl: String,
        animeId: String,
        commentId: String,
        userId: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBase(baseUrl)}/api/comments/${encode(animeId)}/${encode(commentId)}"
            val req = Request.Builder()
                .url(url)
                .header("x-user-id", userId)
                .delete()
                .build()
            client.newCall(req).execute().use { resp ->
                resp.isSuccessful
            }
        }
    }

    suspend fun reportComment(
        baseUrl: String,
        animeId: String,
        commentId: String,
        userId: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBase(baseUrl)}/api/comments/${encode(animeId)}/${encode(commentId)}/report"
            val req = Request.Builder()
                .url(url)
                .header("x-user-id", userId)
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                resp.isSuccessful
            }
        }
    }

    fun connectLiveChat(
        baseUrl: String,
        onEvent: (LiveChatEvent) -> Unit
    ): LiveChatConnection {
        val wsUrl = normalizeBase(baseUrl)
            .replaceFirst("https://", "wss://", ignoreCase = true) + "/ws/live"
        val req = Request.Builder().url(wsUrl).build()
        val socket = client.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onEvent(LiveChatEvent.Connected)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val obj = JSONObject(text)
                        when (obj.optString("type")) {
                            "history" -> {
                                val arr = obj.optJSONArray("messages") ?: JSONArray()
                                val messages = buildList {
                                    for (i in 0 until arr.length()) {
                                        arr.optJSONObject(i)?.let { add(parseLiveMessage(it)) }
                                    }
                                }
                                onEvent(LiveChatEvent.History(messages, obj.optInt("onlineCount", 1)))
                            }
                            "message" -> {
                                obj.optJSONObject("message")?.let {
                                    onEvent(
                                        LiveChatEvent.NewMessage(
                                            parseLiveMessage(it),
                                            obj.optInt("onlineCount", 1)
                                        )
                                    )
                                }
                            }
                            "like" -> {
                                onEvent(
                                    LiveChatEvent.LikeUpdated(
                                        obj.optString("messageId"),
                                        obj.optInt("likes", 0)
                                    )
                                )
                            }
                            "delete" -> {
                                val messageId = obj.optString("messageId")
                                val idsArr = obj.optJSONArray("deletedIds")
                                val deletedIds = if (idsArr != null && idsArr.length() > 0) {
                                    buildList {
                                        for (i in 0 until idsArr.length()) {
                                            idsArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                                        }
                                    }
                                } else {
                                    listOfNotNull(messageId.takeIf { it.isNotBlank() })
                                }
                                onEvent(LiveChatEvent.Deleted(messageId, deletedIds))
                            }
                            "error" -> {
                                onEvent(LiveChatEvent.Error(obj.optString("message", "Live chat error")))
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onEvent(LiveChatEvent.Disconnected)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onEvent(LiveChatEvent.Disconnected)
                }
            }
        )
        return LiveChatConnection(socket)
    }

    private fun parseErrorMessage(raw: String, fallback: String, statusCode: Int = 0): String {
        val parsed = runCatching { JSONObject(raw).optString("error") }.getOrDefault("")
        if (parsed.isNotBlank()) return parsed
        if (statusCode >= 500 || raw.contains("error code: 1101", ignoreCase = true)) {
            return "Comments server database is not ready yet. Please redeploy cloudflare-comments Worker."
        }
        return fallback
    }

    private fun parseGifArray(arr: JSONArray): List<GifItem> = buildList {
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val url = item.optString("url")
            if (SafeGifFilter.isSafeGifUrl(url)) {
                add(
                    GifItem(
                        url = url,
                        label = item.optString("label"),
                        source = item.optString("source", "nekos.best")
                    )
                )
            }
        }
    }

    private fun parseReply(obj: JSONObject): CommentReply {
        val rawGif = obj.optString("gifUrl").takeIf { it.isNotBlank() && it != "null" }
        val rawAvatar = obj.optString("avatarUrl").takeIf { it.isNotBlank() && it != "null" }
        return CommentReply(
            id = obj.optString("id"),
            author = obj.optString("author", "AniLab Viewer"),
            avatarInitials = obj.optString("avatarInitials", "AL"),
            content = obj.optString("content"),
            timeAgo = obj.optString("timeAgo", "Just now"),
            likes = obj.optInt("likes", 0),
            gifUrl = rawGif?.takeIf { SafeGifFilter.isSafeGifUrl(it) },
            replyToAuthor = obj.optString("replyToAuthor").takeIf { it.isNotBlank() && it != "null" },
            userId = obj.optString("userId").takeIf { it.isNotBlank() && it != "null" },
            createdAtMs = obj.optLong("createdAtMs", 0L),
            avatarUrl = rawAvatar?.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
        )
    }

    private fun parseComment(obj: JSONObject): AnimeComment {
        val rawGif = obj.optString("gifUrl").takeIf { it.isNotBlank() && it != "null" }
        val rawAvatar = obj.optString("avatarUrl").takeIf { it.isNotBlank() && it != "null" }
        val repliesArr = obj.optJSONArray("replies") ?: JSONArray()
        val replies = buildList {
            for (i in 0 until repliesArr.length()) {
                repliesArr.optJSONObject(i)?.let { add(parseReply(it)) }
            }
        }
        return AnimeComment(
            id = obj.optString("id"),
            author = obj.optString("author", "AniLab Viewer"),
            avatarInitials = obj.optString("avatarInitials", "AL"),
            content = obj.optString("content"),
            timeAgo = obj.optString("timeAgo", "Just now"),
            likes = obj.optInt("likes", 0),
            episodeTag = obj.optString("episodeTag").takeIf { it.isNotBlank() && it != "null" },
            replies = replies,
            gifUrl = rawGif?.takeIf { SafeGifFilter.isSafeGifUrl(it) },
            userId = obj.optString("userId").takeIf { it.isNotBlank() && it != "null" },
            createdAtMs = obj.optLong("createdAtMs", 0L),
            avatarUrl = rawAvatar?.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
        )
    }

    private fun parseLiveMessage(obj: JSONObject): LiveChatMessage {
        val rawGif = obj.optString("gifUrl").takeIf { it.isNotBlank() && it != "null" }
        val rawAvatar = obj.optString("avatarUrl").takeIf { it.isNotBlank() && it != "null" }
        val attachedObj = obj.optJSONObject("attachedAnime")
        val attached = attachedObj?.let {
            val id = it.optString("id")
            val title = it.optString("title")
            if (id.isNotBlank() && title.isNotBlank()) {
                SharedAnimeCard(
                    id = id,
                    title = title,
                    posterUrl = it.optString("posterUrl").takeIf { p -> p.startsWith("https://") }.orEmpty(),
                    type = it.optString("type", "TV"),
                    episodeTag = it.optString("episodeTag").takeIf { e -> e.isNotBlank() && e != "null" }
                )
            } else {
                null
            }
        }
        return LiveChatMessage(
            id = obj.optString("id"),
            userId = obj.optString("userId"),
            author = obj.optString("author", "AniLab Viewer"),
            avatarInitials = obj.optString("avatarInitials", "AL"),
            content = obj.optString("content"),
            timeAgo = obj.optString("timeAgo", "Just now"),
            likes = obj.optInt("likes", 0),
            gifUrl = rawGif?.takeIf { SafeGifFilter.isSafeGifUrl(it) },
            replyToId = obj.optString("replyToId").takeIf { it.isNotBlank() && it != "null" },
            replyToAuthor = obj.optString("replyToAuthor").takeIf { it.isNotBlank() && it != "null" },
            replyToPreview = obj.optString("replyToPreview").takeIf { it.isNotBlank() && it != "null" },
            attachedAnime = attached,
            createdAtMs = obj.optLong("createdAtMs", 0L),
            avatarUrl = rawAvatar?.takeIf { SafeGifFilter.isSafeMalAvatarUrl(it) }
        )
    }
}
