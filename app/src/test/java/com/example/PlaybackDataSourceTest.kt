package com.example

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.example.data.model.StreamServer
import com.example.data.player.HostCooldowns
import com.example.data.player.KwikPlaylistDataSource
import com.example.data.player.RateLimited
import com.example.data.player.StreamPlaylistParser
import com.example.data.player.UniqueStreamKeyDataSource
import com.example.data.player.deadLoadExhausted
import com.example.data.player.decodeBase64StrictOrUrlSafe
import com.example.data.player.decodeFlixcloudPlaylist
import com.example.data.player.decodeFlixcloudSegment
import com.example.data.player.kwikProgressiveMp4
import com.example.data.player.mediaRequestHeaders
import com.example.data.player.openWithRateLimitBackoff
import com.example.data.player.rateLimitDelayMs
import com.example.data.player.refusalEndsStream
import com.example.data.player.rewriteKwikPlaylistIvs
import com.example.data.player.uniqueStreamKeyBytes
import com.example.data.remote.network.MegaPlayHealthState
import com.example.data.remote.providers.Base64Compat
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PlaybackDataSourceTest {

    @Test
    fun `flixcloud playlist xor decode and webp segment unwrapping work correctly`() {
        val rawM3u8 = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:5.0,\nseg01.png\n"
        val keyBytes = "secret-flix-key".toByteArray(Charsets.UTF_8)
        val keyB64 = Base64Compat.encode(keyBytes, urlSafe = true, padding = false)
        val plainBytes = rawM3u8.toByteArray(Charsets.UTF_8)
        val encrypted = ByteArray(plainBytes.size) { i ->
            (plainBytes[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte()
        }
        val payloadB64 = Base64Compat.encode(encrypted).toByteArray(Charsets.UTF_8)

        val decoded = decodeFlixcloudPlaylist(payloadB64, keyB64)
        assertNotNull(decoded)
        assertEquals(rawM3u8, String(decoded!!, Charsets.UTF_8))

        // Unwrap WebP wrapper containing TS sync byte 0x47 after RIFF....WEBP (12 bytes)
        val webpWrapped = "RIFF0000WEBP".toByteArray(Charsets.US_ASCII) + byteArrayOf(0x47, 0x40, 0x11)
        val unwrappedWebp = decodeFlixcloudSegment(webpWrapped)
        assertNotNull(unwrappedWebp)
        assertArrayEquals(byteArrayOf(0x47, 0x40, 0x11), unwrappedWebp)
    }

    @Test
    fun `uniquestream synthesizes 16-byte AES key from 32-char hex media id`() {
        val mediaId = "00112233445566778899aabbccddeeff"
        val keyBytes = uniqueStreamKeyBytes("uniquestream:$mediaId")
        assertNotNull(keyBytes)
        assertEquals(16, keyBytes!!.size)
        assertEquals(0x00.toByte(), keyBytes[0])
        assertEquals(0xFF.toByte(), keyBytes[15])
        assertNull(uniqueStreamKeyBytes("kwik"))

        val ds = UniqueStreamKeyDataSource(
            upstream = FakeDataSource(),
            playlistKey = { "uniquestream:$mediaId" }
        )
        val len = ds.open(DataSpec(Uri.parse("https://cdn.unique.test/hls/key.bin")))
        assertEquals(16L, len)
        val buf = ByteArray(16)
        val read = ds.read(buf, 0, 16)
        assertEquals(16, read)
        assertArrayEquals(keyBytes, buf)
        ds.close()
    }

    @Test
    fun `kwik playlist iv rewrite and vault progressive mp4 derivation work`() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-KEY:METHOD=AES-128,URI="https://kwik.cx/key/1"
            #EXTINF:4.0,
            segment-14-v1-a1.ts
        """.trimIndent()
        val rewritten = rewriteKwikPlaylistIvs(playlist)
        assertNotNull(rewritten)
        assertTrue(rewritten!!.contains("IV=0x0000000000000000000000000000000e"))

        val ds = KwikPlaylistDataSource(FakeDataSource(playlist.toByteArray(Charsets.UTF_8)))
        val openLen = ds.open(DataSpec(Uri.parse("https://vault-01.kwikie.ru/stream/abc/uwu.m3u8")))
        assertTrue(openLen > playlist.length)
        ds.close()

        val vaultServer = StreamServer(
            id = "pahe_sub",
            name = "AnimePahe",
            quality = "1080p",
            audioType = "Sub",
            latencyMs = 50,
            kind = "hls",
            url = "https://vault-09.kwikie.ru/stream/99aabb/uwu.m3u8",
            referer = "https://kwik.cx/"
        )
        val mp4 = kwikProgressiveMp4(vaultServer, "Episode 1.mp4")
        assertNotNull(mp4)
        assertEquals("mp4", mp4!!.kind)
        assertEquals(
            "https://vault-09.kwikie.ru/mp4/99aabb?file=Episode%201.mp4",
            mp4.url
        )
    }

    @Test
    fun `rate limit backoff retries on 429 and clears host cooldown`() {
        var clockMs = 1_000L
        val sleeps = mutableListOf<Long>()
        val cooldowns = HostCooldowns(
            clock = { clockMs },
            sleep = { ms ->
                sleeps += ms
                clockMs += ms
            }
        )
        var attempts = 0
        val value = openWithRateLimitBackoff(
            host = "cdn.test",
            cooldowns = cooldowns,
            rateLimit = { err -> if (err.message == "429") RateLimited("2") else null },
            nowMs = { clockMs }
        ) {
            attempts++
            if (attempts == 1) throw IOException("429")
            "ok"
        }
        assertEquals("ok", value)
        assertEquals(2, attempts)
        assertEquals(listOf(2_000L), sleeps)
        assertEquals(3_000L, rateLimitDelayMs(0, "3", 0L))
    }

    @Test
    fun `stream refusal policy fails fast on 401 and 403 and dead zero-byte retries`() {
        assertTrue(refusalEndsStream(403, hasOtherServer = false))
        assertFalse(refusalEndsStream(403, hasOtherServer = true))
        assertFalse(deadLoadExhausted(errorCount = 1, bytesLoaded = 0L))
        assertTrue(deadLoadExhausted(errorCount = 2, bytesLoaded = 0L))
        assertFalse(deadLoadExhausted(errorCount = 2, bytesLoaded = 1024L))
        assertEquals(C.TIME_UNSET, com.example.data.player.StreamRefusalLoadErrorPolicy().let { policy ->
            val info = androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo(
                androidx.media3.exoplayer.source.LoadEventInfo(0L, DataSpec(Uri.parse("https://a.test/m.m3u8")), 0L),
                androidx.media3.exoplayer.source.MediaLoadData(C.DATA_TYPE_MEDIA),
                HttpDataSource.InvalidResponseCodeException(403, "Forbidden", null, emptyMap(), DataSpec(Uri.parse("https://a.test/m.m3u8")), ByteArray(0)),
                1
            )
            policy.getRetryDelayMsFor(info)
        })
    }

    @Test
    fun `megaplay cdn health rewrites failed host to healthy fallback and mediaRequestHeaders sets flixcloud headers`() {
        var now = 10_000L
        val health = MegaPlayHealthState { now }
        assertTrue(health.accept("""{"fallback":"good-edge.example","failed":["bad-edge.example"]}"""))
        val rewritten = health.rewrite("https://bad-edge.example/anime/${"a".repeat(32)}/${"b".repeat(32)}/master.m3u8".toHttpUrl())
        assertEquals("good-edge.example", rewritten.host)

        val flixHeaders = mediaRequestHeaders(
            referer = "https://flixcloud.cc/embed/1",
            userAgent = "Mozilla/5.0 Chrome/134.0 Mobile Safari/537.36"
        )
        assertEquals("https://flixcloud.cc", flixHeaders["Origin"])
        assertEquals("empty", flixHeaders["Sec-Fetch-Dest"])
        assertTrue(flixHeaders["Sec-CH-UA"]!!.contains("134"))

        // Case-insensitive overrides in extraHeaders must replace defaults cleanly without duplicate keys
        val overridden = mediaRequestHeaders(
            referer = "https://embed.test/",
            userAgent = "Mozilla/5.0 Chrome/137.0",
            extraHeaders = mapOf("origin" to "https://custom.origin.test")
        )
        assertNull(overridden["Origin"])
        assertEquals("https://custom.origin.test", overridden["origin"])
    }

    @Test
    fun `stream playlist parser decodes encrypted master playlist and sends referer and origin`() = kotlinx.coroutines.runBlocking {
        val rawMaster = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",URI="subs/en.vtt"
            #EXT-X-STREAM-INF:BANDWIDTH=3500000,RESOLUTION=1920x1080
            1080p/index.m3u8
        """.trimIndent()
        val keyBytes = "master-playlist-key".toByteArray(Charsets.UTF_8)
        val keyB64 = Base64Compat.encode(keyBytes, urlSafe = true, padding = false)
        val plainBytes = rawMaster.toByteArray(Charsets.UTF_8)
        val enc = ByteArray(plainBytes.size) { i -> (plainBytes[i].toInt() xor keyBytes[i % keyBytes.size].toInt()).toByte() }
        val payloadB64 = Base64Compat.encode(enc)

        var seenRef: String? = null
        var seenOrigin: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenRef = req.header("Referer")
                seenOrigin = req.header("Origin")
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(payloadB64.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                    .build()
            }
            .build()

        val parsed = StreamPlaylistParser.fetchAndParseHlsMaster(
            client = client,
            masterUrl = "https://cdn.example.test/hls/master.m3u8",
            referer = "https://embed.example.test/player/1",
            playlistKey = keyB64
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.isMaster)
        assertEquals("https://cdn.example.test/hls/1080p/index.m3u8", parsed.variants.single().streamUrl)
        assertEquals("https://cdn.example.test/hls/subs/en.vtt", parsed.subtitleTracks.single().url)
        assertEquals("https://embed.example.test/player/1", seenRef)
        assertEquals("https://embed.example.test", seenOrigin)
    }

    private class FakeDataSource(private val bytes: ByteArray = ByteArray(0)) : androidx.media3.datasource.BaseDataSource(false) {
        private var pos = 0
        private var uri: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            uri = dataSpec.uri
            pos = 0
            return bytes.size.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= bytes.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, bytes.size - pos)
            bytes.copyInto(buffer, offset, pos, pos + n)
            pos += n
            return n
        }

        override fun getUri(): Uri? = uri
        override fun close() {}
    }
}
