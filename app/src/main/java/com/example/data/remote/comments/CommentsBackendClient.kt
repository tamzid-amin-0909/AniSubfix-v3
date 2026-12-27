package com.example.data.remote.comments

import com.example.data.model.AnimeComment
import com.example.data.model.CommentReply
import com.example.data.model.CommentsResponse
import com.example.data.model.GifItem
import com.example.data.model.LiveChatMessage
import com.example.data.model.SharedAnimeCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
}

sealed interface LiveChatEvent {
    data object Connected : LiveChatEvent
    data class History(val messages: List<LiveChatMessage>, val onlineCount: Int) : LiveChatEvent
    data class NewMessage(val message: LiveChatMessage, val onlineCount: Int) : LiveChatEvent
    data class LikeUpdated(val messageId: String, val likes: Int) : LiveChatEvent
    data class Deleted(val messageId: String) : LiveChatEvent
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

        // If Cloudflare Worker is configured, prefer its /api/gifs proxy (unlocks optional KLIPY keyword search)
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
                    val keywordEnabled = obj.optBoolean("keywordSearchEnabled", false)
                    val arr = obj.optJSONArray("gifs") ?: JSONArray()
                    val list = parseGifArray(arr)
                    GifFetchResult(gifs = list, keywordSearchEnabled = keywordEnabled)
                }
            }.getOrNull()
            if (workerRes != null && workerRes.gifs.isNotEmpty()) {
                return@withContext workerRes
            }
        }

        // Direct keyless SFW anime reaction GIFs (nekos.best + otakugifs.xyz)
        val safeCat = if (SafeGifFilter.isSafeCategory(cleanCat)) cleanCat else "happy"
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
        GifFetchResult(gifs = items, keywordSearchEnabled = false)
    }

    suspend fun fetchComments(
        baseUrl: String,
        animeId: String,
        viewerId: String
    ): Result<CommentsResponse> = withContext(Dispatchers.IO) {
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
                    error(parseErrorMessage(text, "Failed to load comments"))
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
                CommentsResponse(
                    animeId = obj.optString("animeId", animeId),
                    totalCount = obj.optInt("totalCount", comments.size),
                    comments = comments,
                    likedCommentIds = likedIds
                )
            }
        }
    }

    suspend fun postComment(
        baseUrl: String,
        animeId: String,
        userId: String,
        author: String,
        content: String,
        gifUrl: String? = null,
        parentCommentId: String? = null,
        replyToAuthor: String? = null,
        episodeTag: String? = null
    ): Result<AnimeComment> = withContext(Dispatchers.IO) {
        runCatching {
            if (!gifUrl.isNullOrBlank() && !SafeGifFilter.isSafeGifUrl(gifUrl)) {
                error("Only SFW GIFs from approved providers are allowed.")
            }
            val payload = JSONObject().apply {
                put("userId", userId)
                put("author", author.take(32))
                put("content", content.take(500))
                if (!gifUrl.isNullOrBlank()) put("gifUrl", gifUrl)
                if (!parentCommentId.isNullOrBlank()) put("parentCommentId", parentCommentId)
                if (!replyToAuthor.isNullOrBlank()) put("replyToAuthor", replyToAuthor.take(32))
                if (!episodeTag.isNullOrBlank()) put("episodeTag", episodeTag.take(24))
            }
            val url = "${normalizeBase(baseUrl)}/api/comments/${encode(animeId)}"
            val req = Request.Builder()
                .url(url)
                .header("x-user-id", userId)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(parseErrorMessage(text, "Could not post comment"))
                }
                parseComment(JSONObject(text))
            }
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
                if (!resp.isSuccessful) error(parseErrorMessage(text, "Like failed"))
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
                                onEvent(LiveChatEvent.Deleted(obj.optString("messageId")))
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

    private fun parseErrorMessage(raw: String, fallback: String): String =
        runCatching { JSONObject(raw).optString("error").ifBlank { fallback } }.getOrDefault(fallback)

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
            createdAtMs = obj.optLong("createdAtMs", 0L)
        )
    }

    private fun parseComment(obj: JSONObject): AnimeComment {
        val rawGif = obj.optString("gifUrl").takeIf { it.isNotBlank() && it != "null" }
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
            createdAtMs = obj.optLong("createdAtMs", 0L)
        )
    }

    private fun parseLiveMessage(obj: JSONObject): LiveChatMessage {
        val rawGif = obj.optString("gifUrl").takeIf { it.isNotBlank() && it != "null" }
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
            createdAtMs = obj.optLong("createdAtMs", 0L)
        )
    }
}
