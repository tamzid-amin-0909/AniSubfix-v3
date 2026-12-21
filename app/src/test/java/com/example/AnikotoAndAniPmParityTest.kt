package com.example

import com.example.data.remote.providers.NativeStreamProvidersPart1
import com.example.data.remote.providers.ProviderHttpHelper
import com.example.data.remote.providers.ProviderResolveMedia
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnikotoAndAniPmParityTest {

    @Test
    fun `anikoto episode tag rejects mismatched data-mal instead of falling back to wrong anime`() {
        val part1 = NativeStreamProvidersPart1(ProviderHttpHelper(OkHttpClient()))
        val html = """
            <a data-num="1" data-dub="1" data-mal="99999" data-ids="wrong-anime">EP 1</a>
        """.trimIndent()

        assertNull(part1.findAniKotoEpisodeTag(html, malId = 12345, audio = "dub", ep = 1))
        val matched = part1.findAniKotoEpisodeTag(html, malId = 99999, audio = "dub", ep = 1)
        assertNotNull(matched)
        assertTrue(matched!!.contains("wrong-anime"))
    }

    @Test
    fun `anikoto skips stream ani endpoint when anilist id is unknown`() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls += url
                val body = when {
                    url.contains("megaplay.buzz/stream/mal/555/1/dub") -> """<html><title>Error</title></html>"""
                    url.contains("anikototv.to/ajax/anime/search") -> """{"html":""}"""
                    else -> """<html></html>"""
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()

        val part1 = NativeStreamProvidersPart1(ProviderHttpHelper(client))
        val media = ProviderResolveMedia(
            anilistId = 0,
            malId = 555,
            titles = listOf("Example Show"),
            totalEpisodes = 12
        )

        val result = part1.resolve("anikoto", media, episode = 1, audio = "dub")
        assertNull(result)
        assertFalse(
            "Must never call /stream/ani/ with an unknown AniList ID or MAL ID",
            requestedUrls.any { it.contains("/stream/ani/") }
        )
        assertTrue(
            "Should fall back to /stream/mal/ when MAL ID is present",
            requestedUrls.any { it.contains("/stream/mal/555/1/dub") }
        )
    }

    @Test
    fun `anipm rejects missing effectiveLanguage and omits referer headers on stream`() = runBlocking {
        var missingEffective = true
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val json = when {
                    url.contains("playback-bootstrap") && missingEffective ->
                        """{"settlarSelection":"sel123"}"""
                    url.contains("playback-bootstrap") ->
                        """{"effectiveLanguage":"sub","settlarSelection":"sel123"}"""
                    url.contains("settlar/session") ->
                        """{"embedUrl":"https://embed.settlar.io/e?t=tok123"}"""
                    url.contains("embed.settlar.io/api/embed/session") ->
                        """{"source":"https://cdn.settlar.io/master.m3u8","subtitles":[]}"""
                    else -> "{}"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val part1 = NativeStreamProvidersPart1(ProviderHttpHelper(client))
        val media = ProviderResolveMedia(
            anilistId = 16498,
            malId = 16498,
            titles = listOf("Attack on Titan"),
            totalEpisodes = 25
        )

        // Missing effectiveLanguage must be rejected so dub is never faked
        assertNull(part1.resolve("anipm", media, episode = 1, audio = "dub"))

        // Explicit matching effectiveLanguage succeeds with empty Referer/extraHeaders
        missingEffective = false
        val subResult = part1.resolve("anipm", media, episode = 1, audio = "sub")
        assertNotNull(subResult)
        val server = subResult!!.servers.single()
        assertEquals("", server.referer)
        assertTrue(server.extraHeaders.isEmpty())
    }

    @Test
    fun `referer-free server never steals another server referer or origin`() {
        val megaplayServer = com.example.data.model.StreamServer(
            id = "anikoto_sub_0",
            name = "AniKoto",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 100,
            kind = "hls",
            url = "https://cdn.megaplay.buzz/master.m3u8",
            referer = "https://megaplay.buzz/",
            extraHeaders = mapOf("Referer" to "https://megaplay.buzz/"),
            providerId = "anikoto",
            audioCode = "sub"
        )
        val aniPmServer = com.example.data.model.StreamServer(
            id = "anipm_al_sub_0",
            name = "Ani.pm",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 120,
            kind = "hls",
            url = "https://cdn.settlar.io/master.m3u8",
            referer = "",
            extraHeaders = emptyMap(),
            providerId = "anipm",
            audioCode = "sub"
        )
        val stream = com.example.data.model.EpisodeStreamResponse(
            animeId = "16498",
            animeTitle = "Attack on Titan",
            posterKey = "",
            accentColor = "#D9232E",
            episodeNumber = 1,
            episodeTitle = "Episode 1",
            durationSeconds = 1440,
            servers = listOf(megaplayServer, aniPmServer),
            subtitles = emptyList(),
            prevEpisodeNumber = null,
            nextEpisodeNumber = 2,
            totalAvailableEpisodes = 25
        )

        val aniPmState = com.example.ui.viewmodel.PlayerUiState(
            stream = stream,
            selectedServer = aniPmServer
        )
        assertEquals("", aniPmState.effectiveReferer)
        assertTrue(aniPmState.effectiveHeaders.isEmpty())

        val megaplayState = com.example.ui.viewmodel.PlayerUiState(
            stream = stream,
            selectedServer = megaplayServer
        )
        assertEquals("https://megaplay.buzz/", megaplayState.effectiveReferer)
        assertEquals("https://megaplay.buzz/", megaplayState.effectiveHeaders["Referer"])
        assertEquals("https://megaplay.buzz", megaplayState.effectiveHeaders["Origin"])
    }
}
