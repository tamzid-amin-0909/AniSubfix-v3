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
    const val WEBSITE_URL = "https://anilab-server.pages.dev/"
    const val UPDATER_URL = "https://anilab-server.pages.dev/updater.json"
    const val ANNOUNCEMENT_URL = "https://anilab-server.pages.dev/anouncement.json"
    const val TELEGRAM_URL = "https://t.me/AnilabPro"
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
    val android: UpdaterAndroidConfig? = null
) {
    fun hasValidSchema(): Boolean = isTest != null && openForAll != null

    /** Defaults strictly to false when missing, null, or false. */
    fun isShowBrandingEnabled(): Boolean = (showBrandingUpper ?: showBranding) == true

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

    suspend fun fetchUpdaterGate(installedVersion: String): RemoteGateResult = withContext(Dispatchers.IO) {
        val result = runCatching {
            val request = Request.Builder()
                .url(AniLabLinks.UPDATER_URL)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .build()
            configClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@runCatching RemoteGateResult.Blocked("Server returned HTTP ${response.code}")
                }
                val rawJson = response.body?.string().orEmpty()
                if (rawJson.isBlank()) {
                    return@runCatching RemoteGateResult.Blocked("Empty updater response")
                }
                val parsed = moshi.adapter(UpdaterConfigResponse::class.java).fromJson(rawJson)
                if (parsed == null || !parsed.hasValidSchema()) {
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

        result.getOrElse { err ->
            RemoteGateResult.Blocked(err.message ?: "Unable to reach server")
        }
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
}
