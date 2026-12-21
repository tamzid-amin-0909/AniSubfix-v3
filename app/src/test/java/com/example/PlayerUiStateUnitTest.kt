package com.example

import com.example.data.local.UserPreferences
import com.example.data.model.AudioType
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.StreamPlaylistParser
import com.example.data.player.VttSubtitleParser
import com.example.ui.viewmodel.ExploreUiState
import com.example.ui.viewmodel.PlayerAudioOption
import com.example.ui.viewmodel.PlayerSubtitleOption
import com.example.ui.viewmodel.PlayerUiState
import com.example.ui.viewmodel.PlayerVideoQualityOption
import com.example.ui.viewmodel.SeekProgressGuard
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerUiStateUnitTest {

    private fun sampleStream(
        durationSeconds: Int = 1478,
        introStart: Int? = 31,
        introEnd: Int? = 111,
        outroStart: Int? = 1376,
        outroEnd: Int? = 1447
    ): EpisodeStreamResponse {
        val servers = listOf(
            StreamServer(id = "anilab-sub", name = "Anilab", quality = "1080P", audioType = "Sub", latencyMs = 25, kind = "hls", url = "https://example.com/master.m3u8"),
            StreamServer(id = "hd1-sub", name = "HD-1", quality = "1080P", audioType = "Sub", latencyMs = 40, kind = "iframe", url = "https://example.com/e2"),
            StreamServer(id = "vid2-sub", name = "Vidstream-2", quality = "1080P", audioType = "Sub", latencyMs = 50, kind = "iframe", url = "https://example.com/e3"),
            StreamServer(id = "vid1-sub", name = "Vidstream-1", quality = "1080P", audioType = "Sub", latencyMs = 60, kind = "iframe", url = "https://example.com/e4"),
            StreamServer(id = "anilab-dub", name = "Anilab", quality = "1080P", audioType = "Dub", latencyMs = 28, kind = "hls", url = "https://example.com/dub.m3u8")
        )
        val subs = listOf(
            SubtitleTrack(language = "English", code = "EN", sampleCue = "Hello!", url = "https://example.com/en.vtt"),
            SubtitleTrack(language = "Off", code = "OFF", sampleCue = "")
        )
        return EpisodeStreamResponse(
            animeId = "one-piece",
            animeTitle = "One Piece",
            posterKey = "one_piece",
            accentColor = "#D9232E",
            episodeNumber = 2008,
            episodeTitle = "Sinister Schemes",
            durationSeconds = durationSeconds,
            servers = servers,
            subtitles = subs,
            prevEpisodeNumber = 2007,
            nextEpisodeNumber = 2009,
            totalAvailableEpisodes = 2009,
            introStartSeconds = introStart,
            introEndSeconds = introEnd,
            outroStartSeconds = outroStart,
            outroEndSeconds = outroEnd
        )
    }

    @Test
    fun `server slot assignment keeps generic S1 S2 labels and full server pools`() {
        val stream = sampleStream()
        val hd1 = stream.servers.first { it.id == "hd1-sub" }
        val vid1 = stream.servers.first { it.id == "vid1-sub" }
        val expectedFullPool = listOf("anilab-sub", "hd1-sub", "vid2-sub", "vid1-sub")

        val initial = PlayerUiState(
            stream = stream,
            selectedAudio = AudioType.SUB,
            selectedServer = stream.servers.first()
        )
        assertEquals(expectedFullPool, initial.serversForSlot1().map { it.id })
        assertEquals(expectedFullPool, initial.serversForSlot2().map { it.id })
        assertEquals("anilab-sub", initial.serverForSlot1()?.id)
        assertEquals("hd1-sub", initial.serverForSlot2()?.id)
        assertEquals(1, initial.activeServerSlotIndex)
        assertEquals("Server S1", initial.activeServerPillLabel)

        val slot1Reassigned = initial.copy(
            selectedServer = hd1,
            activeServerSlot = 1,
            slot1ServerOverride = mapOf(AudioType.SUB to hd1)
        )
        assertEquals("hd1-sub", slot1Reassigned.serverForSlot1()?.id)
        assertEquals("hd1-sub", slot1Reassigned.serverForSlot2()?.id)
        assertEquals(1, slot1Reassigned.activeServerSlotIndex)
        assertEquals("Server S1", slot1Reassigned.activeServerPillLabel)

        val slot2Active = slot1Reassigned.copy(
            selectedServer = vid1,
            activeServerSlot = 2,
            slot2ServerOverride = mapOf(AudioType.SUB to vid1)
        )
        assertEquals("vid1-sub", slot2Active.serverForSlot2()?.id)
        assertEquals(2, slot2Active.activeServerSlotIndex)
        assertEquals("Server S2", slot2Active.activeServerPillLabel)
    }

    @Test
    fun `audio subtitle and quality options merge server and discovered stream tracks`() {
        val stream = sampleStream()
        val state = PlayerUiState(
            stream = stream,
            selectedAudio = AudioType.SUB,
            discoveredQualities = listOf(
                PlayerVideoQualityOption("AUTO", "AUTO", 0),
                PlayerVideoQualityOption("H_1080", "1080P", 1080),
                PlayerVideoQualityOption("H_720", "720P", 720)
            ),
            discoveredAudioTracks = listOf(
                PlayerAudioOption("EMB_AUD_0_0", "Japanese", "JA • Stereo", isServerTrack = false)
            ),
            discoveredSubtitleTracks = listOf(
                PlayerSubtitleOption("EMB_SUB_1_0", "English", "EN", isEmbeddedTrack = true),
                PlayerSubtitleOption("EMB_SUB_1_1", "Spanish", "ES", isEmbeddedTrack = true)
            )
        )

        assertEquals(listOf("AUTO", "1080P", "720P"), state.availableQualityOptions.map { it.label })
        assertTrue(state.availableAudioOptions.any { it.id == "SERVER_SUB" && it.isSelected })
        assertTrue(state.availableAudioOptions.any { it.id == "SERVER_DUB" })
        assertTrue(state.availableAudioOptions.any { it.id == "EMB_AUD_0_0" })

        val subLabelsFiltered = state.availableSubtitleOptions.map { it.label }
        assertEquals(listOf("English", "Off"), subLabelsFiltered)

        val allSubLabels = state.copy(
            subtitlePrefs = UserPreferences(onlyEnglishAndJapaneseSubs = false)
        ).availableSubtitleOptions.map { it.label }
        assertEquals(listOf("English", "Spanish", "Off"), allSubLabels)
    }

    @Test
    fun `long video with null skip timestamps hides outro and honors custom fallback or override`() {
        val movieStream = sampleStream(
            durationSeconds = 5400,
            introStart = null,
            introEnd = null,
            outroStart = null,
            outroEnd = null
        )
        val defaultState = PlayerUiState(stream = movieStream)
        assertNull(defaultState.effectiveIntroRange(5400))
        assertNull(defaultState.effectiveOutroRange(5400))

        val fallbackState = defaultState.copy(
            subtitlePrefs = UserPreferences(
                customSkipIntroEnabled = true,
                customSkipIntroSeconds = 90,
                customSkipOutroEnabled = true,
                customSkipOutroSeconds = 120,
                overrideServerSkip = false
            )
        )
        assertEquals(0..90, fallbackState.effectiveIntroRange(5400))
        assertEquals(5280..5400, fallbackState.effectiveOutroRange(5400))

        // When server skip IS provided and override is OFF, server timestamps win
        val serverWinsState = PlayerUiState(
            stream = sampleStream(),
            subtitlePrefs = UserPreferences(
                customSkipIntroEnabled = true,
                customSkipIntroSeconds = 95,
                overrideServerSkip = false
            )
        )
        assertEquals(31..111, serverWinsState.effectiveIntroRange(1478))

        // When override is ON, custom skip replaces server timestamps
        val customOverrideState = serverWinsState.copy(
            subtitlePrefs = serverWinsState.subtitlePrefs.copy(overrideServerSkip = true)
        )
        assertEquals(0..95, customOverrideState.effectiveIntroRange(1478))
    }

    @Test
    fun `vtt subtitle parser extracts cues and shifts lookup by subtitle delay`() {
        val vtt = """
            WEBVTT

            00:00:05.000 --> 00:00:08.500
            <i>First</i> line

            00:00:10.000 --> 00:00:12.000
            Second line
        """.trimIndent()
        val cues = VttSubtitleParser.parse(vtt)
        assertEquals(2, cues.size)
        assertEquals("First line", cues[0].text)

        assertEquals("First line", VttSubtitleParser.findActiveCueText(cues, 6000L, 0f))
        // +2.0s delay shifts 6.0s playback lookup to 4.0s cue time -> before cue start (null)
        assertNull(VttSubtitleParser.findActiveCueText(cues, 6000L, 2.0f))
        // +2.0s delay at 9.5s playback looks at 7.5s cue time -> still inside First line
        assertEquals("First line", VttSubtitleParser.findActiveCueText(cues, 9500L, 2.0f))
    }

    @Test
    fun `hls master playlist parser detects variants audio and subtitles`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Japanese",LANGUAGE="ja",URI="audio/ja.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",URI="audio/en.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",URI="subs/en.vtt"
            #EXT-X-STREAM-INF:BANDWIDTH=5300000,RESOLUTION=1920x1080
            1080/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            720/index.m3u8
        """.trimIndent()
        val parsed = StreamPlaylistParser.parseHlsMaster("https://cdn.example.com/v/master.m3u8", m3u8)
        assertTrue(parsed.isMaster)
        assertEquals(listOf("1080P", "720P"), parsed.variants.map { it.label })
        assertEquals("https://cdn.example.com/v/1080/index.m3u8", parsed.variants.first().streamUrl)
        assertEquals(listOf("Sub", "Dub"), parsed.audioTracks.map { it.audioType })
        assertEquals("English", parsed.subtitleTracks.first().label)
    }

    @Test
    fun `offline downloaded server takes priority over remote streams`() {
        val base = sampleStream()
        val offline = StreamServer(
            id = "offline_op_2008",
            name = "Downloaded (Sub)",
            quality = "1080P",
            audioType = "Sub",
            latencyMs = 0,
            kind = "hls",
            url = "file:///data/user/0/com.example/files/downloads/one-piece_ep_2008/local.m3u8"
        )
        val merged = base.copy(
            servers = listOf(offline) + base.servers,
            downloadedEpisodeNumbers = setOf(2007, 2008),
            isFromDownloads = true
        )
        val uiState = PlayerUiState(
            stream = merged,
            selectedServer = null
        )
        assertEquals(offline.url, uiState.effectiveStreamUrl)
        assertTrue(2008 in merged.downloadedEpisodeNumbers)
        assertTrue(merged.isFromDownloads)
    }

    @Test
    fun `seek progress guard ignores stale pre-seek ticks and accumulates rapid double taps`() {
        var fakeNowMs = 1_000L
        val guard = SeekProgressGuard(nowProvider = { fakeNowMs }, guardWindowMs = 1_500L)

        // First +10s seek from 40s -> 50s
        val firstTarget = guard.nextBasePosition(40) + 10
        guard.onSeekDispatched(firstTarget)
        assertEquals(50, firstTarget)

        // ExoPlayer still reports stale 40s or keyframe-snapped 46s -> rejected within guard window
        fakeNowMs = 1_200L
        assertFalse(guard.shouldAcceptPolledPosition(40))
        assertFalse(guard.shouldAcceptPolledPosition(46))

        // Rapid second +10s double tap accumulates cleanly from pending 50 -> 60 (even while UI didn't revert)
        val secondTarget = guard.nextBasePosition(40) + 10
        guard.onSeekDispatched(secondTarget)
        assertEquals(60, secondTarget)

        // Settled ExoPlayer tick near 60s is accepted and clears guard
        fakeNowMs = 1_550L
        assertTrue(guard.shouldAcceptPolledPosition(60))
        assertNull(guard.pendingTargetSec)
    }

    @Test
    fun `search grid defaults to 2 columns and supports 3-column toggle`() {
        val defaultPrefs = UserPreferences()
        assertFalse(defaultPrefs.searchThreeColumnGrid)

        val defaultExplore = ExploreUiState()
        assertFalse(defaultExplore.searchThreeColumnGrid)

        val threeColExplore = ExploreUiState(searchThreeColumnGrid = true)
        assertTrue(threeColExplore.searchThreeColumnGrid)
    }

    @Test
    fun `duplicate subtitle languages get unique ids and disambiguated labels`() {
        val base = sampleStream()
        val multiSubsStream = base.copy(
            subtitles = listOf(
                SubtitleTrack(language = "English", code = "EN", sampleCue = "", url = "https://cdn1.test/en.vtt"),
                SubtitleTrack(language = "English", code = "EN", sampleCue = "", url = "https://cdn2.test/en.vtt"),
                SubtitleTrack(language = "Off", code = "OFF", sampleCue = "")
            )
        )
        val state = PlayerUiState(stream = multiSubsStream)
        val options = state.availableSubtitleOptions
        assertEquals(listOf("English", "English (2)", "Off"), options.map { it.label })
        assertEquals(3, options.map { it.id }.distinct().size)
    }

    @Test
    fun `subtitle parser supports two-digit vtt decimals and ass dialogue tags`() {
        val vttShort = """
            WEBVTT

            00:01.50 --> 00:03.25
            Short timestamp cue
        """.trimIndent()
        val vttCues = VttSubtitleParser.parse(vttShort)
        assertEquals(1, vttCues.size)
        assertEquals(1500L, vttCues[0].startMs)
        assertEquals(3250L, vttCues[0].endMs)
        assertEquals("Short timestamp cue", vttCues[0].text)

        val ass = """
            [Script Info]
            Title: Test
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:04.10,0:00:07.85,Default,,0,0,0,,{\pos(320,240)}Line one\NLine two
        """.trimIndent()
        val assCues = VttSubtitleParser.parse(ass)
        assertEquals(1, assCues.size)
        assertEquals(4100L, assCues[0].startMs)
        assertEquals(7850L, assCues[0].endMs)
        assertEquals("Line one\nLine two", assCues[0].text)
    }

    @Test
    fun `vtt parser normalizes protocol relative urls and extracts hls subtitle playlist segments`() {
        assertEquals(
            "https://cdn.example.com/sub/en.vtt",
            VttSubtitleParser.normalizeSubtitleUrl("//cdn.example.com/sub/en.vtt")
        )
        val subM3u8 = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            seg_001.vtt
            #EXTINF:6.0,
            /subs/seg_002.vtt
        """.trimIndent()
        val segments = VttSubtitleParser.parseHlsSubtitlePlaylistSegmentUrls(
            playlistUrl = "https://cdn.example.com/tracks/en/index.m3u8",
            m3u8Body = subM3u8
        )
        assertEquals(
            listOf(
                "https://cdn.example.com/tracks/en/seg_001.vtt",
                "https://cdn.example.com/subs/seg_002.vtt"
            ),
            segments
        )
    }

    @Test
    fun `subtitle fetchAndParse falls back when foreign origin causes 403 and parses m3u8 subtitle playlist`() = kotlinx.coroutines.runBlocking {
        val textMediaType = "text/plain".toMediaType()
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val referer = req.header("Referer").orEmpty()
                val (code, body) = when (path) {
                    "/sub/en.vtt" -> {
                        if (referer.contains("video-host.test")) {
                            403 to "Forbidden"
                        } else {
                            200 to """
                                WEBVTT

                                00:00:01.000 --> 00:00:04.000
                                Working subtitle cue!
                            """.trimIndent()
                        }
                    }
                    "/sub/playlist.m3u8" -> 200 to """
                        #EXTM3U
                        #EXTINF:5.0,
                        part1.vtt
                    """.trimIndent()
                    "/sub/part1.vtt" -> 200 to """
                        WEBVTT

                        00:00:02.000 --> 00:00:05.000
                        Playlist cue works!
                    """.trimIndent()
                    else -> 404 to "Not found"
                }
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .body(body.toResponseBody(textMediaType))
                    .build()
            }
            .build()

        val cues = VttSubtitleParser.fetchAndParse(
            client = client,
            url = "https://sub-cdn.test/sub/en.vtt",
            referer = "https://video-host.test/embed/1",
            headers = mapOf("Referer" to "https://video-host.test/", "Origin" to "https://video-host.test")
        )
        assertEquals(1, cues.size)
        assertEquals("Working subtitle cue!", cues[0].text)

        val playlistCues = VttSubtitleParser.fetchAndParse(
            client = client,
            url = "https://sub-cdn.test/sub/playlist.m3u8"
        )
        assertEquals(1, playlistCues.size)
        assertEquals("Playlist cue works!", playlistCues[0].text)
    }

    @Test
    fun `effectiveSubtitleHeaders isolates cross-provider tracks and keeps own headers`() {
        val activeServer = StreamServer(
            id = "miruro_kiwi_sub",
            name = "Kiwi",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 45,
            kind = "hls",
            url = "https://kiwi-video.test/ep1.m3u8",
            referer = "https://kiwi-embed.test/",
            providerId = "kiwi",
            audioCode = "sub"
        )
        val crossProviderSub = SubtitleTrack(
            language = "English",
            code = "EN",
            sampleCue = "",
            url = "https://other-sub.test/en.vtt",
            providerId = "zoro",
            referer = "https://zoro-host.test/",
            headers = mapOf("Referer" to "https://zoro-host.test/")
        )
        val bareCrossProviderSub = SubtitleTrack(
            language = "English",
            code = "EN",
            sampleCue = "",
            url = "https://public-sub.test/en.vtt",
            providerId = "allanime"
        )
        val stream = sampleStream().copy(
            servers = listOf(activeServer),
            subtitles = listOf(crossProviderSub, bareCrossProviderSub)
        )

        val ownHeaderState = PlayerUiState(
            stream = stream,
            selectedServer = activeServer,
            selectedSubtitle = crossProviderSub
        )
        assertEquals("https://zoro-host.test/", ownHeaderState.effectiveSubtitleReferer)
        assertEquals("https://zoro-host.test/", ownHeaderState.effectiveSubtitleHeaders["Referer"])
        assertEquals("https://zoro-host.test", ownHeaderState.effectiveSubtitleHeaders["Origin"])

        val bareCrossState = PlayerUiState(
            stream = stream,
            selectedServer = activeServer,
            selectedSubtitle = bareCrossProviderSub
        )
        assertEquals("", bareCrossState.effectiveSubtitleReferer)
        assertTrue(bareCrossState.effectiveSubtitleHeaders.isEmpty())
    }

    @Test
    fun `hls subtitle playlist fetches beyond 120 segments and resolves overlapping cues`() = kotlinx.coroutines.runBlocking {
        val segLines = (1..150).joinToString("\n") { idx -> "#EXTINF:6.0,\nseg_$idx.vtt" }
        val playlistBody = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n$segLines"
        val segments = VttSubtitleParser.parseHlsSubtitlePlaylistSegmentUrls(
            playlistUrl = "https://subs.test/hls/index.m3u8",
            m3u8Body = playlistBody
        )
        assertEquals(150, segments.size)

        val overlapVtt = """
            WEBVTT

            00:00:05.000 --> 00:01:00.000
            Persistent sign
            
            00:00:10.000 --> 00:00:14.000
            Spoken line
        """.trimIndent()
        val cues = VttSubtitleParser.parse(overlapVtt)
        val combined = VttSubtitleParser.findActiveCueText(cues, 12_000L, 0f).orEmpty()
        assertTrue(combined.contains("Persistent sign"))
        assertTrue(combined.contains("Spoken line"))
    }

    @Test
    fun `hasDubOnServer reflects whether current episode servers include dub`() {
        val withDub = sampleStream()
        assertTrue(PlayerUiState(stream = withDub).hasDubOnServer)

        val subOnly = withDub.copy(
            servers = withDub.servers.filterNot { it.audioType.equals("Dub", ignoreCase = true) }
        )
        assertFalse(PlayerUiState(stream = subOnly).hasDubOnServer)
    }

    @Test
    fun `one hour video outro ignores stale 24m timestamp and waits for real player duration`() {
        val stale24mOutroOnOneHour = sampleStream(
            durationSeconds = 3600,
            outroStart = 1320,
            outroEnd = 1440
        )
        val awaitingRealDur = PlayerUiState(
            stream = stale24mOutroOnOneHour.copy(durationSeconds = 1440, outroStartSeconds = null, outroEndSeconds = null),
            realPlayerDurationSeconds = 0,
            awaitRealDurationForOutro = true,
            subtitlePrefs = UserPreferences(customSkipOutroEnabled = true, customSkipOutroSeconds = 90)
        )
        assertNull(awaitingRealDur.effectiveOutroRange())

        val realOneHourState = PlayerUiState(
            stream = stale24mOutroOnOneHour,
            realPlayerDurationSeconds = 3600,
            awaitRealDurationForOutro = false,
            subtitlePrefs = UserPreferences(customSkipOutroEnabled = true, customSkipOutroSeconds = 90, overrideServerSkip = false)
        )
        assertEquals(3510..3600, realOneHourState.effectiveOutroRange())
    }

    @Test
    fun `offline file subtitles are preserved even when onlyEnglishAndJapaneseSubs is enabled`() {
        val offlineTrack = SubtitleTrack(
            language = "Spanish",
            code = "OFFLINE_SUB",
            sampleCue = "",
            url = "file:///data/user/0/com.anilab.pro/files/downloads/ep1/subtitle.vtt"
        )
        val remoteForeign = SubtitleTrack(
            language = "French",
            code = "FR",
            sampleCue = "",
            url = "https://cdn.example.com/fr.vtt"
        )
        val filtered = VttSubtitleParser.filterSubtitlesForMenu(listOf(offlineTrack, remoteForeign), onlyEnJa = true)
        assertEquals(listOf(offlineTrack), filtered)
    }

    @Test
    fun `outro appearing before or overlapping intro is suppressed`() {
        val badOutroBeforeIntro = sampleStream(
            durationSeconds = 1440,
            introStart = 90,
            introEnd = 180,
            outroStart = 15,
            outroEnd = 75
        )
        val stateBefore = PlayerUiState(stream = badOutroBeforeIntro, skipIntroEnabled = true)
        assertEquals(90..180, stateBefore.effectiveIntroRange())
        assertNull(stateBefore.effectiveOutroRange())

        val badOutroOverlapsIntro = sampleStream(
            durationSeconds = 1440,
            introStart = 90,
            introEnd = 180,
            outroStart = 160,
            outroEnd = 220
        )
        val stateOverlap = PlayerUiState(stream = badOutroOverlapsIntro, skipIntroEnabled = true)
        assertEquals(90..180, stateOverlap.effectiveIntroRange())
        assertNull(stateOverlap.effectiveOutroRange())

        val normalOutro = sampleStream(
            durationSeconds = 1440,
            introStart = 90,
            introEnd = 180,
            outroStart = 1320,
            outroEnd = 1440
        )
        assertEquals(1320..1440, PlayerUiState(stream = normalOutro, skipIntroEnabled = true).effectiveOutroRange())
    }

    @Test
    fun `subtitle validator majority voting keeps shifted en and japanese tracks while rejecting watermark bogus track`() {
        val en1 = com.example.data.player.ParsedSubtitleSample(
            normalizedUrl = "https://sub.test/en1.vtt",
            cues = listOf(
                com.example.data.player.VttCue(20_000L, 24_000L, "Hello there"),
                com.example.data.player.VttCue(60_000L, 64_000L, "Let's go"),
                com.example.data.player.VttCue(120_000L, 125_000L, "Watch out!"),
                com.example.data.player.VttCue(180_000L, 184_000L, "We made it"),
                com.example.data.player.VttCue(240_000L, 244_000L, "See you tomorrow")
            ),
            isPartialPreview = false,
            coveredEndMs = 244_000L
        )
        val enDelayed4s = com.example.data.player.ParsedSubtitleSample(
            normalizedUrl = "https://sub.test/en_late.vtt",
            cues = en1.cues.map { it.copy(startMs = it.startMs + 4_000L, endMs = it.endMs + 4_000L) },
            isPartialPreview = false,
            coveredEndMs = 248_000L
        )
        val japaneseSub = com.example.data.player.ParsedSubtitleSample(
            normalizedUrl = "https://sub.test/ja.vtt",
            cues = listOf(
                com.example.data.player.VttCue(21_000L, 24_500L, "こんにちは"),
                com.example.data.player.VttCue(61_000L, 64_500L, "行こう"),
                com.example.data.player.VttCue(121_000L, 125_000L, "気をつけて！"),
                com.example.data.player.VttCue(181_000L, 184_500L, "やったね"),
                com.example.data.player.VttCue(241_000L, 244_000L, "また明日")
            ),
            isPartialPreview = false,
            coveredEndMs = 244_000L
        )
        val bogusWatermarkTrack = com.example.data.player.ParsedSubtitleSample(
            normalizedUrl = "https://sub.test/bogus.vtt",
            cues = listOf(
                com.example.data.player.VttCue(1_000L, 4_000L, "Encoded by BadBot"),
                com.example.data.player.VttCue(400_000L, 405_000L, "Out of place cue")
            ),
            isPartialPreview = false,
            coveredEndMs = 405_000L
        )

        val kept = com.example.data.player.SubtitleValidator.voteWorkingTracksByMajority(
            listOf(en1, enDelayed4s, japaneseSub, bogusWatermarkTrack)
        )
        assertTrue("https://sub.test/en1.vtt" in kept)
        assertTrue("https://sub.test/en_late.vtt" in kept)
        assertTrue("https://sub.test/ja.vtt" in kept)
        assertFalse("https://sub.test/bogus.vtt" in kept)
    }

    @Test
    fun `subtitle validator skips non en-ja tracks when onlyEnJa is true and runs in batches of 4`() = kotlinx.coroutines.runBlocking {
        com.example.data.player.SubtitleValidator.clearCacheForTesting()
        val tracks = listOf(
            SubtitleTrack("Spanish", "ES", "", "https://sub.test/es.vtt"),
            SubtitleTrack("English", "EN", "", "https://sub.test/en1.vtt"),
            SubtitleTrack("English", "EN", "", "https://sub.test/en2.vtt"),
            SubtitleTrack("English", "EN", "", "https://sub.test/en_dead.vtt"),
            SubtitleTrack("Japanese", "JA", "", "https://sub.test/ja1.vtt"),
            SubtitleTrack("English", "EN", "", "https://sub.test/en3.vtt")
        )
        val prioritized = com.example.data.player.SubtitleValidator.prioritizeCandidates(tracks, onlyEnJa = true)
        assertFalse(prioritized.any { it.normalizedUrl.endsWith("/es.vtt") })
        assertEquals(5, prioritized.size)

        val requestedUrls = java.util.Collections.synchronizedList(mutableListOf<String>())
        val textType = "text/plain".toMediaType()
        val validBody = """
            WEBVTT

            00:00:20.000 --> 00:00:24.000
            Line 1

            00:01:00.000 --> 00:01:04.000
            Line 2

            00:02:00.000 --> 00:02:04.000
            Line 3

            00:03:00.000 --> 00:03:04.000
            Line 4
        """.trimIndent()
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                requestedUrls += url
                val isDead = url.endsWith("/en_dead.vtt")
                val code = if (isDead) 404 else 200
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (isDead) "Not Found" else "OK")
                    .body((if (isDead) "<html>404</html>" else validBody).toResponseBody(textType))
                    .build()
            }
            .build()

        val updates = mutableListOf<com.example.data.player.SubtitleBatchValidationUpdate>()
        com.example.data.player.SubtitleValidator.validateInBatchesOfFour(client, prioritized, batchSize = 4) { upd ->
            updates += upd
        }

        assertEquals(2, updates.size)
        assertFalse(updates[0].isComplete)
        assertTrue(updates[1].isComplete)
        assertFalse(requestedUrls.any { it.endsWith("/es.vtt") })
        assertTrue("https://sub.test/en_dead.vtt" in updates.last().rejectedUrls)
        assertTrue("https://sub.test/en1.vtt" in updates.last().verifiedUrls)
        assertTrue("https://sub.test/en3.vtt" in updates.last().verifiedUrls)
    }

    @Test
    fun `explicit Sun server selection is not hijacked by progressive AniKoto update`() {
        val anikotoSub = StreamServer(
            id = "anikoto_sub",
            name = "AniKoto",
            quality = "1080P",
            audioType = "Sub",
            latencyMs = 20,
            kind = "hls",
            url = "https://cdn.anikoto.test/master.m3u8",
            providerId = "anikoto"
        )
        val sunOnDemand = StreamServer(
            id = "ondemand_sun_sub",
            name = "Sun",
            quality = "On-Demand",
            audioType = "Sub",
            latencyMs = 80,
            kind = "ondemand",
            url = "",
            providerId = "sun"
        )
        val initialStream = sampleStream().copy(
            servers = listOf(anikotoSub, sunOnDemand),
            isResolutionComplete = false
        )
        val userPickedSunState = PlayerUiState(
            stream = initialStream,
            selectedAudio = AudioType.SUB,
            selectedServer = sunOnDemand,
            slot2ServerOverride = mapOf(AudioType.SUB to sunOnDemand),
            userExplicitlySelectedServer = true
        )

        // Progressive update with new AniKoto servers only -> must NOT hijack user's Sun selection
        val progressiveWithoutSun = initialStream.copy(
            servers = listOf(
                anikotoSub,
                StreamServer(id = "hianime_sub", name = "HiAnime", quality = "1080P", audioType = "Sub", latencyMs = 30, kind = "hls", url = "https://hi.test/m.m3u8", providerId = "hianime")
            )
        )
        val (afterOtherUpdate, changed1) = userPickedSunState.applyProgressiveStreamUpdate(progressiveWithoutSun)
        assertFalse(changed1)
        assertEquals("ondemand_sun_sub", afterOtherUpdate.selectedServer?.id)

        // Progressive update that resolves Sun direct URL -> upgrades to miruro_sun_sub_00 cleanly
        val sunResolved = StreamServer(
            id = "miruro_sun_sub_00",
            name = "Sun",
            quality = "1080P",
            audioType = "Sub",
            latencyMs = 35,
            kind = "hls",
            url = "https://sun.miruro.test/stream/index",
            providerId = "sun"
        )
        val (afterSunResolved, changed2) = afterOtherUpdate.applyProgressiveStreamUpdate(
            initialStream.copy(servers = listOf(anikotoSub, sunResolved), isResolutionComplete = true)
        )
        assertTrue(changed2)
        assertEquals("miruro_sun_sub_00", afterSunResolved.selectedServer?.id)
        assertFalse(afterSunResolved.stream?.servers.orEmpty().any { it.id == "ondemand_sun_sub" })
        val expectedSlot = if (afterSunResolved.serversForSlot2().any { it.id == "miruro_sun_sub_00" }) 2 else 1
        assertEquals(expectedSlot, afterSunResolved.activeServerSlotIndex)
        if (expectedSlot == 2) {
            assertEquals("miruro_sun_sub_00", afterSunResolved.serverForSlot2()?.id)
        } else {
            assertEquals("miruro_sun_sub_00", afterSunResolved.serverForSlot1()?.id)
        }
    }

    @Test
    fun `withSlotOverrideSynced clears failed Sun server and updates active slot to fallback`() {
        val anikotoSub = StreamServer(id = "anikoto_sub", name = "AniKoto", quality = "1080P", audioType = "Sub", latencyMs = 20, kind = "hls", url = "https://a.test/m.m3u8", providerId = "anikoto")
        val sunSub = StreamServer(id = "miruro_sun_sub_00", name = "Sun", quality = "1080P", audioType = "Sub", latencyMs = 35, kind = "hls", url = "https://s.test/m.m3u8", providerId = "sun")
        val stream = sampleStream().copy(servers = listOf(anikotoSub, sunSub))
        val stateWithSun = PlayerUiState(
            stream = stream,
            selectedAudio = AudioType.SUB,
            selectedServer = sunSub,
            slot2ServerOverride = mapOf(AudioType.SUB to sunSub),
            userExplicitlySelectedServer = true
        )

        val prunedStream = stream.copy(servers = listOf(anikotoSub))
        val syncedFallback = stateWithSun.withSlotOverrideSynced(
            streamToCheck = prunedStream,
            target = anikotoSub,
            audio = AudioType.SUB,
            clearServer = sunSub
        ).copy(
            stream = prunedStream,
            selectedServer = anikotoSub
        )

        assertNotEquals(sunSub.id, syncedFallback.slot2ServerOverride[AudioType.SUB]?.id)
        assertEquals("anikoto_sub", syncedFallback.slot2ServerOverride[AudioType.SUB]?.id)
        assertEquals("anikoto_sub", syncedFallback.serverForSlot2()?.id)
        assertEquals(2, syncedFallback.activeServerSlotIndex)
    }
}
