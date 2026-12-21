package com.example

import com.example.data.model.ServerMode
import com.example.data.model.SortOption
import com.example.data.remote.AniLabApiService
import com.example.data.remote.LocalTestServerInterceptor
import com.example.ui.components.PosterResolver
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File

class LocalTestServerUnitTest {

    private fun createTestHarness(): Pair<AniLabApiService, LocalTestServerInterceptor> {
        val candidates = listOf(
            File("src/main/assets/mock_api/anime_catalog.json"),
            File("app/src/main/assets/mock_api/anime_catalog.json")
        )
        val jsonFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate anime_catalog.json from ${File(".").absolutePath}")

        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        val interceptor = LocalTestServerInterceptor(moshi = moshi) {
            jsonFile.readText()
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()

        val api = Retrofit.Builder()
            .baseUrl("https://local.anilab.test/api/v1/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AniLabApiService::class.java)

        return api to interceptor
    }

    @Test
    fun `home catalog schedule detail and stream endpoints return valid local responses`() = runTest {
        val (api, _) = createTestHarness()

        val home = api.getHomeFeed()
        assertEquals(4, home.spotlight.size)
        assertTrue(home.trending.isNotEmpty())
        assertTrue(home.latestEpisodes.isNotEmpty())
        assertTrue(home.popularMovies.isNotEmpty())
        assertEquals("crimson-eclipse", home.spotlight.first().id)

        val movies = api.getCatalog(type = "Movie", sort = SortOption.RATING.apiValue)
        assertTrue(movies.items.isNotEmpty())
        assertTrue(movies.items.all { it.type == "Movie" })

        val cyberpunkSearch = api.getCatalog(query = "Valkyrie")
        assertEquals(1, cyberpunkSearch.items.size)
        assertEquals("neon-valkyrie", cyberpunkSearch.items.first().id)

        val schedule = api.getSchedule()
        assertEquals(15, schedule.days.size)
        assertTrue(schedule.days.all { it.dateNumber.isNotBlank() && it.dateIso.isNotBlank() })
        assertTrue(
            schedule.days.all { day ->
                val keys = day.slots.map { "${it.anime.id}_${it.episodeNumber}" }
                keys.size == keys.toSet().size
            }
        )

        val detail = api.getAnimeDetail("crimson-eclipse")
        assertEquals("Crimson Eclipse: Phantom Ronin", detail.anime.title)
        assertTrue(detail.anime.episodes.size >= 12)
        assertTrue(detail.related.isNotEmpty())

        val comments = api.getAnimeComments("crimson-eclipse")
        assertTrue(comments.comments.isNotEmpty())

        val notifications = api.getNotifications()
        assertTrue(notifications.notifications.isNotEmpty())
        assertEquals(
            notifications.notifications.size,
            notifications.notifications.map { it.id }.toSet().size
        )

        val stream = api.getEpisodeStream("crimson-eclipse", 1)
        assertTrue(stream.servers.any { it.audioType == "Sub" && it.name == "Anilab" && it.kind == "hls" })
        assertTrue(stream.servers.any { it.audioType == "Dub" && it.name == "HD-1" })
        assertEquals(1440, stream.durationSeconds)
        assertEquals(31, stream.introStartSeconds)
        assertEquals(111, stream.introEndSeconds)
        assertEquals(1345, stream.outroStartSeconds)
        assertEquals(1430, stream.outroEndSeconds)
        assertEquals(2, stream.nextEpisodeNumber)

        val longStream = api.getEpisodeStream("eternal-grand-voyage", 2005)
        assertEquals(2009, longStream.totalAvailableEpisodes)
        assertEquals(2004, longStream.prevEpisodeNumber)
        assertEquals(2006, longStream.nextEpisodeNumber)
        assertTrue(longStream.fillerEpisodes.contains(303))

        val movieStream = api.getEpisodeStream("obsidian-samurai-movie", 1)
        assertTrue(movieStream.durationSeconds > 3600)
        assertEquals(null, movieStream.outroStartSeconds)
        assertEquals(null, movieStream.outroEndSeconds)
    }

    @Test
    fun `empty and server error test modes behave deterministically`() = runTest {
        val (api, interceptor) = createTestHarness()

        interceptor.setServerMode(ServerMode.EMPTY)
        val emptyHome = api.getHomeFeed()
        assertTrue(emptyHome.spotlight.isEmpty())
        assertTrue(emptyHome.trending.isEmpty())

        interceptor.setServerMode(ServerMode.SERVER_ERROR)
        try {
            api.getHomeFeed()
            fail("Expected HttpException 500 when ServerMode.SERVER_ERROR is active")
        } catch (e: HttpException) {
            assertEquals(500, e.code())
        }

        interceptor.setServerMode(ServerMode.NORMAL)
        val recovered = api.getHomeFeed()
        assertTrue(recovered.spotlight.isNotEmpty())
    }

    @Test
    fun `poster resolver formats durations cleanly`() {
        assertEquals("00:00", PosterResolver.formatTimeSeconds(0))
        assertEquals("14:25", PosterResolver.formatTimeSeconds(865))
        assertEquals("1:52:00", PosterResolver.formatTimeSeconds(6720))
    }
}
