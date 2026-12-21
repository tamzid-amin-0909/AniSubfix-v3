package com.example

import com.example.data.local.PosterQualityPreset
import com.example.data.local.RelatedLayoutMode
import com.example.data.local.UserPreferences
import com.example.data.model.AudioType
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.VttSubtitleParser
import com.example.data.remote.anilist.MalApiClient
import com.example.ui.viewmodel.PlayerUiState
import com.example.ui.viewmodel.buildServerSubtitleOptionId
import com.example.util.AniLabPerfConfig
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SubtitleAndMalCatalogUnitTest {

    @Test
    fun `vtt parser handles STYLE REGION NOTE blocks and spaces in urls`() {
        assertEquals(
            "https://cdn.example.com/sub/English%20Dub%20CC.vtt",
            VttSubtitleParser.normalizeSubtitleUrl("https://cdn.example.com/sub/English Dub CC.vtt")
        )

        val complexVtt = """
            WEBVTT

            STYLE
            ::cue {
              color: lime;
            }

            REGION
            id:top
            width:50%

            NOTE This comment block ends cleanly at the blank line

            1
            00:00:02.000 --> 00:00:04.500 align:center
            First spoken subtitle

            00:00:06.000 --> 00:00:09.000
            Second spoken subtitle
        """.trimIndent()

        val cues = VttSubtitleParser.parse(complexVtt)
        assertEquals(2, cues.size)
        assertEquals(2000L, cues[0].startMs)
        assertEquals("First spoken subtitle", cues[0].text)
        assertEquals("Second spoken subtitle", cues[1].text)
    }

    @Test
    fun `vtt parser decodes utf16 and windows1252 bytes and rebases hls x-timestamp-map`() = runBlocking {
        val utf16VttText = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nUTF-16 line\n"
        val utf16Payload = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            utf16VttText.toByteArray(StandardCharsets.UTF_16LE)

        val win1252Text = "WEBVTT\n\n00:00:01.000 --> 00:00:02.500\nCafé — 1252\n"
        val win1252Payload = win1252Text.toByteArray(Charset.forName("windows-1252"))

        val hlsSegment1 = """
            WEBVTT
            X-TIMESTAMP-MAP=MPEGTS:900000,LOCAL:00:00:00.000

            00:00:02.000 --> 00:00:05.000
            Segment 1 cue
        """.trimIndent()

        val hlsSegment2 = """
            WEBVTT
            X-TIMESTAMP-MAP=MPEGTS:1800000,LOCAL:00:00:00.000

            00:00:02.000 --> 00:00:05.000
            Segment 2 rebased cue
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body = when (req.url.encodedPath) {
                    "/utf16.vtt" -> utf16Payload.toResponseBody("text/vtt".toMediaType())
                    "/win1252.vtt" -> win1252Payload.toResponseBody("text/vtt".toMediaType())
                    "/sub.m3u8" -> """
                        #EXTM3U
                        #EXTINF:10.0,
                        seg1.vtt
                        #EXTINF:10.0,
                        seg2.vtt
                    """.trimIndent().toResponseBody("application/x-mpegURL".toMediaType())
                    "/seg1.vtt" -> hlsSegment1.toResponseBody("text/vtt".toMediaType())
                    "/seg2.vtt" -> hlsSegment2.toResponseBody("text/vtt".toMediaType())
                    else -> "Not Found".toResponseBody("text/plain".toMediaType())
                }
                val code = if (req.url.encodedPath in setOf("/utf16.vtt", "/win1252.vtt", "/sub.m3u8", "/seg1.vtt", "/seg2.vtt")) 200 else 404
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .body(body)
                    .build()
            }
            .build()

        val utf16Cues = VttSubtitleParser.fetchAndParse(client, "https://subs.test/utf16.vtt")
        assertEquals(1, utf16Cues.size)
        assertEquals("UTF-16 line", utf16Cues[0].text)

        val win1252Cues = VttSubtitleParser.fetchAndParse(client, "https://subs.test/win1252.vtt")
        assertEquals(1, win1252Cues.size)
        assertEquals("Café — 1252", win1252Cues[0].text)

        val hlsCues = VttSubtitleParser.fetchAndParse(client, "https://subs.test/sub.m3u8")
        assertEquals(2, hlsCues.size)
        assertEquals(2_000L, hlsCues[0].startMs)
        assertEquals(5_000L, hlsCues[0].endMs)
        assertEquals("Segment 1 cue", hlsCues[0].text)
        // seg2 MPEGTS:1800000 - seg1 MPEGTS:900000 = 10s delta + 2s local = 12_000ms start
        assertEquals(12_000L, hlsCues[1].startMs)
        assertEquals(15_000L, hlsCues[1].endMs)
        assertEquals("Segment 2 rebased cue", hlsCues[1].text)
    }

    @Test
    fun `player ui state uses plain Dub label and deterministic distinct subtitle ids`() {
        assertEquals("Dub", AudioType.DUB.label)

        val t1 = SubtitleTrack(language = "English", code = "en", sampleCue = "", url = "https://a.test/en.vtt", providerId = "miruro")
        val t2 = SubtitleTrack(language = "English", code = "en", sampleCue = "", url = "https://b.test/en.vtt", providerId = "kiwi")
        assertNotEquals(buildServerSubtitleOptionId(t1), buildServerSubtitleOptionId(t2))

        val stream = EpisodeStreamResponse(
            animeId = "mal_21",
            animeTitle = "One Piece",
            posterKey = "",
            accentColor = "#D9232E",
            episodeNumber = 1,
            episodeTitle = "Ep 1",
            durationSeconds = 1440,
            servers = listOf(
                StreamServer(id = "s1", name = "S1", quality = "1080P", audioType = "Sub", latencyMs = 20, kind = "hls", url = "https://a.test/v.m3u8"),
                StreamServer(id = "s2", name = "S2", quality = "1080P", audioType = "Dub", latencyMs = 25, kind = "hls", url = "https://a.test/dub.m3u8")
            ),
            subtitles = listOf(t1, t2),
            prevEpisodeNumber = null,
            nextEpisodeNumber = 2,
            totalAvailableEpisodes = 12
        )
        val uiState = PlayerUiState(stream = stream, selectedAudio = AudioType.DUB)
        assertEquals(listOf("Sub (Japanese)", "Dub"), uiState.availableAudioOptions.map { it.label })
        assertEquals(3, uiState.availableSubtitleOptions.map { it.id }.distinct().size)
        assertEquals(3, uiState.availableSubtitleOptions.map { it.label }.distinct().size)
        assertEquals("Off", uiState.availableSubtitleOptions.last().label)
    }

    @Test
    fun `preferences defaults include Original image preset, Dub language, and Slider layout`() {
        val defaults = UserPreferences()
        assertEquals("English", defaults.preferredDubLanguage)
        assertEquals(RelatedLayoutMode.SLIDER, defaults.relatedLayoutMode)

        AniLabPerfConfig.update(defaults.copy(posterQualityPreset = PosterQualityPreset.SHARP))
        assertFalse(AniLabPerfConfig.isOriginalPosterQuality())

        AniLabPerfConfig.update(defaults.copy(posterQualityPreset = PosterQualityPreset.ORIGINAL))
        assertTrue(AniLabPerfConfig.isOriginalPosterQuality())
    }

    @Test
    fun `mal home feed populates swapped category order and hero from new releases`() = runBlocking {
        val jsonType = "application/json".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val rType = req.url.queryParameter("ranking_type").orEmpty()
                val body = when {
                    path.endsWith("/anime/ranking") -> {
                        val baseId = when (rType) {
                            "tv" -> 100
                            "airing" -> 200
                            "favorite" -> 300
                            "bypopularity" -> 400
                            "all" -> 500
                            "upcoming" -> 600
                            "movie" -> 700
                            "ova" -> 800
                            else -> 900
                        }
                        val nodes = (1..8).joinToString(",") { idx ->
                            val id = baseId + idx
                            """{"node":{"id":$id,"title":"${rType.uppercase()} $idx","mean":8.5,"media_type":"tv","num_episodes":12},"ranking":{"rank":$idx}}"""
                        }
                        """{"data":[$nodes],"paging":{}}"""
                    }
                    path.contains("/anime/season/") -> {
                        """{"data":[{"node":{"id":1001,"title":"Season Anime 1","mean":8.1,"media_type":"tv"}}],"paging":{}}"""
                    }
                    path.endsWith("/anime/suggestions") -> {
                        val auth = req.header("Authorization").orEmpty()
                        if (auth.startsWith("Bearer ")) {
                            """{"data":[{"node":{"id":2001,"title":"Suggested Show","mean":8.9,"media_type":"tv"}}],"paging":{}}"""
                        } else {
                            """{"data":[],"paging":{}}"""
                        }
                    }
                    else -> """{"data":[],"paging":{}}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            }
            .build()

        val malClient = MalApiClient(mockClient)
        val feed = malClient.fetchHomeFeed(hideAdult = true, malAccessToken = "test-oauth-token")!!
        assertEquals(6, feed.spotlight.size)
        assertTrue(feed.spotlight.first().title.startsWith("AIRING"))
        assertTrue(feed.topTvSeries.first().title.startsWith("TV"))
        assertTrue(feed.latestEpisodes.first().title.startsWith("AIRING"))
        assertTrue(feed.trending.first().title.startsWith("FAVORITE"))
        assertTrue(feed.topAiring.first().title.startsWith("BYPOPULARITY"))
        assertTrue(feed.seasonalAnime.isEmpty())
        assertEquals("", feed.seasonalTitle)
        assertTrue(feed.top100Mal.first().title.startsWith("ALL"))
        assertTrue(feed.topUpcoming.isEmpty())
        assertTrue(feed.popularMovies.first().title.startsWith("MOVIE"))
        assertTrue(feed.topOva.first().title.startsWith("OVA"))
        assertTrue(feed.topSpecials.first().title.startsWith("SPECIAL"))
        assertEquals("Suggested Show", feed.personalizedSuggestions.first().title)
    }

    @Test
    fun `mal mode preserves mal visuals and replaces episode count from full anilist request`() = runBlocking {
        val jsonType = "application/json".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val path = req.url.encodedPath
                val body = when {
                    host.contains("myanimelist.net") && path.endsWith("/v2/anime/21") -> """
                        {
                          "id": 21,
                          "title": "One Piece (MAL)",
                          "main_picture": {
                            "large": "https://cdn.myanimelist.net/images/anime/mal_one_piece_large.jpg",
                            "medium": "https://cdn.myanimelist.net/images/anime/mal_one_piece_med.jpg"
                          },
                          "synopsis": "MAL official synopsis for One Piece.",
                          "mean": 8.73,
                          "media_type": "tv",
                          "status": "currently_airing",
                          "num_episodes": 0,
                          "genres": [{"id": 1, "name": "Action"}],
                          "studios": [{"id": 18, "name": "Toei Animation"}],
                          "related_anime": []
                        }
                    """.trimIndent()
                    host.contains("graphql.anilist.co") -> """
                        {
                          "data": {
                            "Media": {
                              "id": 21,
                              "idMal": 21,
                              "title": { "romaji": "ONE PIECE", "english": "One Piece" },
                              "coverImage": {
                                "extraLarge": "https://s4.anilist.co/file/anilistcdn/media/anime/cover/large/wrong.jpg",
                                "large": "https://s4.anilist.co/file/anilistcdn/media/anime/cover/medium/wrong.jpg",
                                "color": "#e4a15d"
                              },
                              "bannerImage": "https://s4.anilist.co/file/anilistcdn/media/anime/banner/21.jpg",
                              "description": "AniList description should not overwrite MAL synopsis.",
                              "episodes": 1180,
                              "duration": 24,
                              "status": "RELEASING",
                              "format": "TV",
                              "seasonYear": 1999,
                              "averageScore": 88,
                              "isAdult": false,
                              "genres": ["Action", "Adventure"],
                              "studios": { "nodes": [{"name": "Toei Animation"}] },
                              "relations": { "edges": [] },
                              "recommendations": { "nodes": [] },
                              "streamingEpisodes": []
                            }
                          }
                        }
                    """.trimIndent()
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            }
            .build()

        val client = com.example.data.remote.anilist.AniListGraphQlClient(
            client = mockClient,
            aniZipClient = com.example.data.remote.anilist.AniZipEpisodeClient(mockClient),
            jikanFillerClient = com.example.data.remote.anilist.JikanFillerClient(mockClient)
        )
        val detail = client.fetchAnimeDetail(
            animeId = "mal_21",
            forceRefresh = true,
            preferMalPrimary = true,
            skipSlowEnrichment = false
        )
        assertEquals("https://cdn.myanimelist.net/images/anime/mal_one_piece_large.jpg", detail.anime.posterKey)
        assertEquals("MAL official synopsis for One Piece.", detail.anime.synopsis)
        assertEquals(1180, detail.anime.episodes.size)
        assertEquals(1180, detail.anime.subEpisodes)
        assertEquals(1180, detail.anime.totalEpisodes)
    }

    @Test
    fun `mal mode with 1 episode gets replaced when anilist returns full season`() = runBlocking {
        val jsonType = "application/json".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val body = when {
                    host.contains("myanimelist.net") -> """
                        {
                          "id": 60123,
                          "title": "Steel Ball Run JoJo's Bizarre Adventure",
                          "main_picture": { "large": "https://cdn.myanimelist.net/images/anime/sbr.jpg" },
                          "synopsis": "MAL SBR synopsis.",
                          "mean": 8.9,
                          "media_type": "tv",
                          "status": "currently_airing",
                          "num_episodes": 1,
                          "genres": [{"id": 1, "name": "Action"}],
                          "studios": []
                        }
                    """.trimIndent()
                    host.contains("graphql.anilist.co") -> """
                        {
                          "data": {
                            "Media": {
                              "id": 170001,
                              "idMal": 60123,
                              "title": { "romaji": "STEEL BALL RUN", "english": "Steel Ball Run" },
                              "coverImage": { "extraLarge": "https://s4.anilist.co/sbr.jpg" },
                              "episodes": 24,
                              "duration": 24,
                              "status": "RELEASING",
                              "format": "TV",
                              "seasonYear": 2026,
                              "isAdult": false,
                              "genres": ["Action"],
                              "studios": { "nodes": [] },
                              "relations": { "edges": [] },
                              "recommendations": { "nodes": [] },
                              "streamingEpisodes": []
                            }
                          }
                        }
                    """.trimIndent()
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            }
            .build()

        val client = com.example.data.remote.anilist.AniListGraphQlClient(
            client = mockClient,
            aniZipClient = com.example.data.remote.anilist.AniZipEpisodeClient(mockClient),
            jikanFillerClient = com.example.data.remote.anilist.JikanFillerClient(mockClient)
        )
        val detail = client.fetchAnimeDetail(
            animeId = "mal_60123",
            forceRefresh = true,
            preferMalPrimary = true,
            skipSlowEnrichment = true
        )
        assertEquals("https://cdn.myanimelist.net/images/anime/sbr.jpg", detail.anime.posterKey)
        assertEquals(24, detail.anime.episodes.size)
        assertEquals(24, detail.anime.totalEpisodes)
    }

    @Test
    fun `subtitle code inference avoids bogus DE for Default and filter preserves selectable tracks`() {
        assertEquals("UND", VttSubtitleParser.inferSubtitleCode("Default", ""))
        assertEquals("EN", VttSubtitleParser.inferSubtitleCode("English - Full", "eng"))
        assertEquals("JA", VttSubtitleParser.inferSubtitleCode("Japanese", "jpn"))
        assertEquals("ES", VttSubtitleParser.inferSubtitleCode("Spanish (Latin America)", ""))

        val tracks = listOf(
            SubtitleTrack(language = "Default", code = "DE", sampleCue = "", url = "https://cdn.test/default.vtt"),
            SubtitleTrack(language = "English", code = "eng", sampleCue = "", url = "https://cdn.test/en.vtt"),
            SubtitleTrack(language = "Spanish", code = "ES", sampleCue = "", url = "https://cdn.test/es.vtt"),
            SubtitleTrack(language = "Japanese", code = "jpn", sampleCue = "", url = "https://cdn.test/ja.vtt")
        )
        val filtered = VttSubtitleParser.filterSubtitlesForMenu(tracks, onlyEnJa = true)
        assertEquals(listOf("Default", "English", "Japanese"), filtered.map { it.language })

        val uiState = PlayerUiState(
            stream = EpisodeStreamResponse(
                animeId = "21",
                animeTitle = "One Piece",
                posterKey = "",
                accentColor = "#D9232E",
                episodeNumber = 1,
                episodeTitle = "Ep 1",
                durationSeconds = 1440,
                servers = emptyList(),
                subtitles = tracks + SubtitleTrack(language = "Off", code = "OFF", sampleCue = "", url = ""),
                prevEpisodeNumber = null,
                nextEpisodeNumber = 2,
                totalAvailableEpisodes = 1180
            ),
            subtitlePrefs = UserPreferences(onlyEnglishAndJapaneseSubs = true)
        )
        assertEquals(listOf("Default", "English", "Japanese", "Off"), uiState.availableSubtitleOptions.map { it.label })
    }

    @Test
    fun `anipm settlarSelection and srclang extraction returns working server and subtitle tracks`() = runBlocking {
        val jsonType = "application/json".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                val body = when {
                    url.contains("ani.pm/api/anime/playback-bootstrap") -> """
                        {
                          "effectiveLanguage": "sub",
                          "settlarSelection": "sel_abc123",
                          "skip": { "op": { "start": 10, "end": 95 } }
                        }
                    """.trimIndent()
                    url.contains("ani.pm/api/anime/settlar/session") -> """
                        {
                          "embedUrl": "https://embed.settlar.io/?t=tok999"
                        }
                    """.trimIndent()
                    url.contains("embed.settlar.io/api/embed/session") -> """
                        {
                          "source": "https://cdn.settlar.test/master.m3u8",
                          "subtitles": [
                            { "url": "https://cdn.settlar.test/eng.vtt", "label": "English", "srclang": "eng" },
                            { "url": "https://cdn.settlar.test/def.vtt", "label": "Default" }
                          ]
                        }
                    """.trimIndent()
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            }
            .build()

        val http = com.example.data.remote.providers.ProviderHttpHelper(mockClient)
        val part1 = com.example.data.remote.providers.NativeStreamProvidersPart1(http)
        val res = part1.resolve(
            providerId = "anipm",
            media = com.example.data.remote.providers.ProviderResolveMedia(anilistId = 21, malId = 21, titles = listOf("One Piece")),
            episode = 1,
            audio = "sub"
        )!!
        assertEquals("https://cdn.settlar.test/master.m3u8", res.servers.single().url)
        assertEquals(2, res.subtitles.size)
        assertEquals("EN", res.subtitles[0].code)
        assertEquals("UND", res.subtitles[1].code)
        assertEquals(10 to 95, res.introRange)
    }

    @Test
    fun `stream aggregator emits 403-quirky subtitles immediately and prunes confirmed 404 only`() = runBlocking {
        val jsonType = "application/json".toMediaType()
        val m3u8Type = "application/vnd.apple.mpegurl".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("graphql.anilist.co") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"data":{"Media":{"id":21,"idMal":21,"title":{"romaji":"One Piece","english":"One Piece"},"episodes":1180,"duration":24,"status":"RELEASING","format":"TV"}}}""".toResponseBody(jsonType))
                        .build()
                    url.contains("ani.pm/api/anime/playback-bootstrap") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"effectiveLanguage":"sub","settlarSelection":"sel_xyz"}""".toResponseBody(jsonType))
                        .build()
                    url.contains("ani.pm/api/anime/settlar/session") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"embedUrl":"https://embed.settlar.io/?t=tok"}""".toResponseBody(jsonType))
                        .build()
                    url.contains("embed.settlar.io/api/embed/session") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""
                            {
                              "source": "https://cdn.subtest.invalid/stream.m3u8",
                              "subtitles": [
                                { "url": "https://cdn.subtest.invalid/quirky403.vtt", "label": "English", "srclang": "eng" },
                                { "url": "https://cdn.subtest.invalid/dead404.vtt", "label": "Japanese", "srclang": "jpn" }
                              ]
                            }
                        """.trimIndent().toResponseBody(jsonType))
                        .build()
                    url.endsWith("/stream.m3u8") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("#EXTM3U\n#EXT-X-VERSION:3\n".toResponseBody(m3u8Type))
                        .build()
                    url.endsWith("/quirky403.vtt") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                        .body("Forbidden".toResponseBody("text/plain".toMediaType()))
                        .build()
                    url.endsWith("/dead404.vtt") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                        .body("Not Found".toResponseBody("text/plain".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
            .build()

        val aniListClient = com.example.data.remote.anilist.AniListGraphQlClient(
            client = mockClient,
            aniZipClient = com.example.data.remote.anilist.AniZipEpisodeClient(mockClient),
            jikanFillerClient = com.example.data.remote.anilist.JikanFillerClient(mockClient)
        )
        val agg = com.example.data.remote.providers.StreamAggregatorRepository(mockClient, aniListClient)
        val finalDone = kotlinx.coroutines.CompletableDeferred<EpisodeStreamResponse>()
        val initial = agg.getEpisodeStream(
            animeId = "21",
            episodeNumber = 1,
            onlyEnglishAndJapaneseSubs = true,
            onProgressiveUpdate = { upd ->
                if (upd.isResolutionComplete) finalDone.complete(upd)
            }
        )
        assertTrue(initial.subtitles.any { it.url.endsWith("/quirky403.vtt") })
        val completed = if (initial.isResolutionComplete) {
            initial
        } else {
            kotlinx.coroutines.withTimeout(10_000L) { finalDone.await() }
        }
        assertTrue(completed.subtitles.any { it.url.endsWith("/quirky403.vtt") })
        assertFalse(completed.subtitles.any { it.url.endsWith("/dead404.vtt") })
        assertEquals("OFF", completed.subtitles.last().code)
    }

    @Test
    fun `anilist home feed builds hero spotlight from new releases with poster images`() = runBlocking {
        val jsonType = "application/json".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val mediaNode = """
                    {
                      "id": 9001,
                      "idMal": 9001,
                      "title": { "romaji": "New Release Romaji", "english": "New Release Show" },
                      "coverImage": {
                        "extraLarge": "https://s4.anilist.co/cover/new_release_poster.jpg",
                        "large": "https://s4.anilist.co/cover/new_release_large.jpg",
                        "color": "#ff5e3a"
                      },
                      "bannerImage": "https://s4.anilist.co/banner/wrong_banner.jpg",
                      "episodes": 12,
                      "duration": 24,
                      "status": "RELEASING",
                      "format": "TV",
                      "seasonYear": 2026,
                      "averageScore": 84,
                      "isAdult": false,
                      "genres": ["Action"]
                    }
                """.trimIndent()
                val body = """
                    {
                      "data": {
                        "latestEpisodes": {
                          "airingSchedules": [
                            { "episode": 5, "airingAt": 1760000000, "media": $mediaNode }
                          ]
                        },
                        "trending": { "media": [$mediaNode] },
                        "topAiring": { "media": [$mediaNode] },
                        "mostFavorite": { "media": [$mediaNode] },
                        "popularMovies": { "media": [$mediaNode] },
                        "topAllTime": { "media": [$mediaNode] },
                        "topUpcoming": { "media": [$mediaNode] }
                      }
                    }
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonType))
                    .build()
            }
            .build()

        val client = com.example.data.remote.anilist.AniListGraphQlClient(
            client = mockClient,
            aniZipClient = com.example.data.remote.anilist.AniZipEpisodeClient(mockClient),
            jikanFillerClient = com.example.data.remote.anilist.JikanFillerClient(mockClient)
        )
        val feed = client.fetchHomeFeed(hideAdult = true)
        assertEquals(1, feed.spotlight.size)
        assertEquals("New Release Show", feed.spotlight.first().title)
        assertEquals(
            "https://s4.anilist.co/cover/new_release_poster.jpg",
            feed.spotlight.first().posterKey
        )
        assertEquals(
            "https://s4.anilist.co/cover/new_release_poster.jpg",
            feed.spotlight.first().bannerKey
        )
    }
}
