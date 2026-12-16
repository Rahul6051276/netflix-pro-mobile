package com.example

import com.example.data.model.GistProviderBundle
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.SourceEngine
import com.example.data.model.StremioAddonConfig
import com.example.data.model.XtreamAccountConfig
import com.example.data.remote.GistSourceClient
import com.example.data.remote.StalkerClient
import com.example.data.remote.StremioClient
import com.example.data.remote.XtreamClient
import com.example.data.repository.StreamResolver
import kotlinx.coroutines.flow.toList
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
class StremioClientAndResolverTest {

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
    fun `normalizes stremio scheme query parameters configure path and relative urls`() {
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

        val configureBase = StremioClient.extractBaseAndQuery("https://addon.example.com/user1/configure")
        assertEquals("https://addon.example.com/user1", configureBase.first)

        assertEquals(
            "https://addon.example.com/play/movie.mkv",
            StremioClient.resolveMediaUrl("/play/movie.mkv", "https://addon.example.com/user1")
        )
    }

    @Test
    fun `retries on 503 with browser ua and keeps valid http addon streams with footer keywords`() = runBlocking {
        val attempts = AtomicInteger(0)
        val okHttp = mockClient { req ->
            val attempt = attempts.incrementAndGet()
            if (attempt == 1) {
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
                        },
                        {
                          "name": "Wrong Movie",
                          "title": "Unrelated Movie 2020 1080p",
                          "url": "https://cdn.example.com/wrong.mkv",
                          "behaviorHints": {
                            "filename": "Unrelated.Movie.2020.1080p.WEB-DL.mkv"
                          }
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
        val stream = result.streams.first()
        assertEquals("https://pengu.uk/play/stream_1080p.mkv", stream.url)
        assertEquals("https://pengu.uk/", stream.headers["Referer"])
    }

    @Test
    fun `reports clear diagnostic when addon only returns torrent infoHash entries`() = runBlocking {
        val okHttp = mockClient { req ->
            jsonResponse(
                req,
                200,
                """{"streams":[{"name":"Torrentio 4K","title":"Chhaava.2025.2160p","infoHash":"deadbeef123456"}]}"""
            )
        }
        val client = StremioClient(okHttp)
        val result = client.resolveStreamsWithStatus(
            addon = StremioAddonConfig("t_1", "Torrentio", "https://torrentio.example.com/manifest.json"),
            imdbId = "tt27922706",
            mediaType = MediaType.MOVIE
        )
        assertTrue(result.streams.isEmpty())
        assertTrue(
            "Expected torrent diagnostic note, got: ${result.diagnosticNote}",
            result.diagnosticNote.contains("torrent", ignoreCase = true)
        )
    }

    @Test
    fun `gist client extracts stremio host and stremio scheme entries`() {
        val json = """
            {
              "stremio_addons": [
                {
                  "name": "Host Addon",
                  "host": "addon.host.test/manifest.json"
                },
                "stremio://scheme.host.test/token123/manifest.json"
              ]
            }
        """.trimIndent()
        val bundle = GistSourceClient().parseProviderJson("test", json)
        assertEquals(2, bundle.stremioAddons.size)
        assertEquals("https://addon.host.test/manifest.json", bundle.stremioAddons[0].manifestUrl)
        assertEquals("https://scheme.host.test/token123/manifest.json", bundle.stremioAddons[1].manifestUrl)
    }

    @Test
    fun `stream resolver emits stremio without waiting full timeout behind slow xtream source`() = runBlocking {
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
