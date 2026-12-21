package com.example

import android.util.Base64
import com.example.data.local.WatchProgressEntity
import com.example.data.local.WatchlistEntity
import com.example.data.model.AudioType
import com.example.data.model.EpisodeStreamResponse
import com.example.data.model.StreamServer
import com.example.data.model.WatchlistStatus
import com.example.data.remote.anilist.AniListGraphQlClient
import com.example.data.remote.anilist.AniListMapper
import com.example.data.remote.anilist.AniZipEpisodeClient
import com.example.data.remote.anilist.JikanFillerClient
import com.example.data.remote.providers.ProviderCatalog
import com.example.data.remote.providers.ProviderCryptoAndParsers
import com.example.data.remote.sync.AniListSyncClient
import com.example.data.remote.sync.MalListSyncClient
import com.example.ui.viewmodel.PlayerUiState
import kotlinx.coroutines.flow.first
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class IntegrationProvidersAndSyncTest {

    @Test
    fun providerCatalogCountsMatchSfwAndAdultToggle() {
        val sfw = ProviderCatalog.serversForSettings(showAdultServers = false)
        val all = ProviderCatalog.serversForSettings(showAdultServers = true)

        assertEquals(43, sfw.size)
        assertEquals(46, all.size)
        assertTrue(sfw.none { it.isAdult })
        assertEquals(14, all.count { it.id in ProviderCatalog.miruroKeys })
        assertNotNull(ProviderCatalog.findById("bee"))
        assertNotNull(ProviderCatalog.findById("anikoto"))
        assertNotNull(ProviderCatalog.findById("hianime"))
        assertNotNull(ProviderCatalog.findById("sudatchi"))
        assertNotNull(ProviderCatalog.findById("gogoanime"))
        assertNotNull(ProviderCatalog.findById("hanime"))
    }

    @Test
    fun miruroXorGzipDecoderDecodesBinaryPayload() {
        val sampleJson = """{"tracks":[{"track":"sub","providers":[{"provider":"bee","servers":[]}]}]}"""
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(sampleJson.toByteArray(Charsets.UTF_8)) }
        val gzipped = bos.toByteArray()
        val key = "miruro/catalog".toByteArray(Charsets.US_ASCII)
        val masked = ByteArray(gzipped.size) { idx ->
            (gzipped[idx].toInt() xor key[idx % key.size].toInt()).toByte()
        }

        val decoded = ProviderCryptoAndParsers.decodeMiruroCatalogBody(masked)
        assertEquals(sampleJson, decoded)
    }

    @Test
    fun zokoXorBase64PayloadDecoderParsesSourcesAndSkipTimes() {
        val payloadJson = """{"sources":[{"file":"https://cdn.zoko.test/master.m3u8"}],"intro":{"start":85,"end":175}}"""
        val key = "otaku-embed-v1".toByteArray(Charsets.US_ASCII)
        val raw = payloadJson.toByteArray(Charsets.UTF_8)
        val encoded = ByteArray(raw.size) { i ->
            (raw[i].toInt() xor key[i % key.size].toInt()).toByte()
        }
        val b64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
        val html = """<html><script>window.__P = "$b64";</script></html>"""

        val parsed = ProviderCryptoAndParsers.decodeZokoPayload(html)
        assertNotNull(parsed)
        assertEquals(
            "https://cdn.zoko.test/master.m3u8",
            parsed?.optJSONArray("sources")?.optJSONObject(0)?.optString("file")
        )
        assertEquals(85, parsed?.optJSONObject("intro")?.optInt("start"))
    }

    @Test
    fun megaPlayAes256CbcAndHostRewritingWorkCorrectly() {
        val keyBytes = "i?LMTAx0Q6,:}50U".toByteArray(Charsets.UTF_8)
        val key = ByteArray(32)
        keyBytes.copyInto(key, endIndex = keyBytes.size)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec("W0;27ToaUpl_P%'c".toByteArray(Charsets.UTF_8))
        )
        val plain = """{"sources":[{"file":"https://cdn-pool.example.net/anime/0123456789abcdef0123456789abcdef/fedcba9876543210fedcba9876543210/master.m3u8"}]}"""
        val encrypted = Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)

        val decrypted = ProviderCryptoAndParsers.decryptMegaPlayEnc(encrypted)
        assertEquals(plain, decrypted)

        val sibling = ProviderCryptoAndParsers.megaPlaySiblingRenditionUrl(
            "https://cdn-pool.example.net/anime/a/b/master.m3u8?tok=1"
        )
        assertEquals("https://cdn-pool.example.net/anime/a/b/index-f1-v1-a1.m3u8?tok=1", sibling)

        val rewrittenSub = ProviderCryptoAndParsers.megaPlaySubtitleOnStreamHost(
            subtitleUrl = "https://old-sub.example.net/anime/0123456789abcdef0123456789abcdef/fedcba9876543210fedcba9876543210/en.vtt",
            streamUrl = "https://active-cdn.example.net/anime/0123456789abcdef0123456789abcdef/fedcba9876543210fedcba9876543210/master.m3u8"
        )
        assertEquals(
            "https://active-cdn.example.net/anime/0123456789abcdef0123456789abcdef/fedcba9876543210fedcba9876543210/en.vtt",
            rewrittenSub
        )
    }

    @Test
    fun allAnimeHexDecoderAndMiruroEmbedExtractorsWork() {
        val decoded = ProviderCryptoAndParsers.decodeAllAnimeSourceUrl("--5902171759")
        assertEquals("a://a", decoded)

        val vibeHtml = """<script>var src="https://stream.vibe.test/hls/ep1/master.m3u8?token=abc";</script>"""
        val embed = ProviderCryptoAndParsers.extractMiruroEmbedStream(
            embedUrl = "https://vibe.test/e/1?sub=https%3A%2F%2Fsubs.test%2Fen.vtt",
            html = vibeHtml
        )
        assertNotNull(embed)
        assertEquals("https://stream.vibe.test/hls/ep1/master.m3u8?token=abc", embed?.streamUrl)
        assertEquals("hls", embed?.kind)
        assertEquals("https://subs.test/en.vtt", embed?.subtitles?.firstOrNull()?.url)

        val packed = "eval(function(p,a,c,k,e,d){e=function(c){return c};if(!''.replace(/^/,String)){while(c--){d[c]=k[c]||c}k=[function(e){return d[e]}];e=function(){return'\\\\w+'};c=1};while(c--){if(k[c]){p=p.replace(new RegExp('\\\\b'+e(c)+'\\\\b','g'),k[c])}}return p}('0 1={\"2\":\"3://4.5/6.7?8=9\"};',10,10,'var|links|hls2|https|cdn|test|master|m3u8|t|1'.split('|'),0,{}))"
        val vidHide = ProviderCryptoAndParsers.extractVidHideUrl(packed)
        assertEquals("https://cdn.test/master.m3u8?t=1", vidHide)
    }

    @Test
    fun aniListMapperAndAniZipParsingPreserveMalIdAndRichFields() {
        val mediaJson = JSONObject(
            """
            {
              "id": 21,
              "idMal": 21,
              "title": {"english": "One Piece", "romaji": "ONE PIECE", "native": "ONE PIECE"},
              "coverImage": {"extraLarge": "https://s4.anilist.co/file/onepiece.jpg", "color": "#D9232E"},
              "bannerImage": "https://s4.anilist.co/file/banner.jpg",
              "format": "TV",
              "season": "FALL",
              "seasonYear": 1999,
              "episodes": 1122,
              "duration": 24,
              "status": "RELEASING",
              "averageScore": 88,
              "countryOfOrigin": "JP",
              "genres": ["Action", "Adventure", "Fantasy"],
              "studios": {"nodes": [{"name": "Toei Animation", "isAnimationStudio": true}]},
              "nextAiringEpisode": {"episode": 1123, "airingAt": 1800000000}
            }
            """.trimIndent()
        )
        val parsed = AniListMapper.parseMediaSummary(mediaJson, trendingRank = 1)
        assertEquals("21", parsed.id)
        assertEquals(21, parsed.malId)
        assertEquals("One Piece", parsed.title)
        assertEquals("JP", parsed.countryOfOrigin)
        assertTrue(parsed.studios.contains("Toei Animation"))
        assertEquals(21, AniListMapper.peekMalId("21"))

        val aniZipClient = AniZipEpisodeClient(OkHttpClient())
        val zipRes = aniZipClient.parseMappingsJson(
            """
            {
              "mappings": {"mal_id": 21},
              "episodes": {
                "1": {"title": {"en": "I'm Luffy!"}, "airDate": "1999-10-20", "length": 24}
              }
            }
            """.trimIndent()
        )
        assertEquals(21, zipRes.malId)
        assertEquals("I'm Luffy!", zipRes.episodes[1]?.title)
    }

    @Test
    fun malExportPayloadIncludesRealMalIdAndWatchProgress() {
        val client = OkHttpClient()
        val aniListClient = AniListGraphQlClient(
            client = client,
            aniZipClient = AniZipEpisodeClient(client),
            jikanFillerClient = JikanFillerClient(client)
        )
        val malClient = MalListSyncClient(client, aniListClient)

        val entries = listOf(
            WatchlistEntity(
                animeId = "21",
                title = "One Piece",
                posterKey = "",
                accentColor = "#D9232E",
                rating = 8.8,
                type = "TV Series",
                subEpisodes = 1122,
                dubEpisodes = 1100,
                totalEpisodes = 1122,
                status = WatchlistStatus.WATCHING.name,
                updatedAtMillis = 1000L
            )
        )
        val progress = mapOf(
            "21" to WatchProgressEntity(
                animeId = "21",
                title = "One Piece",
                posterKey = "",
                accentColor = "#D9232E",
                episodeNumber = 1071,
                episodeTitle = "Episode 1071",
                positionSeconds = 120,
                durationSeconds = 1440,
                audioType = "Sub",
                updatedAtMillis = 1000L
            )
        )

        val xml = malClient.buildExportPayload("XML", entries, progress, mapOf("21" to 21))
        assertTrue(xml.contains("<series_animedb_id>21</series_animedb_id>"))
        assertTrue(xml.contains("<my_watched_episodes>1071</my_watched_episodes>"))
        assertTrue(xml.contains("<my_status>Watching</my_status>"))

        val jsonArr = JSONArray(malClient.buildExportPayload("JSON", entries, progress, mapOf("21" to 21)))
        assertEquals(1, jsonArr.length())
        assertEquals(21, jsonArr.getJSONObject(0).getInt("mal_id"))
        assertEquals(1071, jsonArr.getJSONObject(0).getInt("watched_episodes"))

        val text = malClient.buildExportPayload("TEXT", entries, progress, mapOf("21" to 21))
        assertTrue(text.contains("https://myanimelist.net/anime/21"))
    }

    @Test
    fun aniListSyncStatusMappingCoversAllStatuses() {
        val client = OkHttpClient()
        val aniListClient = AniListGraphQlClient(
            client = client,
            aniZipClient = AniZipEpisodeClient(client),
            jikanFillerClient = JikanFillerClient(client)
        )
        val syncClient = AniListSyncClient(aniListClient)
        assertEquals(WatchlistStatus.COMPLETED, syncClient.mapAniListStatus("COMPLETED"))
        assertEquals(WatchlistStatus.PLAN_TO_WATCH, syncClient.mapAniListStatus("PLANNING"))
        assertEquals(WatchlistStatus.WATCHING, syncClient.mapAniListStatus("CURRENT"))
        assertEquals("COMPLETED", syncClient.toAniListStatusEnum(WatchlistStatus.COMPLETED))
        assertEquals("PLANNING", syncClient.toAniListStatusEnum(WatchlistStatus.PLAN_TO_WATCH))
        assertEquals("CURRENT", syncClient.toAniListStatusEnum(WatchlistStatus.WATCHING))
    }

    @Test
    fun playerUiStateHandlesOnDemandEmbedAndExtraHeadersProperly() {
        val hlsServer = StreamServer(
            id = "anipm_sub",
            name = "Ani.pm",
            quality = "1080p",
            audioType = AudioType.SUB.label,
            latencyMs = 55,
            kind = "hls",
            url = "https://cdn.ani.pm/ep1.m3u8",
            referer = "https://embed.settlar.io/",
            extraHeaders = mapOf("X-Session" to "tok123"),
            providerId = "anipm",
            audioCode = "sub"
        )
        val embedServer = StreamServer(
            id = "miruro_twin_sub",
            name = "Twin",
            quality = "1080p",
            audioType = AudioType.SUB.label,
            latencyMs = 90,
            kind = "embed",
            url = "https://vidhide.example/e/abc",
            referer = "https://www.miruro.to/",
            providerId = "twin",
            audioCode = "sub"
        )
        val onDemandServer = StreamServer(
            id = "ondemand_animekai_sub",
            name = "AnimeKai",
            quality = "On-Demand",
            audioType = AudioType.SUB.label,
            latencyMs = 150,
            kind = "ondemand",
            url = "",
            referer = "",
            providerId = "animekai",
            audioCode = "sub"
        )

        val stream = EpisodeStreamResponse(
            animeId = "21",
            animeTitle = "One Piece",
            posterKey = "",
            accentColor = "#D9232E",
            episodeNumber = 1,
            episodeTitle = "Episode 1",
            durationSeconds = 1440,
            servers = listOf(hlsServer, embedServer, onDemandServer),
            subtitles = emptyList(),
            prevEpisodeNumber = null,
            nextEpisodeNumber = 2,
            totalAvailableEpisodes = 12
        )

        val hlsState = PlayerUiState(stream = stream, selectedServer = hlsServer)
        assertEquals("https://cdn.ani.pm/ep1.m3u8", hlsState.effectiveStreamUrl)
        assertFalse(hlsState.isUsingEmbedPlayer)
        assertEquals("tok123", hlsState.effectiveHeaders["X-Session"])
        assertEquals("https://embed.settlar.io/", hlsState.effectiveHeaders["Referer"])
        assertEquals("https://embed.settlar.io", hlsState.effectiveHeaders["Origin"])

        val embedState = PlayerUiState(stream = stream, selectedServer = embedServer)
        assertNull(embedState.effectiveStreamUrl)
        assertTrue(embedState.isUsingEmbedPlayer)

        val lazyState = PlayerUiState(stream = stream, selectedServer = onDemandServer)
        assertNull(lazyState.effectiveStreamUrl)
        assertFalse(lazyState.isUsingEmbedPlayer)
    }

    @Test
    fun malParserMapsScoreAgeRatingAndRxNsfwCorrectly() {
        val malClient = com.example.data.remote.anilist.MalApiClient(OkHttpClient())
        val responseJson = JSONObject(
            """
            {
              "data": [
                {
                  "node": {
                    "id": 52991,
                    "title": "Sousou no Frieren",
                    "alternative_titles": { "en": "Frieren: Beyond Journey's End", "ja": "葬送のフリーレン" },
                    "main_picture": { "large": "https://cdn.myanimelist.net/frieren_large.jpg", "medium": "https://cdn.myanimelist.net/frieren.jpg" },
                    "mean": 9.31,
                    "rating": "pg_13",
                    "media_type": "tv",
                    "num_episodes": 28,
                    "average_episode_duration": 1440,
                    "status": "finished_airing",
                    "genres": [{"name": "Adventure"}, {"name": "Drama"}],
                    "studios": [{"name": "Madhouse"}]
                  },
                  "ranking": { "rank": 1 }
                },
                {
                  "node": {
                    "id": 999999,
                    "title": "Adult OVA Sample",
                    "mean": 6.5,
                    "rating": "rx",
                    "nsfw": "black",
                    "media_type": "ova",
                    "num_episodes": 2,
                    "status": "finished_airing",
                    "genres": [{"name": "Hentai"}]
                  },
                  "ranking": { "rank": 2 }
                }
              ],
              "paging": { "next": "https://api.myanimelist.net/v2/anime/ranking?offset=25" }
            }
            """.trimIndent()
        )
        val paged = malClient.parseListResponse(responseJson, requestedPage = 1)
        assertEquals(2, paged.items.size)
        assertTrue(paged.hasNextPage)

        val frieren = paged.items[0]
        assertEquals(52991, frieren.malId)
        assertEquals("Frieren: Beyond Journey's End", frieren.title)
        assertEquals("https://cdn.myanimelist.net/frieren_large.jpg", frieren.posterKey)
        assertEquals(9.3, frieren.rating, 0.01)
        assertEquals("PG-13", frieren.ageRating)
        assertFalse(frieren.isAdult)

        val adult = paged.items[1]
        assertEquals("Rx", adult.ageRating)
        assertTrue(adult.isAdult)
    }

    @Test
    fun rxAndHentaiAgeRatingsAreNeverDowngradedToPg13ByAniListMapper() {
        val malMissingRatingText = com.example.data.remote.anilist.MalApiClient.formatMalAgeRating(
            raw = null,
            genres = listOf("Hentai")
        )
        assertEquals("Rx", malMissingRatingText)
        assertEquals(
            "Rx",
            com.example.data.remote.anilist.MalApiClient.formatMalAgeRating("rx", emptyList())
        )
        assertEquals(
            "R+",
            com.example.data.remote.anilist.MalApiClient.formatMalAgeRating("r+", emptyList())
        )
        assertEquals(
            "R",
            com.example.data.remote.anilist.MalApiClient.formatMalAgeRating("r", emptyList())
        )

        val malClient = com.example.data.remote.anilist.MalApiClient(OkHttpClient())
        val mappedAniListDummy = AniListMapper.parseMediaSummary(
            JSONObject("""{"id":777001,"idMal":777001,"title":{"english":"Test Show"},"isAdult":false,"genres":["Action"]}""")
        )
        assertEquals("PG-13", mappedAniListDummy.ageRating)

        malClient.parseAnimeNode(
            JSONObject(
                """
                {
                  "id": 777001,
                  "title": "Test Show",
                  "mean": 8.4,
                  "rating": "rx",
                  "nsfw": "black",
                  "genres": [{"name": "Hentai"}]
                }
                """.trimIndent()
            )
        )
        val reparsed = AniListMapper.parseMediaSummary(
            JSONObject("""{"id":777001,"idMal":777001,"title":{"english":"Test Show"},"isAdult":false,"genres":["Action"]}""")
        )
        assertEquals("Rx", reparsed.ageRating)
        assertTrue(reparsed.isAdult)
    }

    @Test
    fun malSearchSendsAndroidClientIdAndRetriesOn429WithMockServer() = kotlinx.coroutines.runBlocking {
        var attempts = 0
        var capturedClientId: String? = null
        val jsonMediaType = "application/json".toMediaType()
        val interceptClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedClientId = req.header("X-MAL-CLIENT-ID")
                attempts++
                if (attempts == 1) {
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .body("{}".toResponseBody(jsonMediaType))
                        .build()
                } else {
                    val body = """
                        {
                          "data": [
                            {
                              "node": {
                                "id": 888111,
                                "title": "Adult Title",
                                "mean": 7.6,
                                "rating": "rx",
                                "nsfw": "black",
                                "genres": [{"name": "Hentai"}]
                              }
                            }
                          ],
                          "paging": {}
                        }
                    """.trimIndent()
                    okhttp3.Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody(jsonMediaType))
                        .build()
                }
            }
            .build()

        val mal = com.example.data.remote.anilist.MalApiClient(interceptClient)
        val res = mal.searchAnime(query = "Adult", ageRating = "Rx", includeNsfw = true, nsfwOnly = true)
        assertTrue(res.succeeded)
        assertEquals(com.example.data.remote.anilist.MalApiClient.ANDROID_MAL_CLIENT_ID, capturedClientId)
        assertEquals(1, res.items.size)
        assertEquals("Rx", res.items.first().ageRating)
        assertTrue(res.items.first().isAdult)
        assertTrue(attempts >= 2)
    }

    @Test
    fun catalogSourceDefaultsToMalAndTogglesCleanlyInPreferences() = kotlinx.coroutines.runBlocking {
        val defaultPrefs = com.example.data.local.UserPreferences()
        assertEquals(com.example.data.local.CatalogSource.MAL, defaultPrefs.catalogSource)

        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = com.example.data.local.UserPreferencesRepository(ctx)
        assertEquals(com.example.data.local.CatalogSource.MAL, repo.preferencesFlow.first().catalogSource)

        repo.setCatalogSource(com.example.data.local.CatalogSource.ANILIST)
        val updated = repo.preferencesFlow.first()
        assertEquals(com.example.data.local.CatalogSource.ANILIST, updated.catalogSource)

        repo.setCatalogSource(com.example.data.local.CatalogSource.MAL)
        val restored = repo.preferencesFlow.first()
        assertEquals(com.example.data.local.CatalogSource.MAL, restored.catalogSource)
    }

    @Test
    fun malFullDetailParsesRecommendationsRelatedAndResolvesAniListId() = kotlinx.coroutines.runBlocking {
        val mal = com.example.data.remote.anilist.MalApiClient(OkHttpClient())
        val detailJson = JSONObject(
            """
            {
              "id": 21,
              "title": "One Piece",
              "mean": 8.72,
              "rating": "pg_13",
              "media_type": "tv",
              "num_episodes": 1120,
              "status": "currently_airing",
              "genres": [{"name": "Action"}, {"name": "Adventure"}],
              "recommendations": [
                { "node": { "id": 1735, "title": "Naruto: Shippuuden", "mean": 8.27, "media_type": "tv" } }
              ],
              "related_anime": [
                { "node": { "id": 12859, "title": "One Piece Film: Z", "mean": 8.08, "media_type": "movie" } }
              ]
            }
            """.trimIndent()
        )
        val parsed = mal.parseFullDetailJson(detailJson, emptySet())
        assertNotNull(parsed)
        assertEquals(2, parsed!!.related.size)
        assertEquals("Naruto: Shippuuden", parsed.related[0].title)
        assertEquals("One Piece Film: Z", parsed.related[1].title)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val jsonMediaType = "application/json".toMediaType()
                val body = """{"data":{"Media":{"id":21,"idMal":21}}}"""
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonMediaType))
                    .build()
            }
            .build()
        val gql = AniListGraphQlClient(
            client = client,
            aniZipClient = AniZipEpisodeClient(client),
            jikanFillerClient = JikanFillerClient(client)
        )
        val resolvedId = gql.resolveAniListIdByMalId(21)
        assertEquals(21, resolvedId)
    }

    @Test
    fun subtitleEnJaFilterHtmlRejectionEncodingAndMalOngoingCountWorkProperly() {
        val vtt = com.example.data.player.VttSubtitleParser
        assertTrue(vtt.isEnglishOrJapaneseSubtitle("English", "EN"))
        assertTrue(vtt.isEnglishOrJapaneseSubtitle("English - Signs & Songs", ""))
        assertTrue(vtt.isEnglishOrJapaneseSubtitle("Japanese", "JA"))
        assertTrue(vtt.isEnglishOrJapaneseSubtitle("Romaji", ""))
        assertFalse(vtt.isEnglishOrJapaneseSubtitle("Spanish", "ES"))
        assertFalse(vtt.isEnglishOrJapaneseSubtitle("Arabic", "AR"))

        assertTrue(vtt.looksLikeHtmlOrErrorPage("<!DOCTYPE html><html><title>Just a moment...</title></html>"))
        assertFalse(vtt.looksLikeHtmlOrErrorPage("WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nHello world"))

        val shiftJisBytes = "日本語字幕テスト".toByteArray(java.nio.charset.Charset.forName("Shift_JIS"))
        val decodedJa = vtt.decodeSubtitleBytes(shiftJisBytes, languageHint = "Japanese")
        assertTrue(decodedJa.contains("日本語"))

        val mal = com.example.data.remote.anilist.MalApiClient(OkHttpClient())
        val ongoingUnknownJson = JSONObject(
            """
            {
              "id": 555001,
              "title": "Steel Ball Run",
              "mean": 8.9,
              "rating": "r",
              "media_type": "tv",
              "num_episodes": 0,
              "status": "currently_airing"
            }
            """.trimIndent()
        )
        val ongoingParsed = mal.parseFullDetailJson(ongoingUnknownJson, emptySet())
        assertNotNull(ongoingParsed)
        assertTrue(ongoingParsed!!.detail.episodes.isEmpty())
    }
}
