package com.netflixpro.tv

import com.netflixpro.tv.data.model.GistProviderBundle
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.data.model.StremioAddonConfig
import com.netflixpro.tv.data.model.XtreamAccountConfig
import com.netflixpro.tv.data.remote.GistSourceClient
import com.netflixpro.tv.data.remote.StalkerClient
import com.netflixpro.tv.data.remote.StremioClient
import com.netflixpro.tv.data.remote.XtreamClient
import com.netflixpro.tv.data.repository.StreamResolver
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TvStremioClientAndResolverTest {

    private fun mockClient(handler: (okhttp3.Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    @Test
    fun `normalizes stremio scheme query parameters configure path and relative urls on tv`() {
        assertEquals(
            "https://pengu.uk/%7B%22auth_token%22%3A%22abc%22%7D/manifest.json",
            StremioClient.normalizeManifestUrl("stremio://pengu.uk/%7B%22auth_token%22%3A%22abc%22%7D/manifest.json")
        )

        val baseAndQuery = StremioClient.extractBaseAndQuery(
            "stremio://addon.example.com/cfg/manifest.json?token=secret123"
        )
        assertEquals("https://addon.example.com/cfg", baseAndQuery.first)
        assertEquals("token=secret123", baseAndQuery.second)
        assertEquals(
            "https://addon.example.com/cfg/stream/movie/tt1234567.json?token=secret123",
            StremioClient.resolveEndpointUrl(baseAndQuery, "/stream/movie/tt1234567.json")
        )

        assertEquals(
            "https://addon.example.com/play/movie.mkv",
            StremioClient.resolveMediaUrl("/play/movie.mkv", "https://addon.example.com/cfg")
        )
    }

    @Test
    fun `tv stremio client retries 503 with browser ua and keeps valid http streams`() = runBlocking {
        val attempts = AtomicInteger(0)
        val okHttp = mockClient { req ->
            if (attempts.incrementAndGet() == 1) {
                jsonResponse(req, 503, "")
            } else {
                val payload = """
                    {
                      "streams": [
                        {
                          "name": "PenguPlay 1080p",
                          "title": "Server 1 • 1080p WEB-DL\nTelegram @penguplay",
                          "url": "/play/stream_1080p.mkv",
                          "behaviorHints": {
                            "filename": "video.mkv",
                            "proxyHeaders": {
                              "request": {
                                "Referer": "https://pengu.uk/"
                              }
                            }
                          }
                        },
                        {
                          "name": "Donate",
                          "title": "Donate at ko-fi to support us",
                          "url": "https://ko-fi.com/pengu"
                        }
                      ]
                    }
                """.trimIndent()
                jsonResponse(req, 200, payload)
            }
        }

        val client = StremioClient(okHttp)
        val result = client.resolveStreamsWithStatus(
            addon = StremioAddonConfig("test_1", "PenguPlay", "stremio://pengu.uk/token/manifest.json"),
            imdbId = "tt27922706",
            tmdbId = 1233413,
            mediaType = MediaType.MOVIE,
            targetTitle = "Chhaava",
            targetYear = "2025"
        )

        assertEquals(2, attempts.get())
        assertEquals(1, result.streams.size)
        assertEquals("https://pengu.uk/play/stream_1080p.mkv", result.streams.first().url)
        assertEquals("https://pengu.uk/", result.streams.first().headers["Referer"])
    }

    @Test
    fun `tv stream resolver emits stremio without waiting behind slow xtream source`() = runBlocking {
        val slowXtreamClient = XtreamClient(
            mockClient { req ->
                Thread.sleep(5_500L)
                jsonResponse(req, 200, "[]")
            }
        )
        val fastStremioClient = StremioClient(
            mockClient { req ->
                jsonResponse(
                    req,
                    200,
                    """{"streams":[{"name":"Pengu FHD","title":"Server 1 • 1080p","url":"https://cdn.pengu.test/movie.mp4"}]}"""
                )
            }
        )
        val resolver = StreamResolver(slowXtreamClient, StalkerClient(), fastStremioClient)
        val bundle = GistProviderBundle(
            gistUrl = "test",
            xtreamAccounts = listOf(
                XtreamAccountConfig("xt1", "SlowXtream", "http://slow.xtream.test", "u", "p")
            ),
            stremioAddons = listOf(
                StremioAddonConfig("st1", "FastStremio", "https://fast.stremio.test/manifest.json")
            )
        )
        val item = MediaItem(
            id = "m1",
            tmdbId = 1233413,
            imdbId = "tt27922706",
            title = "Chhaava",
            releaseYear = "2025",
            mediaType = MediaType.MOVIE
        )

        var stremioReceivedMs = -1L
        val t0 = System.currentTimeMillis()
        resolver.resolveStreamsProgressively(item, item.imdbId, null, bundle, emptyList(), true)
            .collect { ev ->
                if (stremioReceivedMs < 0 && ev.newStreams.any { it.engine == SourceEngine.STREMIO }) {
                    stremioReceivedMs = System.currentTimeMillis() - t0
                }
            }

        assertTrue("Expected Stremio stream to arrive", stremioReceivedMs >= 0L)
        assertTrue(
            "Expected Stremio within 5s despite slow Xtream, took ${stremioReceivedMs}ms",
            stremioReceivedMs < 5_000L
        )
    }
}
