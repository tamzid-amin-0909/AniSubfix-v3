package com.example

import com.example.data.download.HlsEpisodeDownloader
import com.example.data.local.DownloadEntity
import com.example.data.player.PlayerMediaCache
import com.example.data.player.StreamPlaylistParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DownloadAndCacheUnitTest {

    @Test
    fun `video cache limit is strictly capped at 30 MB`() {
        assertEquals(30L * 1024L * 1024L, PlayerMediaCache.MAX_CACHE_BYTES)
    }

    @Test
    fun `hls detector recognizes explicit hls kind and extensionless playlists`() {
        assertTrue(HlsEpisodeDownloader.isHlsUrlOrKind("https://cdn.example.com/stream/1234", "hls"))
        assertTrue(HlsEpisodeDownloader.isHlsUrlOrKind("https://cdn.example.com/v/master.m3u8?v=1", "mp4"))
        assertFalse(HlsEpisodeDownloader.isHlsUrlOrKind("https://cdn.example.com/video.mp4", "mp4"))
    }

    @Test
    fun `html detector rejects html pages saved instead of video or playlists`() {
        assertTrue(HlsEpisodeDownloader.looksLikeHtmlPayload("<!DOCTYPE html><html><body>Cloudflare</body></html>"))
        assertTrue(HlsEpisodeDownloader.looksLikeHtmlPayload("  <html><head></head></html>"))
        assertFalse(HlsEpisodeDownloader.looksLikeHtmlPayload("#EXTM3U\n#EXT-X-VERSION:3"))
        assertFalse(HlsEpisodeDownloader.looksLikeHtmlPayload("WEBVTT\n\n00:00:01.000 --> 00:00:03.000"))
    }

    @Test
    fun `hls master parser preserves separate audio track uri and variant resolution`() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English Dub",LANGUAGE="en",URI="audio_dub/index.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1280x720,AUDIO="audio"
            video_720/index.m3u8
        """.trimIndent()
        val parsed = StreamPlaylistParser.parseHlsMaster("https://cdn.example.com/ep1/master.m3u8", master)
        assertTrue(parsed.isMaster)
        assertEquals(1, parsed.audioTracks.size)
        assertEquals("https://cdn.example.com/ep1/audio_dub/index.m3u8", parsed.audioTracks.first().uri)
        assertEquals("Dub", parsed.audioTracks.first().audioType)
        assertEquals("https://cdn.example.com/ep1/video_720/index.m3u8", parsed.variants.first().streamUrl)
    }

    @Test
    fun `download entity supports paused and failed states with resume metadata`() {
        val paused = DownloadEntity(
            id = "47_ep_1",
            animeId = "47",
            animeTitle = "Witch",
            posterKey = "/p.webp",
            episodeNumber = 1,
            episodeTitle = "Ep 1",
            quality = "1080P",
            sizeMb = 0,
            downloadedAtMillis = 1_000L,
            downloadState = "PAUSED",
            progressPercent = 42,
            preferredServerId = "s1",
            targetHeight = 1080,
            streamUrl = "https://cdn.example.com/master.m3u8",
            referer = "https://zokoanime.video/",
            streamKind = "hls"
        )
        assertEquals("PAUSED", paused.downloadState)
        assertEquals(42, paused.progressPercent)
        assertEquals(1080, paused.targetHeight)
    }

    @Test
    fun `subtitle downloader converts hls m3u8 subtitle playlist to playable local vtt`() = kotlinx.coroutines.runBlocking {
        val tmpDir = java.nio.file.Files.createTempDirectory("sub_dl_test").toFile()
        try {
            val textType = "text/plain".toMediaType()
            val mockClient = okhttp3.OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    val body = when {
                        url.endsWith("/subs.m3u8") -> """
                            #EXTM3U
                            #EXT-X-TARGETDURATION:6
                            #EXTINF:6.0,
                            seg1.vtt
                        """.trimIndent()
                        url.endsWith("/seg1.vtt") -> """
                            WEBVTT

                            00:00:03.000 --> 00:00:06.500
                            Downloaded offline subtitle cue
                        """.trimIndent()
                        else -> ""
                    }
                    val code = if (body.isNotEmpty()) 200 else 404
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code == 200) "OK" else "Not Found")
                        .body(body.toResponseBody(textType))
                        .build()
                }
                .build()

            val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            val downloader = HlsEpisodeDownloader(context, mockClient)
            val saved = downloader.downloadSubtitleAsset(
                rawSubtitleUrl = "https://sub-cdn.test/tracks/subs.m3u8",
                videoReferer = "https://video.test/",
                subtitleReferer = "",
                subtitleHeaders = emptyMap(),
                targetDir = tmpDir,
                languageHint = "English"
            )
            assertTrue(saved != null && saved.exists() && saved.name == "subtitle.vtt")
            val offlineCues = com.example.data.player.VttSubtitleParser.parse(saved!!.readText())
            assertEquals(1, offlineCues.size)
            assertEquals("Downloaded offline subtitle cue", offlineCues.first().text)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `four English download subtitle options get distinct ids and disambiguated labels`() {
        val raw = listOf(
            com.example.data.model.DetectedSubtitleOption(label = "Off", language = "off", url = ""),
            com.example.data.model.DetectedSubtitleOption(label = "English", language = "EN", url = "https://cdn.test/1.vtt", providerId = "zoko"),
            com.example.data.model.DetectedSubtitleOption(label = "English", language = "EN", url = "https://cdn.test/2.vtt", providerId = "zoko"),
            com.example.data.model.DetectedSubtitleOption(label = "English", language = "EN", url = "https://cdn.test/3.vtt", providerId = "anichan"),
            com.example.data.model.DetectedSubtitleOption(label = "English", language = "EN", url = "https://cdn.test/4.vtt", providerId = "anipm")
        )
        val disambiguated = StreamPlaylistParser.disambiguateSubtitleOptions(raw).filterNot { it.language == "off" }
        assertEquals(4, disambiguated.size)
        assertEquals(4, disambiguated.map { it.id }.distinct().size)
        assertEquals(4, disambiguated.map { it.label }.distinct().size)
    }

    @Test
    fun `server reachability filter rejects error HTML and non-M3U8 streams while keeping valid HLS and 416 GET fallback`() = kotlinx.coroutines.runBlocking {
        val textType = "text/plain".toMediaType()
        val mp4Type = "video/mp4".toMediaType()
        val htmlType = "text/html".toMediaType()
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                val hasRange = !req.header("Range").isNullOrBlank()
                val (code, mime, body) = when {
                    url.contains("good_hls") -> Triple(200, textType, "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:5.0,\nseg0.ts")
                    url.contains("range416_hls") -> {
                        if (hasRange) Triple(416, textType, "")
                        else Triple(200, textType, "#EXTM3U\n#EXTINF:6.0,\nseg1.ts")
                    }
                    url.contains("bad_404") -> Triple(404, htmlType, "<html>404 Not Found</html>")
                    url.contains("bad_html_200") -> Triple(200, htmlType, "<!DOCTYPE html><html>Blocked</html>")
                    url.contains("bad_json_hls") -> Triple(200, textType, "{\"error\":\"unavailable\"}")
                    url.contains("good_mp4") -> Triple(206, mp4Type, "\u0000\u0000\u0000 ftypisom")
                    else -> Triple(500, textType, "Internal Server Error")
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody(mime))
                    .build()
            }
            .build()

        val repo = com.example.data.remote.providers.StreamAggregatorRepository(
            okHttpClient = client,
            aniListClient = com.example.data.remote.anilist.AniListGraphQlClient(
                client = client,
                aniZipClient = com.example.data.remote.anilist.AniZipEpisodeClient(client),
                jikanFillerClient = com.example.data.remote.anilist.JikanFillerClient(client)
            )
        )
        val candidates = listOf(
            com.example.data.model.StreamServer(id = "good_hls", name = "Sun", quality = "1080P", audioType = "Sub", latencyMs = 20, kind = "hls", url = "https://cdn.test/good_hls/stream"),
            com.example.data.model.StreamServer(id = "range416_hls", name = "Kiwi", quality = "1080P", audioType = "Sub", latencyMs = 25, kind = "hls", url = "https://cdn.test/range416_hls/master"),
            com.example.data.model.StreamServer(id = "bad_404", name = "Dead404", quality = "1080P", audioType = "Sub", latencyMs = 30, kind = "hls", url = "https://cdn.test/bad_404/m.m3u8"),
            com.example.data.model.StreamServer(id = "bad_html", name = "DeadHtml", quality = "1080P", audioType = "Sub", latencyMs = 35, kind = "hls", url = "https://cdn.test/bad_html_200/m.m3u8"),
            com.example.data.model.StreamServer(id = "bad_json", name = "DeadJson", quality = "1080P", audioType = "Sub", latencyMs = 40, kind = "hls", url = "https://cdn.test/bad_json_hls/m.m3u8"),
            com.example.data.model.StreamServer(id = "good_mp4", name = "Mp4Srv", quality = "1080P", audioType = "Sub", latencyMs = 45, kind = "mp4", url = "https://cdn.test/good_mp4/video.mp4"),
            com.example.data.model.StreamServer(id = "bad_500", name = "Err500", quality = "1080P", audioType = "Sub", latencyMs = 50, kind = "mp4", url = "https://cdn.test/bad_500/video.mp4")
        )
        val filtered = repo.filterWorkingServers(candidates)
        assertEquals(listOf("good_hls", "range416_hls", "good_mp4"), filtered.map { it.id })
    }

    @Test
    fun `probeServerOptions selects matching Sub or Dub server when requestedAudio changes`() = kotlinx.coroutines.runBlocking {
        val textType = "text/plain".toMediaType()
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val body = if (url.contains("dub.m3u8")) {
                    "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720\n720.m3u8"
                } else {
                    "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080\n1080.m3u8"
                }
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(textType))
                    .build()
            }
            .build()

        val servers = listOf(
            com.example.data.model.StreamServer(id = "s1_sub", name = "AniKoto", quality = "1080P", audioType = "Sub", latencyMs = 20, kind = "hls", url = "https://cdn.test/sub.m3u8"),
            com.example.data.model.StreamServer(id = "s1_dub", name = "AniKoto", quality = "720P", audioType = "Dub", latencyMs = 25, kind = "hls", url = "https://cdn.test/dub.m3u8")
        )

        val subOpts = StreamPlaylistParser.probeServerOptions(client, servers, preferredServerId = "", subtitles = emptyList(), requestedAudio = "Sub")
        assertEquals("s1_sub", subOpts.selectedServerId)

        val dubOpts = StreamPlaylistParser.probeServerOptions(client, servers, preferredServerId = "", subtitles = emptyList(), requestedAudio = "Dub")
        assertEquals("s1_dub", dubOpts.selectedServerId)
    }
}
