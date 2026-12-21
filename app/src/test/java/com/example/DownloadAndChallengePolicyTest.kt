package com.example

import com.example.data.model.DetectedAudioOption
import com.example.data.model.StreamServer
import com.example.data.player.StreamPlaylistParser
import com.example.data.remote.network.CloudflareInterceptor
import com.example.ui.components.CHALLENGE_POPUP_DELAY_MS
import com.example.ui.screens.isDownloadableServerOption
import com.example.ui.screens.isDubAudioOption
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DownloadAndChallengePolicyTest {

    @Test
    fun `isDubAudioOption classifies dub and sub labels accurately`() {
        assertTrue(isDubAudioOption(DetectedAudioOption("English (Dub)", "Dub", "en")))
        assertTrue(isDubAudioOption(DetectedAudioOption("English", "Sub", "eng")))
        assertTrue(isDubAudioOption(DetectedAudioOption("Dub Audio", "Sub", "und")))
        assertFalse(isDubAudioOption(DetectedAudioOption("Japanese (Sub)", "Sub", "ja")))
        assertFalse(isDubAudioOption(DetectedAudioOption("Sub", "Sub", "ja")))
    }

    @Test
    fun `isDownloadableServerOption excludes embed and iframe servers`() {
        val hls = StreamServer(id = "s1", name = "Ani.pm", quality = "1080p", audioType = "Sub", latencyMs = 100, kind = "hls", url = "https://cdn.example/master.m3u8", referer = "", providerId = "anipm", audioCode = "sub")
        val embed = StreamServer(id = "s2", name = "Embed", quality = "Auto", audioType = "Dub", latencyMs = 120, kind = "embed", url = "https://player.example/v/1", referer = "", providerId = "twin", audioCode = "dub")
        val iframe = StreamServer(id = "s3", name = "Iframe", quality = "Auto", audioType = "Dub", latencyMs = 130, kind = "iframe", url = "https://player.example/v/2", referer = "", providerId = "nun", audioCode = "dub")
        val embedUrl = StreamServer(id = "s4", name = "Sneaky", quality = "1080p", audioType = "Dub", latencyMs = 140, kind = "mp4", url = "https://player.example/embed/abc", referer = "", providerId = "other", audioCode = "dub")
        val onDemand = StreamServer(id = "ondemand_anipm_sub", name = "Ani.pm", quality = "On-Demand", audioType = "Sub", latencyMs = 150, kind = "ondemand", url = "", referer = "", providerId = "anipm", audioCode = "sub")

        assertTrue(isDownloadableServerOption(hls))
        assertTrue(isDownloadableServerOption(onDemand))
        assertFalse(isDownloadableServerOption(embed))
        assertFalse(isDownloadableServerOption(iframe))
        assertFalse(isDownloadableServerOption(embedUrl))
    }

    @Test
    fun `probeServerOptions excludes embed dub servers when excludeEmbeds is true`() = runBlocking {
        val subHls = StreamServer(
            id = "sub_hls",
            name = "Ani.pm",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 100,
            kind = "mp4",
            url = "https://cdn.example/ep1.mp4",
            referer = "",
            providerId = "anipm",
            audioCode = "sub"
        )
        val dubEmbed = StreamServer(
            id = "dub_embed",
            name = "Twin",
            quality = "Auto",
            audioType = "Dub",
            latencyMs = 120,
            kind = "embed",
            url = "https://player.example/embed/dub1",
            referer = "",
            providerId = "twin",
            audioCode = "dub"
        )

        val options = StreamPlaylistParser.probeServerOptions(
            client = OkHttpClient(),
            servers = listOf(subHls, dubEmbed),
            preferredServerId = "",
            subtitles = emptyList(),
            requestedAudio = "Sub",
            excludeEmbeds = true
        )

        assertEquals(listOf("sub_hls"), options.servers.map { it.id })
        assertFalse(options.audioOptions.any(::isDubAudioOption))
    }

    @Test
    fun `challenge popup waits 10 seconds and interceptor waits longer for human solve`() {
        assertEquals(10_000L, CHALLENGE_POPUP_DELAY_MS)
        assertTrue(CloudflareInterceptor.SOLVE_WAIT_MS > CHALLENGE_POPUP_DELAY_MS)
    }
}
