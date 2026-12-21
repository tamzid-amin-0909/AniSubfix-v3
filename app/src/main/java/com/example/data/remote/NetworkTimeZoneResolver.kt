package com.example.data.remote

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class IpWhoIsTimezoneDto(
    val id: String? = null
)

@JsonClass(generateAdapter = true)
data class IpWhoIsResponseDto(
    val success: Boolean? = null,
    val timezone: IpWhoIsTimezoneDto? = null
)

@JsonClass(generateAdapter = true)
data class IpApiResponseDto(
    val status: String? = null,
    val timezone: String? = null
)

/**
 * Resolves the active IANA TimeZone using network geo-IP timezone services first,
 * falling back cleanly to the device's default timezone if offline or unreachable.
 */
object NetworkTimeZoneResolver {
    private const val CACHE_TTL_MS = 60L * 60L * 1000L

    @Volatile
    private var cachedZone: TimeZone? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    fun currentTimeZone(): TimeZone = cachedZone ?: TimeZone.getDefault()

    suspend fun resolveTimeZone(
        client: OkHttpClient,
        moshi: Moshi,
        forceRefresh: Boolean = false
    ): TimeZone {
        val nowMs = System.currentTimeMillis()
        val existing = cachedZone
        if (!forceRefresh && existing != null && (nowMs - cachedAtMs) < CACHE_TTL_MS) {
            return existing
        }

        val resolved = withContext(Dispatchers.IO) {
            val probeClient = client.newBuilder()
                .connectTimeout(2500, TimeUnit.MILLISECONDS)
                .readTimeout(2500, TimeUnit.MILLISECONDS)
                .callTimeout(3000, TimeUnit.MILLISECONDS)
                .build()

            fetchTimeZoneFromIpWhoIs(probeClient, moshi)
                ?: fetchTimeZoneFromIpApi(probeClient, moshi)
                ?: TimeZone.getDefault()
        }

        cachedZone = resolved
        cachedAtMs = System.currentTimeMillis()
        return resolved
    }

    private fun fetchTimeZoneFromIpWhoIs(client: OkHttpClient, moshi: Moshi): TimeZone? = runCatching {
        val req = Request.Builder()
            .url("https://ipwho.is/?fields=success,timezone")
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return@runCatching null
            val dto = moshi.adapter(IpWhoIsResponseDto::class.java).fromJson(body) ?: return@runCatching null
            if (dto.success == false) return@runCatching null
            parseValidTimeZone(dto.timezone?.id)
        }
    }.getOrNull()

    private fun fetchTimeZoneFromIpApi(client: OkHttpClient, moshi: Moshi): TimeZone? = runCatching {
        val req = Request.Builder()
            .url("https://ipapi.co/timezone/")
            .header("Accept", "text/plain")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val raw = resp.body?.string()?.trim().orEmpty()
            parseValidTimeZone(raw)
        }
    }.getOrNull()

    fun parseValidTimeZone(id: String?): TimeZone? {
        val clean = id?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val available = TimeZone.getAvailableIDs()
        if (available.any { it.equals(clean, ignoreCase = true) }) {
            return TimeZone.getTimeZone(clean)
        }
        if (clean.startsWith("GMT", ignoreCase = true) || clean.startsWith("UTC", ignoreCase = true)) {
            return TimeZone.getTimeZone(clean)
        }
        return null
    }

    /**
     * Parses airTime strings like "19:30", "7:05 PM", or ISO timestamps into minutes since midnight [0..1439]
     * in the given timezone.
     */
    fun parseAirTimeMinutesOfDay(airTime: String?, timeZone: TimeZone = currentTimeZone()): Int? {
        val clean = airTime?.trim().orEmpty()
        if (clean.isEmpty()) return null

        val match24 = Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$""").matchEntire(clean)
        if (match24 != null) {
            val h = match24.groupValues[1].toIntOrNull() ?: return null
            val m = match24.groupValues[2].toIntOrNull() ?: return null
            if (h in 0..23 && m in 0..59) return h * 60 + m
        }

        val match12 = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""", RegexOption.IGNORE_CASE).matchEntire(clean)
        if (match12 != null) {
            val rawH = match12.groupValues[1].toIntOrNull() ?: return null
            val m = match12.groupValues[2].toIntOrNull() ?: return null
            val amPm = match12.groupValues[3].uppercase(Locale.ENGLISH)
            if (rawH in 1..12 && m in 0..59) {
                val h = when {
                    amPm == "AM" && rawH == 12 -> 0
                    amPm == "PM" && rawH < 12 -> rawH + 12
                    else -> rawH
                }
                return h * 60 + m
            }
        }

        val isoPatterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in isoPatterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    this.timeZone = if (pattern.endsWith("'Z'")) TimeZone.getTimeZone("UTC") else timeZone
                }.parse(clean)
            }.getOrNull()
            if (parsed != null) {
                val cal = Calendar.getInstance(timeZone).apply { time = parsed }
                return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            }
        }
        return null
    }

    /**
     * Evaluates whether a scheduled slot on [slotDateIso] at [airTime] has already aired relative
     * to [nowCal] (configured with the resolved timezone).
     */
    fun isSlotPassed(
        slotDateIso: String,
        airTime: String?,
        nowCal: Calendar
    ): Boolean {
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = nowCal.timeZone
        }
        val todayIso = isoFmt.format(nowCal.time)
        if (slotDateIso < todayIso) return true
        if (slotDateIso > todayIso) return false

        val airMinutes = parseAirTimeMinutesOfDay(airTime, nowCal.timeZone) ?: return false
        val nowMinutes = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        return airMinutes <= nowMinutes
    }

    /**
     * Human-readable elapsed label for a passed slot today (e.g. "Just now", "24m ago", "2h ago").
     */
    fun formatElapsedToday(airTime: String?, nowCal: Calendar): String {
        val airMinutes = parseAirTimeMinutesOfDay(airTime, nowCal.timeZone) ?: return "Today"
        val nowMinutes = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        val diff = (nowMinutes - airMinutes).coerceAtLeast(0)
        return when {
            diff < 2 -> "Just now"
            diff < 60 -> "${diff}m ago"
            else -> "${diff / 60}h ago"
        }
    }
}
