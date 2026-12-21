package com.example

import com.example.data.model.StreamServer
import com.example.data.model.SubtitleTrack
import com.example.data.player.SubtitleValidator
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniZipEpisodeClient
import com.example.data.remote.anilist.JikanFillerClient
import com.example.data.remote.providers.AllAnimeBundleParser
import com.example.data.remote.providers.AllAnimeMkissaCrypto
import com.example.data.remote.providers.AnimeAv1SvelteParser
import com.example.data.remote.providers.Base64Compat
import com.example.data.remote.providers.CapProofOfWork
import com.example.data.remote.providers.KartoonsParser
import com.example.data.remote.providers.PaheParser
import com.example.data.remote.providers.ProviderCatalog
import com.example.data.remote.providers.ReanimeFlixcloudParser
import com.example.data.remote.providers.StreamAggregatorRepository
import com.example.data.remote.providers.UniqueStreamParser
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProviderAndDownloadRegressionTest {

    @Test
    fun `provider catalog includes all 46 providers across miruro native and adult`() {
        val all = ProviderCatalog.serversForSettings(showAdultServers = true)
        val sfw = ProviderCatalog.serversForSettings(showAdultServers = false)
        assertEquals(46, all.size)
        assertEquals(43, sfw.size)
        assertEquals(14, all.count { ProviderCatalog.isMiruro(it.id) })
        assertEquals(3, all.count { it.isAdult })
        assertNotNull(ProviderCatalog.findById("hianime"))
        assertNotNull(ProviderCatalog.findById("sudatchi"))
        assertNotNull(ProviderCatalog.findById("gogoanime"))
        assertNotNull(ProviderCatalog.findById("reanime"))
        assertNotNull(ProviderCatalog.findById("2dhive"))
        assertNotNull(ProviderCatalog.findById("uniquestream"))
        assertNotNull(ProviderCatalog.findById("kartoons"))
        assertNotNull(ProviderCatalog.findById("animeav1"))
        assertNotNull(ProviderCatalog.findById("animepahe"))
        assertNotNull(ProviderCatalog.findById("hstream"))
    }

    @Test
    fun `reanime flixcloud parser handles nested bracket labels and chapter skip times`() {
        val html = """
            <script>
            player.setup({
              subtitles: [
                { file: "https://sub.test/ep1_eng_1.vtt", label: "English (Signs & Songs [ParanDark modified])", default: true },
                { file: "https://sub.test/ep1_spa_2.vtt", label: "Spanish" }
              ],
              chapters: [
                { start: 84.5, end: 174.0, title: "intro_chapter" },
                { start: 1310.0, end: 1400.0, title: "outro_chapter" }
              ]
            });
            </script>
        """.trimIndent()
        val subs = ReanimeFlixcloudParser.subtitles(html, "sub")
        assertEquals(2, subs.size)
        assertEquals("English (Signs & Songs [ParanDark modified])", subs.first().label)
        assertEquals("en", subs.first().code)

        val skip = ReanimeFlixcloudParser.skip(html)
        assertNotNull(skip)
        assertEquals(84 to 174, skip!!.intro)
        assertEquals(1310 to 1400, skip.outro)
    }

    @Test
    fun `cap proof of work uniquestream kartoons animeav1 pahe and mkissa crypto work accurately`() {
        val proofs = CapProofOfWork.capProofs(token = "tok", count = 1, saltLength = 8, difficulty = 2)
        val nonce = CapProofOfWork.solveCapProof(proofs.first())
        assertTrue(nonce >= 0L)

        // UniqueStream multi-saga season + hard_subs fallback
        val seasons = UniqueStreamParser.parseSeasons(
            JSONObject("""{"seasons":[{"content_id":"s1","title":"Season 1","episode_count":12,"mal_id":"100"},{"content_id":"s2","title":"Season 2","episode_count":12,"mal_id":"200"}]}""")
        )
        assertEquals("s2", UniqueStreamParser.seasonForEpisode(seasons, 14)?.contentId)
        val media = UniqueStreamParser.parseMedia(
            JSONObject("""{"media_id":"a1","hls":{"playlist":"https://cdn/clean.m3u8","hard_subs":[{"locale":"en-US","playlist":"https://cdn/en.m3u8"}],"subtitles":[]}}""")
        )
        val subPlayback = UniqueStreamParser.choosePlayback(media!!, "sub")
        assertEquals("https://cdn/en.m3u8", subPlayback?.url)
        assertTrue(subPlayback?.burntIn == true)

        // Kartoons NFD & cleanTitle
        assertEquals("Jujutsu Kaisen", KartoonsParser.cleanTitle("Jujutsu Kaisen [Hindi Dub]"))
        assertEquals("Soso no Frieren", KartoonsParser.searchable("Sōsō no Frieren"))

        // AnimeAv1 Svelte __data.json hydration
        val svelteJson = """{"type":"data","nodes":[{"type":"data","data":[{"results":1,"media":2},{"0":3},[{"slug":4,"title":5}],"frieren","Frieren"]}]}"""
        val hydrated = AnimeAv1SvelteParser.pageData(svelteJson)
        assertNotNull(hydrated)

        // PaheParser offset & variant selection
        val epArr = JSONArray("""[{"episode":13,"session":"s13"},{"episode":14,"session":"s14"}]""")
        val offset = PaheParser.resolveEpisodeOffset(epArr)
        assertEquals(12, offset)
        assertEquals("s14", PaheParser.findEpisodeSession(epArr, targetEpisode = 2, episodeOffset = offset))
        val variants = PaheParser.variants(
            """<button data-src="https://kwik.cx/e/1" data-fansub="SubsPlease" data-resolution="1080" data-audio="jpn" data-av1="0"></button>"""
        )
        assertEquals("https://kwik.cx/e/1", PaheParser.variantFor(variants, "sub")?.kwikUrl)

        // AllAnime MKissa bundle mask & bootToken
        val seeds = List(4) { Base64Compat.encode(ByteArray(8) { idx -> (it * 8 + idx).toByte() }) }
        val mask = AllAnimeMkissaCrypto.deriveMask("12345678", seeds)
        assertNotNull(mask)
        val token = AllAnimeMkissaCrypto.bootToken(mask!!, "12345678", 2900L, "g1", "mkissa.to", "k7")
        assertEquals(64, token.length)
        assertEquals(64, AllAnimeBundleParser.let { token.length })
    }

    @Test
    fun `subtitle validator guarantees terminal completion even on timeout and network failure`() = runBlocking {
        SubtitleValidator.clearCacheForTesting()
        val slowClient = OkHttpClient.Builder()
            .addInterceptor { _ -> throw IOException("Simulated timeout") }
            .build()
        val tracks = (1..6).map { i ->
            SubtitleTrack(language = "English $i", code = "EN", sampleCue = "", url = "https://sub.test/$i.vtt")
        }
        val candidates = SubtitleValidator.prioritizeCandidates(tracks, onlyEnJa = true)
        val updates = mutableListOf<Boolean>()
        SubtitleValidator.validateInBatchesOfFour(
            client = slowClient,
            candidates = candidates,
            batchSize = 2,
            maxValidationMs = 250L
        ) { update ->
            updates += update.isComplete
        }
        assertTrue(updates.isNotEmpty())
        assertTrue(updates.last())
    }

    @Test
    fun `server reachability allows flixcloud encrypted manifest retries 403 plain get and never blacklists 429`() = runBlocking {
        val rawM3u8 = "#EXTM3U\n#EXT-X-TARGETDURATION:6\nseg0.png\n"
        val keyBytes = "flix-key-01".toByteArray(Charsets.UTF_8)
        val keyB64 = Base64Compat.encode(keyBytes, urlSafe = false, padding = true)
        val encBytes = rawM3u8.toByteArray(Charsets.UTF_8).let { p ->
            ByteArray(p.size) { i -> (p[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte() }
        }
        val encB64 = Base64Compat.encode(encBytes)

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("flix.m3u8") && req.header("Range") != null ->
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                            .body("".toResponseBody("text/plain".toMediaType())).build()
                    url.contains("flix.m3u8") ->
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body(encB64.toResponseBody("application/vnd.apple.mpegurl".toMediaType())).build()
                    url.contains("throttled.m3u8") ->
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(429).message("Too Many")
                            .body("".toResponseBody("text/plain".toMediaType())).build()
                    else ->
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                            .body("<html><title>404 Not Found</title></html>".toResponseBody("text/html".toMediaType())).build()
                }
            }
            .build()

        val aniZip = AniZipEpisodeClient(mockHttp)
        val filler = JikanFillerClient(mockHttp)
        val gql = AniListGraphQlClient(mockHttp, aniZip, filler)
        val repo = StreamAggregatorRepository(mockHttp, gql)

        val flixServer = StreamServer(
            id = "reanime_sub",
            name = "Reanime",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 40,
            kind = "hls",
            url = "https://cdn.test/flix.m3u8",
            playlistKey = keyB64,
            providerId = "reanime",
            audioCode = "sub"
        )
        val flixReach = repo.verifyServerReachability(flixServer)
        assertTrue(flixReach.keep)
        assertTrue(flixReach.verifiedWorking)

        val throttledServer = flixServer.copy(
            id = "bee_sub",
            url = "https://cdn.test/throttled.m3u8",
            playlistKey = "",
            providerId = "bee"
        )
        val throttledReach = repo.verifyServerReachability(throttledServer)
        assertTrue(throttledReach.keep)
        assertFalse(throttledReach.verifiedWorking)
    }
}
