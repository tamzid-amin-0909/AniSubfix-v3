package com.example

import com.example.data.testapi.AnifamAnimeDto
import com.example.data.testapi.AnifamEpisodesResponseDto
import com.example.data.testapi.AnifamHomeResponseDto
import com.example.data.testapi.AnifamPlayResponseDto
import com.example.data.testapi.AnifamScheduleResponseDto
import com.example.data.testapi.AnifamSearchSuggestResponseDto
import com.example.data.testapi.AnifamTestApiMapper
import com.example.ui.components.PosterResolver
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class AnifamTestApiUnitTest {

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    @Before
    fun setUpDynamicHost() {
        PosterResolver.setDynamicAssetHost("https://example-api.test")
    }

    @Test
    fun `home JSON parses cleanly and deduplicates repeated anime IDs across sections`() {
        val sampleHomeJson = """
            {
              "spotlight": [
                {
                  "id": 9062,
                  "slug": "cyberpunk-edgerunners-2-1",
                  "title": "Cyberpunk: Edgerunners 2",
                  "title_jp": "サイバーパンク エッジランナーズ2",
                  "poster": "/storage/media/2026/10/cyberpunk-edgerunners-2-1.webp",
                  "banner": "/storage/media/2026/10/cyberpunk-edgerunners-2-1-banner.webp",
                  "type": "ONA",
                  "sub": 10,
                  "dub": 10,
                  "eps": null,
                  "rating": "R",
                  "duration": null,
                  "status": null,
                  "score": null,
                  "genres": [
                    { "id": 1, "slug": "action", "name": "Action", "image": null },
                    { "id": 8, "slug": "sci-fi", "name": "Sci-Fi", "image": null }
                  ]
                }
              ],
              "trending": [
                {
                  "id": 47,
                  "title": "The World's Strongest Witch",
                  "poster": "/storage/media/2026/10/witch.webp",
                  "type": "TV",
                  "sub": 9,
                  "dub": 6,
                  "status": "airing"
                }
              ],
              "latest": [
                {
                  "id": 136,
                  "title": "Duplicate Test Anime",
                  "poster": "/storage/media/2026/10/dup.webp",
                  "type": "TV",
                  "sub": 12,
                  "dub": 0,
                  "status": "airing",
                  "episode_id": 144475,
                  "episode_number": 12
                },
                {
                  "id": 136,
                  "title": "Duplicate Test Anime",
                  "poster": "/storage/media/2026/10/dup.webp",
                  "type": "TV",
                  "sub": 11,
                  "dub": 0,
                  "status": "airing",
                  "episode_id": 144474,
                  "episode_number": 11
                }
              ],
              "top_movies": [
                {
                  "id": 500,
                  "title": "Gintama The Final",
                  "poster": "https://cdn.example.com/movie.webp",
                  "type": "Movie",
                  "sub": 1,
                  "dub": 1,
                  "eps": 1,
                  "duration": "1h 44m",
                  "status": "completed"
                }
              ]
            }
        """.trimIndent()

        val dto = moshi.adapter(AnifamHomeResponseDto::class.java).fromJson(sampleHomeJson)!!
        val mapped = AnifamTestApiMapper.mapHomeFeed(dto)

        assertEquals(1, mapped.spotlight.size)
        assertEquals(
            "https://example-api.test/storage/media/2026/10/cyberpunk-edgerunners-2-1.webp",
            mapped.spotlight.first().posterKey
        )
        assertEquals(1, mapped.latestEpisodes.size)
        assertEquals("136", mapped.latestEpisodes.first().id)
        assertEquals(104, mapped.popularMovies.first().durationMinutes)
        assertEquals(listOf("Action", "Sci-Fi"), mapped.genres)
    }

    @Test
    fun `anime detail and episodes parse studio objects and deduplicate related items`() {
        val detailJson = """
            {
              "id": 47,
              "title": "The World's Strongest Witch",
              "poster": "/storage/media/2026/10/witch.webp",
              "type": "TV",
              "sub": 9,
              "dub": 6,
              "eps": 12,
              "rating": "PG-13",
              "duration": "24m",
              "status": "airing",
              "score": 8.7,
              "studios": ["Studio Bind", { "name": "Egg Firm" }],
              "genres": [{ "id": 3, "name": "Fantasy" }],
              "recommended": [
                { "id": 77, "title": "Rec One", "poster": "/storage/r1.webp" },
                { "id": 77, "title": "Rec One Dup", "poster": "/storage/r1.webp" }
              ]
            }
        """.trimIndent()
        val episodesJson = """
            {
              "data": [
                { "id": 144475, "number": 1, "title": "Arrival", "is_filler": false },
                { "id": 144476, "number": 2, "title": "Awakening", "is_filler": true }
              ],
              "ranges": [{ "from": 1, "to": 12 }],
              "total": 12
            }
        """.trimIndent()

        val animeDto = moshi.adapter(AnifamAnimeDto::class.java).fromJson(detailJson)!!
        val episodesDto = moshi.adapter(AnifamEpisodesResponseDto::class.java).fromJson(episodesJson)!!
        val result = AnifamTestApiMapper.mapAnimeDetail(animeDto, episodesDto)

        assertEquals("Studio Bind, Egg Firm", result.anime.studio)
        assertEquals(12, result.anime.totalEpisodes)
        assertEquals(2, result.anime.episodes.size)
        assertTrue(result.anime.episodes[1].isFiller)
        assertEquals(1, result.related.size)
        assertEquals("77", result.related.first().id)
    }

    @Test
    fun `episode play merges Sub and Dub sources with skip ranges and VTT subtitles`() {
        val subPlayJson = """
            {
              "episode_id": 105921,
              "track": "sub",
              "tracks": ["sub", "dub"],
              "sources": [
                {
                  "kind": "hls",
                  "server": "AniFam",
                  "server_id": 1,
                  "url": "https://hls.dramahot.top/master.m3u8",
                  "media_headers": { "Referer": "https://zokoanime.video/" },
                  "qualities": [{ "height": 1080, "bandwidth": 5300000 }],
                  "subtitles": [{ "lang": "en", "label": "English", "url": "/subs/en.vtt", "default": true }],
                  "skip": { "intro": [31, 111], "outro": [1376, 1447] },
                  "duration": 1478
                }
              ],
              "next_episode": { "id": 105922, "number": 2 },
              "prev_episode": null
            }
        """.trimIndent()
        val dubPlayJson = """
            {
              "episode_id": 105921,
              "track": "dub",
              "tracks": ["sub", "dub"],
              "sources": [
                {
                  "kind": "hls",
                  "server": "AniFam",
                  "server_id": 1,
                  "url": "https://hls.dramahot.top/dub.m3u8",
                  "media_headers": { "Referer": "https://zokoanime.video/" },
                  "qualities": [{ "height": 1080, "bandwidth": 5000000 }],
                  "subtitles": [],
                  "skip": { "intro": [31, 111], "outro": [1376, 1447] },
                  "duration": 1478
                }
              ]
            }
        """.trimIndent()

        val subPlay = moshi.adapter(AnifamPlayResponseDto::class.java).fromJson(subPlayJson)!!
        val dubPlay = moshi.adapter(AnifamPlayResponseDto::class.java).fromJson(dubPlayJson)!!
        val summary = AnifamTestApiMapper.toAnimeItem(AnifamAnimeDto(id = 47, title = "Witch"))
        val stream = AnifamTestApiMapper.mapEpisodeStream(
            anime = summary,
            episodeNumber = 1,
            episodeTitle = "Arrival",
            totalAvailableEpisodes = 12,
            playResponses = listOf(subPlay, dubPlay)
        )

        assertEquals(2, stream.servers.size)
        assertEquals("Sub", stream.servers[0].audioType)
        assertEquals("Dub", stream.servers[1].audioType)
        assertEquals("https://zokoanime.video/", stream.servers[0].referer)
        assertEquals(31, stream.introStartSeconds)
        assertEquals(111, stream.introEndSeconds)
        assertEquals(1376, stream.outroStartSeconds)
        assertEquals(1447, stream.outroEndSeconds)
        assertEquals(1478, stream.durationSeconds)
        assertEquals(2, stream.nextEpisodeNumber)
        assertEquals("Anilab", stream.servers[0].name)
        assertEquals("Anilab", stream.servers[1].name)
        assertEquals("https://example-api.test/subs/en.vtt", stream.subtitles.first().url)
        assertFalse(stream.subtitles.none { it.code == "OFF" })
    }

    @Test
    fun `poster resolver handles relative paths, full URLs, and local drawable keys`() {
        assertEquals(
            "https://example-api.test/storage/media/a.webp",
            PosterResolver.resolveImageData("/storage/media/a.webp")
        )
        assertEquals(
            "https://cdn.example.com/b.jpg",
            PosterResolver.resolveImageData("https://cdn.example.com/b.jpg")
        )
        assertEquals(
            R.drawable.img_anime_cyber,
            PosterResolver.resolveImageData("img_anime_cyber")
        )
    }

    @Test
    fun `empty url servers are excluded and null skips stay null`() {
        val playJson = """
            {
              "episode_id": 200,
              "track": "sub",
              "sources": [
                {
                  "kind": "iframe",
                  "server": "BrokenServer",
                  "url": "",
                  "skip": { "intro": null, "outro": null },
                  "duration": 5400
                },
                {
                  "kind": "hls",
                  "server": "ValidServer",
                  "url": "https://cdn.example.com/movie.m3u8",
                  "skip": null,
                  "duration": 5400
                }
              ]
            }
        """.trimIndent()
        val playDto = moshi.adapter(AnifamPlayResponseDto::class.java).fromJson(playJson)!!
        val summary = AnifamTestApiMapper.toAnimeItem(AnifamAnimeDto(id = 99, title = "Movie", duration = "1h 30m"))
        val stream = AnifamTestApiMapper.mapEpisodeStream(
            anime = summary,
            episodeNumber = 1,
            episodeTitle = "Full Movie",
            totalAvailableEpisodes = 1,
            playResponses = listOf(playDto)
        )
        assertEquals(1, stream.servers.size)
        assertEquals("ValidServer", stream.servers.first().name)
        assertNull(stream.introStartSeconds)
        assertNull(stream.introEndSeconds)
        assertNull(stream.outroStartSeconds)
        assertNull(stream.outroEndSeconds)
        assertEquals(5400, stream.durationSeconds)
    }

    @Test
    fun `search suggest and 15 day schedule window map correctly`() {
        val suggestJson = """
            {
              "data": [
                { "id": 12, "title": "Solo Leveling", "poster": "/storage/sl.webp", "sub": 12, "dub": 12 }
              ],
              "meta": { "total": 1 }
            }
        """.trimIndent()
        val suggestDto = moshi.adapter(AnifamSearchSuggestResponseDto::class.java).fromJson(suggestJson)!!
        val suggestions = AnifamTestApiMapper.mapSearchSuggest(suggestDto)
        assertEquals(1, suggestions.size)
        assertEquals("12", suggestions.first().id)

        val cal = Calendar.getInstance()
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
        val scheduleJson = """
            {
              "date": "$todayIso",
              "items": [
                { "id": 47, "title": "Witch", "episode_number": 9, "time": "21:00", "poster": "/storage/w.webp" }
              ]
            }
        """.trimIndent()
        val scheduleDto = moshi.adapter(AnifamScheduleResponseDto::class.java).fromJson(scheduleJson)!!
        val mapped = AnifamTestApiMapper.mapScheduleResponse(scheduleDto, todayIso, now = cal)
        assertEquals(15, mapped.days.size)
        assertEquals(todayIso, mapped.days[7].dateIso)
        assertEquals(1, mapped.days[7].slots.size)
        assertEquals("21:00", mapped.days[7].slots.first().airTime)
    }

    @Test
    fun `search suggest handles items and results payload keys`() {
        val itemsJson = """
            {
              "items": [
                { "id": 101, "title": "Bleach", "poster": "/storage/b.webp", "sub": 366, "dub": 366 }
              ]
            }
        """.trimIndent()
        val resultsJson = """
            {
              "results": [
                { "id": 202, "title": "One Piece", "poster": "/storage/op.webp", "sub": 1120, "dub": 1100 }
              ]
            }
        """.trimIndent()

        val itemsDto = moshi.adapter(AnifamSearchSuggestResponseDto::class.java).fromJson(itemsJson)!!
        val resultsDto = moshi.adapter(AnifamSearchSuggestResponseDto::class.java).fromJson(resultsJson)!!

        assertEquals("Bleach", AnifamTestApiMapper.mapSearchSuggest(itemsDto).first().title)
        assertEquals("One Piece", AnifamTestApiMapper.mapSearchSuggest(resultsDto).first().title)
    }

    @Test
    fun `schedule and passed release notifications deduplicate duplicate anime and episode slots`() {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 50)
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
        val scheduleJson = """
            {
              "date": "$todayIso",
              "items": [
                { "id": 47, "title": "Witch", "episode_number": 9, "time": "10:00", "poster": "/storage/w.webp" },
                { "id": 47, "title": "Witch", "episode_number": 9, "time": "10:00", "poster": "/storage/w.webp" },
                { "id": 47, "title": "Witch", "episode_number": 10, "time": "11:00", "poster": "/storage/w.webp" },
                { "id": 88, "title": "Knight", "episode_number": 3, "time": "12:00", "poster": "/storage/k.webp" }
              ]
            }
        """.trimIndent()
        val scheduleDto = moshi.adapter(AnifamScheduleResponseDto::class.java).fromJson(scheduleJson)!!
        val mappedSchedule = AnifamTestApiMapper.mapScheduleResponse(scheduleDto, todayIso, now = cal)
        val todaySlots = mappedSchedule.days.first { it.dateIso == todayIso }.slots
        assertEquals(3, todaySlots.size)

        val fallbackDupes = listOf(
            AnifamTestApiMapper.toAnimeItem(AnifamAnimeDto(id = 47, title = "Witch", sub = 9)),
            AnifamTestApiMapper.toAnimeItem(AnifamAnimeDto(id = 47, title = "Witch", sub = 9))
        )
        val passedNotifications = AnifamTestApiMapper.mapScheduleToPassedNotifications(
            schedule = mappedSchedule,
            now = cal,
            fallbackLatest = fallbackDupes
        )
        assertEquals(passedNotifications.size, passedNotifications.map { it.id }.toSet().size)
        assertEquals(passedNotifications.size, passedNotifications.map { it.animeId }.toSet().size)
        assertEquals(2, passedNotifications.size)
    }
}

