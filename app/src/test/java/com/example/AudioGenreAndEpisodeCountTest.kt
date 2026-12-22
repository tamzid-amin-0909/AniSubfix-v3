package com.example

import com.example.data.model.DetectedAudioOption
import com.example.data.player.StreamPlaylistParser
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniListMapper
import com.example.data.remote.anilist.AniZipEpisodeClient
import com.example.data.remote.anilist.MalApiClient
import com.example.ui.screens.isDubAudioOption
import com.example.ui.screens.isJapaneseAudioOption
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioGenreAndEpisodeCountTest {

    @Test
    fun `non-Japanese audio tracks are classified as Dub while Japanese stays Sub`() {
        assertEquals("Sub", StreamPlaylistParser.classifyAudioTrackType("Japanese", "ja"))
        assertEquals("Sub", StreamPlaylistParser.classifyAudioTrackType("Japanese (Original)", "jpn"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("English", "en"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("Portuguese", "pt"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("Portuguese (Brazil)", "pt-BR"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("Spanish", "es"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("French", "fr"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("Hindi", "hi"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("Arabic", "ar"))
        assertEquals("Dub", StreamPlaylistParser.classifyAudioTrackType("Indonesian", "id"))

        val jaOpt = DetectedAudioOption(label = "Japanese", audioType = "Sub", language = "ja")
        val ptOpt = DetectedAudioOption(label = "Portuguese", audioType = "Sub", language = "pt")
        val enOpt = DetectedAudioOption(label = "English", audioType = "Dub", language = "en")

        assertTrue(isJapaneseAudioOption(jaOpt))
        assertFalse(isDubAudioOption(jaOpt))
        assertFalse(isJapaneseAudioOption(ptOpt))
        assertTrue(isDubAudioOption(ptOpt))
        assertFalse(isJapaneseAudioOption(enOpt))
        assertTrue(isDubAudioOption(enOpt))
    }

    @Test
    fun `AniList genre mapping resolves Girls Love and Boys Love to verified tags`() {
        val http = OkHttpClient()
        val client = AniListGraphQlClient(http, AniZipEpisodeClient(http))

        assertEquals(null to listOf("Yuri"), client.mapGenreOrTagFilter("Girls Love"))
        assertEquals(null to listOf("Yuri"), client.mapGenreOrTagFilter("Girls' Love"))
        assertEquals(null to listOf("Yuri"), client.mapGenreOrTagFilter("Yuri"))

        assertEquals(null to listOf("Boys' Love"), client.mapGenreOrTagFilter("Boys Love"))
        assertEquals(null to listOf("Boys' Love"), client.mapGenreOrTagFilter("Boys' Love"))
        assertEquals(null to listOf("Boys' Love"), client.mapGenreOrTagFilter("Yaoi"))

        assertEquals("Action" to emptyList<String>(), client.mapGenreOrTagFilter("Action"))
        assertEquals("Romance" to emptyList<String>(), client.mapGenreOrTagFilter("Romance"))
    }

    @Test
    fun `MAL canonical genre key normalizes Girls Love and Boys Love variants`() {
        assertEquals("girls_love", MalApiClient.canonicalGenreKey("Girls Love"))
        assertEquals("girls_love", MalApiClient.canonicalGenreKey("Girls' Love"))
        assertEquals("girls_love", MalApiClient.canonicalGenreKey("Yuri"))
        assertEquals("boys_love", MalApiClient.canonicalGenreKey("Boys Love"))
        assertEquals("boys_love", MalApiClient.canonicalGenreKey("Boys' Love"))
        assertEquals("boys_love", MalApiClient.canonicalGenreKey("Yaoi"))
    }

    @Test
    fun `default genres include Girls Love and Boys Love while fetchGenres merges live server list`() = runBlocking {
        assertTrue(AniListMapper.DEFAULT_ANILIST_GENRES.contains("Girls Love"))
        assertTrue(AniListMapper.DEFAULT_ANILIST_GENRES.contains("Boys Love"))
        assertFalse(AniListMapper.OFFICIAL_ANILIST_GENRES.contains("Girls Love"))

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val json = """{"data":{"GenreCollection":["Action","Isekai","Romance","Sci-Fi"]}}"""
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val aniList = AniListGraphQlClient(fakeClient, AniZipEpisodeClient(fakeClient))
        val merged = aniList.fetchGenres(hideAdult = false)
        assertTrue(merged.contains("Action"))
        assertTrue(merged.contains("Isekai"))
        assertTrue(merged.contains("Girls Love"))
        assertTrue(merged.contains("Boys Love"))
        assertEquals("Isekai" to emptyList<String>(), aniList.mapGenreOrTagFilter("Isekai"))
    }

    @Test
    fun `parseHlsMaster marks Portuguese and Spanish audio tracks as Dub and Japanese as Sub`() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Japanese",LANGUAGE="ja",DEFAULT=YES,URI="ja.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Portuguese",LANGUAGE="pt",DEFAULT=NO,URI="pt.m3u8"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Spanish",LANGUAGE="es",DEFAULT=NO,URI="es.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="aud"
            720.m3u8
        """.trimIndent()
        val parsed = StreamPlaylistParser.parseHlsMaster("https://cdn.example/master.m3u8", m3u8)
        val byLabel = parsed.audioTracks.associateBy { it.label }
        assertEquals("Sub", byLabel["Japanese"]?.audioType)
        assertEquals("Dub", byLabel["Portuguese"]?.audioType)
        assertEquals("Dub", byLabel["Spanish"]?.audioType)
    }

    @Test
    fun `dedupeGenres collapses Boys Love and Girls Love apostrophe duplicates`() {
        val deduped = AniListMapper.dedupeGenres(
            listOf("Boys' Love", "Boys Love", "Girls' Love", "Girls Love", "Action", "action")
        )
        assertEquals(listOf("Action", "Boys Love", "Girls Love"), deduped)
    }

    @Test
    fun `serversForAudio selects the first ready Miruro server ahead of others`() {
        val sOther = com.example.data.model.StreamServer(
            id = "other_1", name = "Anikoto", quality = "1080P", audioType = "Sub",
            latencyMs = 40, kind = "hls", url = "https://other.example/ep1.m3u8", providerId = "anikoto"
        )
        val sMiruroOnDemand = com.example.data.model.StreamServer(
            id = "miruro_od", name = "Miruro OnDemand", quality = "Auto", audioType = "Sub",
            latencyMs = 80, kind = "ondemand", url = "", providerId = "bee"
        )
        val sMiruroFirst = com.example.data.model.StreamServer(
            id = "miruro_ready_1", name = "Miruro Bee", quality = "1080P", audioType = "Sub",
            latencyMs = 60, kind = "hls", url = "https://miruro.example/1.m3u8", providerId = "bee"
        )
        val sMiruroSecond = com.example.data.model.StreamServer(
            id = "miruro_ready_2", name = "Miruro Sun", quality = "1080P", audioType = "Sub",
            latencyMs = 55, kind = "hls", url = "https://miruro.example/2.m3u8", providerId = "sun"
        )
        val uiState = com.example.ui.viewmodel.PlayerUiState(
            stream = com.example.data.model.EpisodeStreamResponse(
                animeId = "1", animeTitle = "Test", posterKey = "", accentColor = "#FF0000",
                episodeNumber = 1, episodeTitle = "Ep 1", durationSeconds = 1440,
                servers = listOf(sOther, sMiruroOnDemand, sMiruroFirst, sMiruroSecond),
                subtitles = emptyList(), prevEpisodeNumber = null, nextEpisodeNumber = 2,
                totalAvailableEpisodes = 12
            )
        )
        val ranked = uiState.serversForAudio(com.example.data.model.AudioType.SUB)
        assertEquals("miruro_ready_1", ranked.first().id)
        assertEquals("miruro_ready_2", ranked[1].id)
    }
}
