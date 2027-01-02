package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object AniLabLinks {
    const val WEBSITE_URL = "https://anilabpro.pages.dev/"
    const val UPDATER_URL = "https://anilab-server.pages.dev/updater.json"
    const val MOBILE_UPDATER_URL = "https://anilab-server.pages.dev/updater-mobile.json"
    const val ANNOUNCEMENT_URL = "https://anilab-server.pages.dev/anouncement.json"
    const val ANILIST_CONFIG_URL = "https://anilab-server.pages.dev/anilist.json"
    const val MAL_CONFIG_URL = "https://anilab-server.pages.dev/mal.json"
    const val TELEGRAM_URL = "https://t.me/AnilabPro"
}

enum class HomeMixedOrder(val wireValue: String) {
    NORMAL("normal"),
    ANILIST("anilist"),
    MAL("mal");

    companion object {
        fun parse(raw: String?): HomeMixedOrder = when (raw?.trim()?.lowercase()) {
            "anilist", "anilist_first", "anilistfirst" -> ANILIST
            "mal", "myanimelist", "mal_first", "malfirst" -> MAL
            "normal", "anilab", "mixed", "interleaved" -> NORMAL
            else -> NORMAL
        }
    }
}

@JsonClass(generateAdapter = true)
data class UpdaterAndroidConfig(
    val latestVersion: String? = null,
    val forceUpdate: Boolean? = null,
    val downloadUrl: String? = null,
    val releaseNotes: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class UpdaterConfigResponse(
    val isTest: Boolean? = null,
    val openForAll: Boolean? = null,
    val testUrl: String? = null,
    val morelikethis: String? = null,
    val isGifAllow: Boolean? = null,
    @Json(name = "ShowBranding") val showBrandingUpper: Boolean? = null,
    val showBranding: Boolean? = null,
    val showSliderTitleArt: Boolean? = null,
    val showDetailTitleArt: Boolean? = null,
    val showTitleArt: Boolean? = null,
    val showEpisodeImages: Boolean? = null,
    val mixedHomeOrder: String? = null,
    val homeMixedMode: String? = null,
    val mixedOrder: String? = null,
    val anilistConfigUrl: String? = null,
    val malConfigUrl: String? = null,
    val android: UpdaterAndroidConfig? = null
) {
    fun hasValidSchema(): Boolean = isTest != null && openForAll != null

    /** Defaults strictly to false when missing, null, or false. */
    fun isShowBrandingEnabled(): Boolean = (showBrandingUpper ?: showBranding) == true

    /** Controls TV hero slider art logo vs original text title. */
    fun resolvedSliderTitleArt(defaultValue: Boolean): Boolean =
        showSliderTitleArt ?: showTitleArt ?: defaultValue

    /** Controls Details panel title art logo default when user has not explicitly toggled it. */
    fun resolvedDetailTitleArt(defaultValue: Boolean): Boolean =
        showDetailTitleArt ?: showTitleArt ?: defaultValue

    /** Controls AniZip episode thumbnails default when user has not explicitly toggled it. */
    fun resolvedEpisodeImages(defaultValue: Boolean): Boolean =
        showEpisodeImages ?: defaultValue

    /**
     * Controls how Mixed Home sections order AniList vs MyAnimeList cards:
     * "normal" / "anilab" -> interleaved,
     * "anilist" -> AniList first half, MAL second half,
     * "mal" -> MAL first half, AniList second half.
     */
    fun parsedMixedHomeOrder(): HomeMixedOrder =
        HomeMixedOrder.parse(mixedHomeOrder ?: homeMixedMode ?: mixedOrder)

    fun parsedRemoteMoreLikeThisLayout(): com.example.data.local.RelatedLayoutMode? =
        when (morelikethis?.trim()) {
            "1" -> com.example.data.local.RelatedLayoutMode.SLIDER
            "2" -> com.example.data.local.RelatedLayoutMode.GRID_2
            "3" -> com.example.data.local.RelatedLayoutMode.GRID_3
            else -> null
        }
}

@JsonClass(generateAdapter = true)
data class AnnouncementButtonConfig(
    val text: String? = null,
    val url: String? = null,
    val action: String? = null,
    val style: String? = null
)

@JsonClass(generateAdapter = true)
data class AnnouncementPayload(
    val id: String? = null,
    val active: Boolean? = null,
    val title: String? = null,
    val description: String? = null,
    val imageUrl: String? = null,
    val buttons: List<AnnouncementButtonConfig>? = null
)

@JsonClass(generateAdapter = true)
data class AnnouncementWrapperResponse(
    val announcement: AnnouncementPayload? = null
)

sealed interface RemoteGateResult {
    data class Allowed(
        val config: UpdaterConfigResponse,
        val updateAvailable: Boolean,
        val forceUpdate: Boolean,
        val latestVersion: String,
        val downloadUrl: String,
        val releaseNotes: List<String>
    ) : RemoteGateResult

    data class Blocked(
        val reason: String
    ) : RemoteGateResult
}

object VersionComparator {
    /**
     * Compares [latestVersion] against [installedVersion].
     * Returns true strictly when [latestVersion] is newer than [installedVersion],
     * avoiding false update prompts when versions match or remote lags behind.
     */
    fun isNewerVersion(latestVersion: String?, installedVersion: String?): Boolean {
        val cleanLatest = normalize(latestVersion)
        val cleanInstalled = normalize(installedVersion)
        if (cleanLatest.isEmpty() || cleanInstalled.isEmpty()) return false
        if (cleanLatest == cleanInstalled) return false

        val latestParts = cleanLatest.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val installedParts = cleanInstalled.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(latestParts.size, installedParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = installedParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    private fun normalize(raw: String?): String =
        raw?.trim()?.removePrefix("v")?.removePrefix("V")?.trim().orEmpty()
}

class RemoteConfigService(
    private val client: OkHttpClient,
    private val moshi: Moshi
) {
    private val configClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun fetchUpdaterGate(
        installedVersion: String,
        isTv: Boolean = false
    ): RemoteGateResult = withContext(Dispatchers.IO) {
        val candidateUrls = if (isTv) {
            listOf(AniLabLinks.UPDATER_URL)
        } else {
            listOf(AniLabLinks.MOBILE_UPDATER_URL, AniLabLinks.UPDATER_URL)
        }
        var lastError = "Unable to reach server"
        for (url in candidateUrls) {
            val result = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("Accept", "application/json")
                    .build()
                configClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        if (url == AniLabLinks.MOBILE_UPDATER_URL && response.code == 404) {
                            return@use null
                        }
                        return@runCatching RemoteGateResult.Blocked("Server returned HTTP ${response.code}")
                    }
                    val rawJson = response.body?.string().orEmpty()
                    if (rawJson.isBlank()) {
                        if (url == AniLabLinks.MOBILE_UPDATER_URL) return@use null
                        return@runCatching RemoteGateResult.Blocked("Empty updater response")
                    }
                    val parsed = moshi.adapter(UpdaterConfigResponse::class.java).fromJson(rawJson)
                    if (parsed == null || !parsed.hasValidSchema()) {
                        if (url == AniLabLinks.MOBILE_UPDATER_URL) return@use null
                        return@runCatching RemoteGateResult.Blocked("Invalid updater configuration")
                    }
                    if (parsed.openForAll != true) {
                        return@runCatching RemoteGateResult.Blocked("Service temporarily unavailable")
                    }

                    val androidCfg = parsed.android
                    val latestVer = androidCfg?.latestVersion?.trim().orEmpty()
                    val updateAvailable = VersionComparator.isNewerVersion(latestVer, installedVersion)
                    val forceUpdate = updateAvailable && (androidCfg?.forceUpdate == true)
                    val downloadUrl = androidCfg?.downloadUrl?.trim()?.ifBlank { AniLabLinks.WEBSITE_URL }
                        ?: AniLabLinks.WEBSITE_URL
                    val notes = androidCfg?.releaseNotes.orEmpty().filter { it.isNotBlank() }

                    RemoteGateResult.Allowed(
                        config = parsed,
                        updateAvailable = updateAvailable,
                        forceUpdate = forceUpdate,
                        latestVersion = latestVer,
                        downloadUrl = downloadUrl,
                        releaseNotes = notes
                    )
                }
            }
            val gate = result.getOrElse { err ->
                lastError = err.message ?: lastError
                null
            }
            if (gate != null) return@withContext gate
        }
        RemoteGateResult.Blocked(lastError)
    }

    suspend fun fetchActiveAnnouncement(): AnnouncementPayload? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(AniLabLinks.ANNOUNCEMENT_URL)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .build()
            configClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val rawJson = response.body?.string().orEmpty()
                if (rawJson.isBlank()) return@runCatching null
                val wrapper = moshi.adapter(AnnouncementWrapperResponse::class.java).fromJson(rawJson)
                val payload = wrapper?.announcement
                if (payload != null && payload.active == true &&
                    (!payload.title.isNullOrBlank() || !payload.description.isNullOrBlank())
                ) {
                    payload
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    suspend fun fetchRawJson(url: String): String? = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true) &&
            !cleanUrl.startsWith("http://", ignoreCase = true)
        ) {
            return@withContext null
        }
        runCatching {
            val request = Request.Builder()
                .url(cleanUrl)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .build()
            configClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                response.body?.string()?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }
}
