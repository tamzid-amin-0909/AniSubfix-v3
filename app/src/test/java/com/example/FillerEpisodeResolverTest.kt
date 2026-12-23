package com.example

import com.example.data.remote.anilist.FillerEpisodeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FillerEpisodeResolverTest {

    @Test
    fun `parseFillerIndexJson parses authoritative empty and non-empty filler sets`() {
        val sample = """
            {
              "v": 1,
              "titles": {
                "20": [26, 97, 101, 102, 0, -1],
                "154587": [],
                "bad": [1, 2],
                "0": [3]
              }
            }
        """.trimIndent()

        val parsed = FillerEpisodeResolver.parseFillerIndexJson(sample)
        assertEquals(setOf(26, 97, 101, 102), parsed[20])
        assertTrue(parsed.containsKey(154587))
        assertTrue(parsed[154587]!!.isEmpty())
        assertEquals(2, parsed.size)
    }

    @Test
    fun `lookupInIndex distinguishes verified zero-filler titles from missing titles`() {
        val index = mapOf(
            20 to setOf(26, 97),
            154587 to emptySet()
        )

        assertEquals(setOf(26, 97), FillerEpisodeResolver.lookupInIndex(index, 20))
        // Present with empty set = verified no filler (do not fall back)
        assertEquals(emptySet<Int>(), FillerEpisodeResolver.lookupInIndex(index, 154587))
        // Absent = null (caller falls back to Miruro canon_type)
        assertNull(FillerEpisodeResolver.lookupInIndex(index, 999999))
        assertNull(FillerEpisodeResolver.lookupInIndex(emptyMap(), 20))
    }

    @Test
    fun `parseFillerIndexJson handles blank or malformed input safely`() {
        assertTrue(FillerEpisodeResolver.parseFillerIndexJson("").isEmpty())
        assertTrue(FillerEpisodeResolver.parseFillerIndexJson("not-json").isEmpty())
        assertTrue(FillerEpisodeResolver.parseFillerIndexJson("{}").isEmpty())
    }
}
