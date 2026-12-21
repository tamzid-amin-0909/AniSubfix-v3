package com.example

import com.example.data.model.StreamServer
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniZipEpisodeClient
import com.example.data.remote.anilist.JikanFillerClient
import com.example.data.remote.network.CloudflareChallengeCoordinator
import com.example.data.remote.network.CloudflareClearance
import com.example.data.remote.network.CloudflareClearanceStore
import com.example.data.remote.network.CloudflareInterceptor
import com.example.data.remote.providers.AniDbAppParser
import com.example.data.remote.providers.AnimeDekhoParser
import com.example.data.remote.providers.AnimeHeavenParser
import com.example.data.remote.providers.AnimekhorParser
import com.example.data.remote.providers.Base64Compat
import com.example.data.remote.providers.MiruroCatalogExtractor
import com.example.data.remote.providers.NativeStreamProvidersPart1
import com.example.data.remote.providers.NativeStreamProvidersPart2
import com.example.data.remote.providers.ProviderHttpHelper
import com.example.data.remote.providers.ProviderResolveMedia
import com.example.data.remote.providers.RareAnimesParser
import com.example.data.remote.providers.RiftParser
import com.example.data.remote.providers.StreamAggregatorRepository
import com.example.data.remote.providers.ToonHubParser
import com.example.data.remote.providers.XfdmParser
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpstreamProviderParityTest {

    @Before
    fun setUp() {
        CloudflareClearanceStore.attach(RuntimeEnvironment.getApplication())
        CloudflareClearanceStore.resetForTest()
        CloudflareChallengeCoordinator.resetForTest()
    }

    @After
    fun tearDown() {
        CloudflareClearanceStore.resetForTest()
        CloudflareChallengeCoordinator.resetForTest()
    }

    @Test
    fun `provider http helper omits Origin on GET even with referer and sends Origin on POST`() = runBlocking {
        var getOriginHeader: String? = "UNSET"
        var getExplicitOrigin: String? = null
        var postOriginHeader: String? = null

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when {
                    req.method == "POST" -> postOriginHeader = req.header("Origin")
                    req.url.encodedPath.contains("explicit") -> getExplicitOrigin = req.header("Origin")
                    else -> getOriginHeader = req.header("Origin")
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val http = ProviderHttpHelper(client)
        http.getText("https://api.example.test/data", referer = "https://site.example.test/")
        assertNull("GET request must not auto-inject Origin", getOriginHeader)

        http.getText(
            url = "https://api.example.test/explicit",
            referer = "https://www.animeonsen.xyz/",
            headers = mapOf("Origin" to "https://www.animeonsen.xyz")
        )
        assertEquals("https://www.animeonsen.xyz", getExplicitOrigin)

        http.postJson("https://api.example.test/post", "{}", referer = "https://site.example.test/")
        assertEquals("https://site.example.test", postOriginHeader)
    }

    @Test
    fun `cloudflare interceptor suppresses challenge prompt for probes and retries after solve`() = runBlocking {
        val observedCookies = mutableListOf<String?>()
        val observedAgents = mutableListOf<String?>()
        val cfClient = OkHttpClient.Builder()
            .addInterceptor(CloudflareInterceptor())
            .addInterceptor { chain ->
                val req = chain.request()
                observedCookies += req.header("Cookie")
                observedAgents += req.header("User-Agent")
                val hasClearance = req.header("Cookie")?.contains("cf_clearance=fresh_tok") == true
                if (hasClearance) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("<html>ok</html>".toResponseBody("text/html".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .header("Server", "cloudflare")
                        .header("cf-mitigated", "challenge")
                        .message("Forbidden")
                        .body("<title>Just a moment...</title>".toResponseBody("text/html".toMediaType()))
                        .build()
                }
            }
            .build()

        // 1. Background probe with NO_CF_PROMPT_HEADER must NOT open interactive challenge UI
        val probeReq = Request.Builder()
            .url("https://animekai.test/watch")
            .header(CloudflareInterceptor.NO_CF_PROMPT_HEADER, "1")
            .build()
        cfClient.newCall(probeReq).execute().use { resp ->
            assertEquals(403, resp.code)
        }
        assertNull(CloudflareChallengeCoordinator.challenge.value)

        // 2. Foreground call opens challenge; submit clears and retries automatically with cookie + UA
        val callAsync = async {
            val fgReq = Request.Builder().url("https://animekai.test/watch").build()
            cfClient.newCall(fgReq).execute().use { it.code to it.body?.string() }
        }
        while (CloudflareChallengeCoordinator.challenge.value == null) {
            delay(10)
        }
        val activeChallenge = CloudflareChallengeCoordinator.challenge.value!!
        CloudflareChallengeCoordinator.submit(
            activeChallenge.id,
            CloudflareClearance(cookie = "cf_clearance=fresh_tok", userAgent = "SolverWebView/1.0")
        )
        val (finalCode, finalBody) = callAsync.await()
        assertEquals(200, finalCode)
        assertEquals("<html>ok</html>", finalBody)
        assertEquals("cf_clearance=fresh_tok", observedCookies.last())
        assertEquals("SolverWebView/1.0", observedAgents.last())
    }

    @Test
    fun `embed reachability omits Range and Origin headers and preserves 403 embeds`() = runBlocking {
        val seenRange = mutableListOf<String?>()
        val seenOrigin = mutableListOf<String?>()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenRange += req.header("Range")
                seenOrigin += req.header("Origin")
                val code = if (req.url.encodedPath.contains("dead")) 404 else 403
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 404) "Not Found" else "Forbidden")
                    .body("<html>challenge</html>".toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()
        val repo = StreamAggregatorRepository(
            mockHttp,
            AniListGraphQlClient(mockHttp, AniZipEpisodeClient(mockHttp), JikanFillerClient(mockHttp))
        )

        val cfEmbed = StreamServer(
            id = "animegg_sub_embed_0",
            name = "AnimeGG Embed",
            quality = "Auto",
            audioType = "Sub",
            latencyMs = 100,
            kind = "embed",
            url = "https://embed.example.test/e/123",
            referer = "https://www.animegg.org/",
            providerId = "animegg",
            audioCode = "sub"
        )
        val cfEntry = repo.verifyServerReachability(cfEmbed)
        assertTrue("403 protected embed should stay selectable", cfEntry.keep)
        assertFalse(cfEntry.verifiedWorking)
        assertNull("Embed probe must not send Range header", seenRange.first())
        assertNull("Embed probe must not auto-inject Origin", seenOrigin.first())

        val deadEntry = repo.verifyServerReachability(cfEmbed.copy(url = "https://embed.example.test/dead"))
        assertFalse(deadEntry.keep)
    }

    @Test
    fun `miruro extractor decodes masked catalog and synthesizes isEmbed child servers`() = runBlocking {
        val samplePlayJson = """
            {
              "tracks": [
                {
                  "track": "sub",
                  "providers": [
                    {
                      "provider": "bee",
                      "servers": [
                        {
                          "server": "Bee",
                          "referer": "https://www.miruro.to/",
                          "streams": [
                            {"url": "https://stream.bee.test/master.m3u8", "format": "hls", "quality": "1080p"}
                          ],
                          "embed": "https://bun.embed.test/e/42",
                          "subtitles": [{"url": "https://sub.bee.test/en.vtt", "lang": "English"}]
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val gzipOut = ByteArrayOutputStream()
        GZIPOutputStream(gzipOut).use { it.write(samplePlayJson.toByteArray(Charsets.UTF_8)) }
        val gz = gzipOut.toByteArray()
        val xorKey = "miruro/catalog".toByteArray(Charsets.US_ASCII)
        val maskedPlay = ByteArray(gz.size) { i -> (gz[i].toInt() xor xorKey[i % xorKey.size].toInt()).toByte() }

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path.endsWith("/episodes/1/play") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(maskedPlay.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                    path.endsWith("/api/v1/config") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"streaming":[{"key":"bun","parent":"bee","is_embed":true}]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    path.contains("/api/v1/") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"data":[{"id":"ani_21","anilist_id":21}]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(404).message("NF")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
            .build()

        val extractor = MiruroCatalogExtractor(ProviderHttpHelper(mockHttp))
        val res = extractor.extractEpisode(anilistId = 21, episodeNumber = 1)
        assertNotNull(res)
        val serverProviders = res!!.servers.map { it.providerId }.toSet()
        assertTrue(serverProviders.contains("bee"))
        assertTrue("Synthesized isEmbed child bun must be emitted", serverProviders.contains("bun"))
        assertEquals(1, res.subtitles.size)
    }

    @Test
    fun `anichan zoko kaa and uniquestream match upstream protocol behavior`() = runBlocking {
        var aniChanAttempt = 0
        var sessionCalls = 0
        val kaaHostsHit = mutableListOf<String>()
        val uniqueStreamReferers = mutableListOf<String?>()
        val uniqueStreamUrls = mutableListOf<String>()

        val zokoKey = "otaku-embed-v1".toByteArray(Charsets.US_ASCII)
        val zokoRaw = """
            {"src":"https://cdn.zoko.test/master.m3u8",
             "subtitles":[{"src":"https://cdn.zoko.test/English (Full).vtt","label":"English (Full)","default":true}],
             "skip":{"intro":{"start":82.4,"end":172.9},"outro":{"start":1300.0,"end":1390.0}}}
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val zokoB64 = Base64Compat.encode(ByteArray(zokoRaw.size) { i -> (zokoRaw[i].toInt() xor zokoKey[i % zokoKey.size].toInt()).toByte() })

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val full = req.url.toString()
                when {
                    host == "anichan.to" && req.url.encodedPath == "/api/watch/session" -> {
                        sessionCalls++
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .header("Set-Cookie", "anichan_ws=tok_$sessionCalls; Max-Age=7200")
                            .body("""{"exp":9999999999}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    host == "anichan.to" && req.url.encodedPath == "/api/watch/servers" -> {
                        aniChanAttempt++
                        if (aniChanAttempt == 1) {
                            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(401).message("Unauthorized")
                                .body("""{"detail":"session"}""".toResponseBody("application/json".toMediaType()))
                                .build()
                        } else {
                            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                                .body(
                                    """
                                    {
                                      "servers":[
                                        {"name":"megaplay_hd1","stream":"https://megaplay.test/bad.m3u8","rank":1},
                                        {"name":"zenith","label":"★ Zenith 1080p","stream":"/cdn/zenith.m3u8","rank":2,
                                         "subtitles":[{"url":"/subs/English (CR).vtt","lang":"English"}]}
                                      ]
                                    }
                                    """.trimIndent().toResponseBody("application/json".toMediaType())
                                ).build()
                        }
                    }
                    host == "zokoanime.video" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<html><script>window.__P = "$zokoB64";</script></html>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "kaa.al" || host == "kaa.lt" -> {
                        kaaHostsHit += host
                        val body = when {
                            full.contains("/fsearch") -> """{"result":[{"slug":"frieren","title_en":"Frieren","year":2023}]}"""
                            full.contains("/episodes") -> """{"result":[{"episode_number":1,"slug":"ep-1"}]}"""
                            full.contains("/episode/ep-1") -> """{"servers":[{"name":"VidStreaming","src":"https://krussdomi.com/player?source=vidstream&id=vid123"}]}"""
                            else -> ""
                        }
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body(body.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    host == "krussdomi.com" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("<html>ok</html>".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "anime.uniquestream.net" -> {
                        uniqueStreamReferers += req.header("Referer")
                        uniqueStreamUrls += full
                        val body = when {
                            full.contains("/search") -> """{"series":[{"content_id":"ser1","title":"Frieren","subbed":true,"dubbed":true}]}"""
                            full.contains("/series/") -> """{"seasons":[{"content_id":"sea1","title":"Season 1","episode_count":28,"mal_id":"52991"}]}"""
                            full.contains("/episodes") -> """[{"episode_number":1,"content_id":"ep1","is_clip":false,"audio_locales":["ja-JP"]}]"""
                            full.contains("/media/hls/") -> """{"media_id":"abc123","hls":{"playlist":"https://us.test/clean.m3u8","hard_subs":[{"locale":"en-US","playlist":"https://us.test/en.m3u8"}],"subtitles":[]}}"""
                            else -> "{}"
                        }
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body(body.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("NF")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                }
            }
            .build()

        val http = ProviderHttpHelper(mockHttp)
        val part1 = NativeStreamProvidersPart1(http)
        val part2 = NativeStreamProvidersPart2(http, part1)
        val media = ProviderResolveMedia(anilistId = 154587, malId = 52991, titles = listOf("Frieren"), year = 2023)

        // AniChan retries once on 401, skips megaplay, clears referer, and percent-encodes subtitle spaces
        val aniChan = part1.resolve("anichan", media, 1, "sub")
        assertNotNull(aniChan)
        assertEquals(2, sessionCalls)
        assertEquals("Zenith 1080p", aniChan!!.servers.single().quality)
        assertEquals("", aniChan.servers.single().referer)
        assertEquals("https://anichan.to/subs/English%20(CR).vtt", aniChan.subtitles.single().url)

        // Zoko decodes src + skip + default subtitle with escaped space
        val zoko = part1.resolve("zoko", media, 1, "sub")
        assertNotNull(zoko)
        assertEquals("https://cdn.zoko.test/master.m3u8", zoko!!.servers.single().url)
        assertEquals(82 to 172, zoko.introRange)
        assertEquals(1300 to 1390, zoko.outroRange)
        assertEquals("https://cdn.zoko.test/English%20(Full).vtt", zoko.subtitles.single().url)

        // KickAssAnime resolves on kaa.al without triggering kaa.lt redirect failure
        val kaa = part1.resolve("kaa", media, 1, "sub")
        assertNotNull(kaa)
        assertTrue(kaaHostsHit.all { it == "kaa.al" })
        assertTrue(kaa!!.servers.first().url.contains("vid123/master.m3u8"))

        // UniqueStream omits Referer and uses paginated ?limit=20&page=1
        val us = part2.resolve("uniquestream", media, 1, "sub", allowAdult = false)
        assertNotNull(us)
        assertTrue(uniqueStreamReferers.all { it == null })
        assertTrue(uniqueStreamUrls.any { it.contains("limit=20&page=1") })
        assertEquals("uniquestream:abc123", us!!.servers.single().playlistKey)
    }

    @Test
    fun `new native provider parsers handle real HTML and JSON payloads cleanly`() {
        val ahHtml = """
            <div class='similarimg'><a href='anime.php?abc'><img src='pic.jpg'></a></div>
            <div class='similarname'><a href='anime.php?abc'>Frieren</a></div>
        """.trimIndent()
        assertEquals("anime.php?abc", AnimeHeavenParser.parseSearch(ahHtml).single().path)
        assertEquals(
            3,
            AnimeHeavenParser.parseEpisodes("""<a onclick="gatea('deadbeef')"><div class="watch2">3</div></a>""").single().number
        )
        assertEquals(
            listOf("https://cdn.ah.test/video.mp4?deadbeef"),
            AnimeHeavenParser.videoUrls("""<!-- <source src="https://decoy.mp4"> --><source src="https://cdn.ah.test/video.mp4?deadbeef">""", "deadbeef")
        )

        val adbCandidates = AniDbAppParser.searchResults(
            """<a data-search-item href="/anime/frieren-123"><p class="text-sm">Frieren</p></a>"""
        )
        assertEquals(123, adbCandidates.single().siteId)
        assertEquals(12, AniDbAppParser.inferOffset(listOf(13, 14), expectedCount = 12))

        val thRedirect = Base64Compat.encode("https://toonstream.love/watch/frieren-1x1".toByteArray(Charsets.UTF_8), urlSafe = true)
        assertEquals("https://toonstream.love/watch/frieren-1x1", ToonHubParser.followRedirect("https://toonhub4u.co/redirect/?url=$thRedirect"))

        assertEquals(listOf(1, 2, 3), AnimekhorParser.episodeNumbers("S1 1-3"))
        assertEquals("Rare Anime", RareAnimesParser.seriesTitle("Rare Anime Hindi Dubbed Download"))
        assertEquals("4422", AnimeDekhoParser.termId("""<body class="single postid-4422">"""))
        assertEquals(
            listOf("https://abyssplayer.test/e/1", "https://vidmoly.test/e/1"),
            AnimeDekhoParser.orderMirrors(
                listOf("https://vidmoly.test/e/1", "https://abyssplayer.test/e/1"),
                "https://animedekho.app"
            )
        )
        assertEquals(
            "https://cdn.xfdm.test/ep1.mp4",
            XfdmParser.videoUrl("""<script>var player_aaaa={"url":"https:\/\/cdn.xfdm.test\/ep1.mp4"};</script>""")
        )
        val riftLink = RiftParser.link(
            JSONObject("""{"url_response":true,"videoUrl":"https://cdn.rift.test/1.mp4","http_headers":{"Referer":"https://rift.test/"},"tracks":[{"file":"https://sub.rift.test/ar.vtt","label":"Arabic"}]}""")
        )
        assertEquals("https://cdn.rift.test/1.mp4", riftLink.url)
        assertEquals("https://rift.test/", riftLink.headers["Referer"])
    }

    @Test
    fun `miruro fails fast past cf mirror unpacks nested iframe and preserves Referer Origin on streams and subs`() = runBlocking {
        val samplePlayJson = """
            {
              "tracks": [
                {
                  "track": "sub",
                  "providers": [
                    {
                      "provider": "bun",
                      "servers": [
                        {
                          "server": "Bun",
                          "referer": "https://miruro.to/",
                          "embed": "https://wrapper.embed.test/w/99"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val packedInnerHtml = """
            <html>
            <script>eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\b'+c.toString(a)+'\\b','g'),k[c]);return p}('0 1="2";',3,3,'var|decoy|ignore'.split('|'),0,{}))</script>
            <script>eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\b'+c.toString(a)+'\\b','g'),k[c]);return p}('0 1={"2":"//3.4.5/6/7.8"};',9,9,'var|links|hls2|cdn|vidhide|test|hls|master|m3u8'.split('|'),0,{}))</script>
            <track kind="captions" src="/subs/en.vtt" srclang="en" label="English" />
            </html>
        """.trimIndent()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(CloudflareInterceptor())
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val path = req.url.encodedPath
                when {
                    host == "www.miruro.to" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(403)
                        .header("Server", "cloudflare").header("cf-mitigated", "challenge")
                        .message("Forbidden")
                        .body("<title>Just a moment...</title>".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "miruro.to" && path.endsWith("/episodes/1/play") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(samplePlayJson.toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "miruro.to" && path.endsWith("/api/v1/config") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"streaming":[]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "miruro.to" && path.contains("/api/v1/anime") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"data":[{"id":"m_1","anilist_id":999}]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "wrapper.embed.test" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<html><iframe src="https://vidhide.embed.test/e/77"></iframe></html>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "vidhide.embed.test" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(packedInnerHtml.toResponseBody("text/html".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(404).message("NF")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                }
            }
            .build()

        val extractor = MiruroCatalogExtractor(ProviderHttpHelper(mockHttp))
        val res = extractor.extractEpisode(anilistId = 999, episodeNumber = 1, allowCfPrompt = false)
        assertNull("Probing CF mirror must not stall or pop challenge dialog", CloudflareChallengeCoordinator.challenge.value)
        assertNotNull(res)
        assertEquals("https://miruro.to", res!!.activeOrigin)
        val direct = res.servers.first { it.kind == "hls" }
        assertEquals("https://cdn.vidhide.test/hls/master.m3u8", direct.url)
        assertEquals("https://vidhide.embed.test/", direct.referer)
        assertEquals("https://vidhide.embed.test", direct.extraHeaders["Origin"])
        val sub = res.subtitles.single()
        assertEquals("https://vidhide.embed.test/subs/en.vtt", sub.url)
        assertEquals("https://vidhide.embed.test/", sub.referer)
        assertEquals("https://vidhide.embed.test", sub.headers["Origin"])
    }

    @Test
    fun `hianime sudatchi and gogoanime resolve streams with referer and origin`() = runBlocking {
        val gogoPacked = """
            <script>eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\b'+c.toString(a)+'\\b','g'),k[c]);return p}('0 1="2://3.4.5/6/7.8";',9,9,'var|v|https|cdn|gogo|test|video|ep1|m3u8'.split('|'),0,{}))</script>
        """.trimIndent()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val path = req.url.encodedPath
                val query = req.url.encodedQuery.orEmpty()
                when {
                    host == "hianime.to" && path == "/search" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<div class="flw-item"><h3 class="film-name"><a class="dynamic-name" href="/frieren-18542" data-jname="Frieren">Frieren</a></h3></div>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "hianime.to" && path == "/ajax/v2/episode/list/18542" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"html":"<a class=\"ssl-item ep-item\" data-number=\"1\" data-id=\"1001\" href=\"/watch/frieren-18542?ep=1001\">1</a>"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "hianime.to" && path == "/ajax/v2/episode/servers" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"html":"<div class=\"item server-item\" data-type=\"sub\" data-id=\"555\"><a class=\"btn\">HD-1</a></div>"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "hianime.to" && path == "/ajax/v2/episode/sources" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"link":"https://hiembed.test/e/555"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "hiembed.test" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<script>var sources=[{file:"https://cdn.hianime.test/ep1.m3u8"}];</script>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "sudatchi.com" && path == "/api/anime/154587" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"episodes":[{"number":1,"id":"sud_ep_1"}]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "sudatchi.com" && path == "/api/streams" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"url":"https://ipfs.sudatchi.test/1.m3u8","subtitles":[{"url":"/api/subs/en.ass","label":"English","language":"en"}]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    host == "anitaku.bz" && path == "/search.html" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<ul class="items"><li><p class="name"><a href="/category/frieren-tv">Frieren</a></p></li></ul>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "anitaku.bz" && path == "/category/frieren-tv" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<input type="hidden" id="movie_id" value="7788"/><ul id="episode_page"><li><a ep_end="28">1-28</a></li></ul>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "ajax.gogocdn.net" && path == "/ajax/load-list-episode" && query.contains("id=7788") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<ul><li><a href="/frieren-tv-episode-1"><div class="name"><span>EP</span> 1</div></a></li></ul>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "anitaku.bz" && path == "/frieren-tv-episode-1" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""<div class="anime_muti_link"><ul><li><a data-video="https://gogoembed.test/embed/1">StreamWish</a></li></ul></div>""".toResponseBody("text/html".toMediaType()))
                        .build()
                    host == "gogoembed.test" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(gogoPacked.toResponseBody("text/html".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(404).message("NF")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                }
            }
            .build()

        val http = ProviderHttpHelper(mockHttp)
        val part1 = NativeStreamProvidersPart1(http)
        val part2 = NativeStreamProvidersPart2(http, part1)
        val media = ProviderResolveMedia(anilistId = 154587, malId = 52991, titles = listOf("Frieren"), year = 2023)

        val hi = part1.resolve("hianime", media, 1, "sub")
        assertNotNull(hi)
        assertEquals("https://cdn.hianime.test/ep1.m3u8", hi!!.servers.first().url)
        assertEquals("https://hiembed.test/", hi.servers.first().referer)
        assertEquals("https://hiembed.test", hi.servers.first().extraHeaders["Origin"])

        val sud = part1.resolve("sudatchi", media, 1, "sub")
        assertNotNull(sud)
        assertEquals("https://ipfs.sudatchi.test/1.m3u8", sud!!.servers.first().url)
        assertEquals("https://sudatchi.com/api/subs/en.ass", sud.subtitles.single().url)
        assertEquals("https://sudatchi.com", sud.servers.first().extraHeaders["Origin"])

        val gogo = part2.resolve("gogoanime", media, 1, "sub", allowAdult = false)
        assertNotNull(gogo)
        assertEquals("https://cdn.gogo.test/video/ep1.m3u8", gogo!!.servers.first().url)
        assertEquals("https://gogoembed.test/", gogo.servers.first().referer)
        assertEquals("https://gogoembed.test", gogo.servers.first().extraHeaders["Origin"])
    }

    @Test
    fun `direct reachability sends Flixcloud Origin and X-Requested-With headers while UniqueStream stays headerless`() = runBlocking {
        val rawM3u8 = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:5.0,\nseg.ts\n"
        val keyBytes = "flix-probe-key".toByteArray(Charsets.UTF_8)
        val keyB64 = Base64Compat.encode(keyBytes, urlSafe = true, padding = false)
        val plainBytes = rawM3u8.toByteArray(Charsets.UTF_8)
        val encrypted = ByteArray(plainBytes.size) { i -> (plainBytes[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte() }
        val payloadB64 = Base64Compat.encode(encrypted)

        var seenOrigin: String? = null
        var seenRequestedWith: String? = null
        var seenUniqueReferer: String? = "UNSET"
        var seenUniqueOrigin: String? = "UNSET"

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.host) {
                    "cdn.flixcloud.test" -> {
                        seenOrigin = req.header("Origin")
                        seenRequestedWith = req.header("X-Requested-With")
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body(payloadB64.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                    else -> {
                        seenUniqueReferer = req.header("Referer")
                        seenUniqueOrigin = req.header("Origin")
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body(rawM3u8.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                }
            }
            .build()
        val repo = StreamAggregatorRepository(
            mockHttp,
            AniListGraphQlClient(mockHttp, AniZipEpisodeClient(mockHttp), JikanFillerClient(mockHttp))
        )

        val flixServer = StreamServer(
            id = "reanime_sub_native",
            name = "Reanime",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 90,
            kind = "hls",
            url = "https://cdn.flixcloud.test/master.m3u8",
            referer = "https://flixcloud.cc/embed/42",
            providerId = "reanime",
            audioCode = "sub",
            playlistKey = keyB64
        )
        val flixEntry = repo.verifyServerReachability(flixServer)
        assertTrue(flixEntry.keep)
        assertTrue(flixEntry.verifiedWorking)
        assertEquals("https://flixcloud.cc", seenOrigin)
        assertEquals("io.github.anilifecommunity.anilife", seenRequestedWith)

        val usServer = StreamServer(
            id = "us_sub",
            name = "UniqueStream",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 90,
            kind = "hls",
            url = "https://cdn.unique.test/clean.m3u8",
            referer = "",
            providerId = "uniquestream",
            audioCode = "sub"
        )
        val usEntry = repo.verifyServerReachability(usServer)
        assertTrue(usEntry.keep)
        assertTrue(usEntry.verifiedWorking)
        assertNull(seenUniqueReferer)
        assertNull(seenUniqueOrigin)
    }

    @Test
    fun `cloudflare coordinator expires timed out challenges without permanent deadlock`() = runBlocking {
        CloudflareChallengeCoordinator.resetForTest()
        val first = CloudflareChallengeCoordinator.begin("stuck.example.test", "https://stuck.example.test/")
        val current = CloudflareChallengeCoordinator.challenge.value
        assertNotNull(current)
        assertEquals("stuck.example.test", current!!.host)

        CloudflareChallengeCoordinator.expire("stuck.example.test", first)
        assertTrue(first.isCompleted)
        assertNull(CloudflareChallengeCoordinator.challenge.value)

        val second = CloudflareChallengeCoordinator.begin("next.example.test", "https://next.example.test/")
        val nextChallenge = CloudflareChallengeCoordinator.challenge.value
        assertNotNull("Next CF host must not be deadlocked after prior timeout", nextChallenge)
        assertEquals("next.example.test", nextChallenge!!.host)
        CloudflareChallengeCoordinator.submit(
            nextChallenge.id,
            CloudflareClearance("cf_clearance=ok", "Mozilla/5.0")
        )
        assertEquals("cf_clearance=ok", second.await()?.cookie)
    }

    @Test
    fun `miruro handles redirect origin mal_id fallback double packed scripts megaplay and skip ranges`() = runBlocking {
        val samplePlayJson = """
            {
              "intro": {"start": 85, "end": 175},
              "outro": {"start": 1320, "end": 1410},
              "tracks": [
                {
                  "track": "sub",
                  "providers": [
                    {
                      "provider": "bun",
                      "servers": [
                        {
                          "server": "Bun",
                          "referer": "https://miruro.online/",
                          "embed": "https://doublepack.embed.test/e/12"
                        }
                      ]
                    },
                    {
                      "provider": "sun",
                      "servers": [
                        {
                          "server": "Sun",
                          "referer": "https://miruro.online/",
                          "embed": "https://megaplay.buzz/stream/s-2/555"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val doublePackedHtml = """
            <script>eval(function(p,a,c,k,e,d){while(c--)if(k[c])p=p.replace(new RegExp('\\b'+c.toString(a)+'\\b','g'),k[c]);return p}('0(1(2,3,4,5,6,7){8(4--)9(5[4])2=2.a(b c(\'\\\\d\'+4.e(3)+\'\\\\d\',\'f\'),5[4]);g 2}(\'h i="/j/k/l.m";\',6,6,\'h|i|j|k|l|m\'.n(\'|\'),0,{}))',24,24,'eval|function|p|a|c|k|e|d|while|if|replace|new|RegExp|b|toString|g|return|var|hls2|stream|99|master|m3u8|split'.split('|'),0,{}))</script>
        """.trimIndent()

        var hitMalFallback = false
        var hitCanonicalPlayOrigin = false
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val path = req.url.encodedPath
                val query = req.url.encodedQuery.orEmpty()
                when {
                    host == "www.miruro.to" || host == "miruro.to" || host == "www.miruro.tv" || host == "miruro.tv" -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                            .body("blocked".toResponseBody("text/plain".toMediaType())).build()
                    }
                    host == "www.miruro.online" && path.contains("/api/v1/anime") -> {
                        val redirectedReq = req.newBuilder().url("https://miruro.online/api/v1/anime?$query").build()
                        val body = if (query.contains("anilist_id_in=")) {
                            """{"data":[]}"""
                        } else {
                            hitMalFallback = query.contains("mal_id_in=52991")
                            """[{"_id":"ani_mal_ok","mal_id":52991}]"""
                        }
                        Response.Builder()
                            .request(redirectedReq).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body(body.toResponseBody("application/json".toMediaType())).build()
                    }
                    host == "miruro.online" && path.endsWith("/episodes/3/play") -> {
                        hitCanonicalPlayOrigin = true
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body(samplePlayJson.toResponseBody("application/json".toMediaType())).build()
                    }
                    host == "doublepack.embed.test" -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(doublePackedHtml.toResponseBody("text/html".toMediaType())).build()
                    host == "megaplay.buzz" && path.endsWith("/stream/getSources") -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"sources":{"file":"https://cdn.mega.test/v/master.m3u8"},"tracks":[{"file":"https://cdn.mega.test/sub/en.vtt","label":"English","kind":"captions"}]}""".toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(404).message("NF")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                }
            }
            .build()

        val extractor = MiruroCatalogExtractor(ProviderHttpHelper(mockHttp))
        val res = extractor.extractEpisode(anilistId = 154587, episodeNumber = 3, malId = 52991, allowCfPrompt = false)
        assertNotNull(res)
        assertTrue("mal_id_in fallback must be queried when anilist_id_in is empty", hitMalFallback)
        assertTrue("Redirected canonical origin must be used for /play", hitCanonicalPlayOrigin)
        assertEquals("https://miruro.online", res!!.activeOrigin)
        assertEquals(85 to 175, res.introRange)
        assertEquals(1320 to 1410, res.outroRange)

        val bun = res.servers.firstOrNull { it.providerId == "bun" && it.kind == "hls" }
        assertNotNull(bun)
        assertEquals("https://doublepack.embed.test/stream/99/master.m3u8", bun!!.url)
        assertEquals("https://doublepack.embed.test", bun.extraHeaders["Origin"])

        val sun = res.servers.firstOrNull { it.providerId == "sun" && it.kind == "hls" }
        assertNotNull(sun)
        assertEquals("https://cdn.mega.test/v/master.m3u8", sun!!.url)
        assertEquals("https://megaplay.buzz/", sun.referer)
        assertTrue(res.subtitles.any { it.url == "https://cdn.mega.test/sub/en.vtt" })
    }
}
