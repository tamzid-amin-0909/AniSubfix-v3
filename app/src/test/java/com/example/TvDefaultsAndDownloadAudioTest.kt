package com.example

import android.content.res.Configuration
import androidx.compose.ui.unit.Density
import com.example.data.local.UserPreferences
import com.example.data.model.DetectedAudioOption
import com.example.data.model.StreamServer
import com.example.data.player.StreamPlaylistParser
import com.example.ui.screens.audioOptionUniqueKey
import com.example.util.TvUtils
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvDefaultsAndDownloadAudioTest {

    @Test
    fun `default UserPreferences match 15 percent opacity 10 percent shadow and ready-only ON`() {
        val defaults = UserPreferences()
        assertEquals(38, defaults.subtitleBgOpacity)
        assertEquals(3.2f, defaults.subtitleShadowRadius, 0.01f)
        assertTrue(defaults.showOnlyReadyOrEmbedServers)
    }

    @Test
    fun `TvUtils detects TV mode strictly and scales density down`() {
        assertFalse(
            TvUtils.isTelevisionMode(
                uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
                hasLeanback = false,
                hasTelevisionFeature = false
            )
        )
        assertTrue(
            TvUtils.isTelevisionMode(
                uiModeType = Configuration.UI_MODE_TYPE_TELEVISION,
                hasLeanback = false,
                hasTelevisionFeature = false
            )
        )
        assertTrue(
            TvUtils.isTelevisionMode(
                uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
                hasLeanback = true,
                hasTelevisionFeature = false
            )
        )

        val scaled = TvUtils.tvScaleDensity(Density(density = 3.0f, fontScale = 1.0f))
        assertTrue(scaled.density < 3.0f)
        assertTrue(scaled.fontScale < 1.0f)
    }

    @Test
    fun `audioOptionUniqueKey differentiates two tracks both named English`() {
        val first = DetectedAudioOption(
            label = "English",
            audioType = "Dub",
            groupId = "audio-0",
            language = "en",
            uri = "https://cdn.example/en1.m3u8"
        )
        val second = DetectedAudioOption(
            label = "English",
            audioType = "Dub",
            groupId = "audio-1",
            language = "en",
            uri = "https://cdn.example/en2.m3u8"
        )
        assertNotEquals(audioOptionUniqueKey(first, 0), audioOptionUniqueKey(second, 1))
        assertNotEquals(audioOptionUniqueKey(first, 0), audioOptionUniqueKey(first, 1))
    }

    @Test
    fun `probeServerOptions scoped to active server excludes unrelated provider audio languages`() = runBlocking {
        val hlsBody = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            https://cdn.example/720.m3u8
        """.trimIndent()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(hlsBody.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                    .build()
            }
            .build()
        val servers = listOf(
            StreamServer(
                id = "sub_srv",
                name = "Miruro",
                quality = "1080P",
                audioType = "Sub",
                latencyMs = 50,
                kind = "hls",
                url = "https://cdn.example/master.m3u8",
                providerId = "miruro"
            ),
            StreamServer(
                id = "other_hindi",
                name = "Hindi Provider",
                quality = "720P",
                audioType = "Dub",
                latencyMs = 120,
                kind = "hls",
                url = "https://other.example/hindi.m3u8",
                providerId = "hindi"
            )
        )
        val leakedExtra = listOf(
            DetectedAudioOption(label = "Arabic", audioType = "Dub", language = "ar"),
            DetectedAudioOption(label = "Spanish", audioType = "Dub", language = "es")
        )
        val options = StreamPlaylistParser.probeServerOptions(
            client = fakeClient,
            servers = servers,
            preferredServerId = "sub_srv",
            subtitles = emptyList(),
            requestedAudio = "Sub",
            extraAudioOptions = leakedExtra,
            excludeEmbeds = true,
            scopeAudioToActiveServer = true
        )
        val labels = options.audioOptions.map { it.label }
        assertFalse("Expected no leaked Arabic track, got $labels", labels.any { it.contains("Arabic", true) })
        assertFalse("Expected no leaked Spanish track, got $labels", labels.any { it.contains("Spanish", true) })
        assertTrue("Expected Japanese Sub track for selected Sub server, got $labels", labels.any { it.contains("Japanese", true) || it.contains("Sub", true) })
    }
}
