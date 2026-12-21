package com.example

import com.example.data.remote.anilist.MalApiClient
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
class GenreAndRatingFilterTest {

    @Test
    fun malSearch_neverCallsJikan_andFiltersAgeRatingAndGenreFromMalV2() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val jsonType = "application/json".toMediaType()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls += url
                val body = """
                    {
                      "data": [
                        {
                          "node": {
                            "id": 1001,
                            "title": "BL Romance Show",
                            "mean": 8.1,
                            "rating": "pg_13",
                            "genres": [{"name": "Boys Love"}, {"name": "Romance"}]
                          }
                        },
                        {
                          "node": {
                            "id": 1002,
                            "title": "Family Show",
                            "mean": 7.5,
                            "rating": "g",
                            "genres": [{"name": "Comedy"}]
                          }
                        },
                        {
                          "node": {
                            "id": 1003,
                            "title": "Action R Show",
                            "mean": 8.7,
                            "rating": "r",
                            "genres": [{"name": "Action"}]
                          }
                        }
                      ],
                      "paging": {}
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

        val malClient = MalApiClient(mockClient)
        val blResult = malClient.searchAnime(genre = "Boys' Love", includeNsfw = true)
        assertTrue(blResult.succeeded)
        assertEquals(1, blResult.items.size)
        assertEquals("BL Romance Show", blResult.items.single().title)

        val gResult = malClient.searchAnime(ageRating = "G", includeNsfw = true)
        assertTrue(gResult.succeeded)
        assertEquals(1, gResult.items.size)
        assertEquals("Family Show", gResult.items.single().title)

        val rResult = malClient.searchAnime(ageRating = "R", includeNsfw = true)
        assertTrue(rResult.succeeded)
        assertEquals(1, rResult.items.size)
        assertEquals("Action R Show", rResult.items.single().title)

        assertTrue(requestedUrls.isNotEmpty())
        assertTrue(requestedUrls.all { it.startsWith("https://api.myanimelist.net/v2/") })
        assertFalse(requestedUrls.any { it.contains("jikan", ignoreCase = true) })
    }

    @Test
    fun canonicalGenreKey_matchesCrossSourceAliases() {
        assertEquals(MalApiClient.canonicalGenreKey("Boys' Love"), MalApiClient.canonicalGenreKey("Boys Love"))
        assertEquals(MalApiClient.canonicalGenreKey("Boys' Love"), MalApiClient.canonicalGenreKey("Yaoi"))
        assertEquals(MalApiClient.canonicalGenreKey("Girls' Love"), MalApiClient.canonicalGenreKey("Girls Love"))
        assertEquals(MalApiClient.canonicalGenreKey("Girls' Love"), MalApiClient.canonicalGenreKey("Yuri"))
        assertEquals(MalApiClient.canonicalGenreKey("Super Power"), MalApiClient.canonicalGenreKey("Superpower"))
        assertEquals(MalApiClient.canonicalGenreKey("Work Life"), MalApiClient.canonicalGenreKey("Workplace"))
        assertEquals(MalApiClient.canonicalGenreKey("Sci-Fi"), MalApiClient.canonicalGenreKey("SciFi"))
        assertEquals(MalApiClient.canonicalGenreKey("Thriller"), MalApiClient.canonicalGenreKey("Suspense"))
        assertEquals(MalApiClient.canonicalGenreKey("Gourmet"), MalApiClient.canonicalGenreKey("Food"))
        assertEquals(MalApiClient.canonicalGenreKey("Demons"), MalApiClient.canonicalGenreKey("Mythology"))
        assertEquals(MalApiClient.canonicalGenreKey("Police"), MalApiClient.canonicalGenreKey("Detective"))
    }

    @Test
    fun formatMalStatus_handlesAllMalAndSpaceSeparatedValues() {
        assertEquals("Ongoing", MalApiClient.formatMalStatus("currently_airing"))
        assertEquals("Ongoing", MalApiClient.formatMalStatus("Currently Airing"))
        assertEquals("Upcoming", MalApiClient.formatMalStatus("not_yet_aired"))
        assertEquals("Upcoming", MalApiClient.formatMalStatus("Not yet aired"))
        assertEquals("Completed", MalApiClient.formatMalStatus("finished_airing"))
        assertEquals("Completed", MalApiClient.formatMalStatus("Finished Airing"))
    }

    @Test
    fun formatMalAgeRating_normalizesAllMalRatings() {
        assertEquals("G", MalApiClient.formatMalAgeRating("G - All Ages"))
        assertEquals("PG", MalApiClient.formatMalAgeRating("PG - Children"))
        assertEquals("PG-13", MalApiClient.formatMalAgeRating("PG-13 - Teens 13 or older"))
        assertEquals("PG-13", MalApiClient.formatMalAgeRating("pg_13"))
        assertEquals("R", MalApiClient.formatMalAgeRating("R - 17+ (violence & profanity)"))
        assertEquals("R", MalApiClient.formatMalAgeRating("r"))
        assertEquals("R+", MalApiClient.formatMalAgeRating("R+ - Mild Nudity"))
        assertEquals("R+", MalApiClient.formatMalAgeRating("r+"))
        assertEquals("Rx", MalApiClient.formatMalAgeRating("Rx - Hentai"))
    }
}
