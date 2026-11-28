package com.example

import com.example.data.model.StalkerPortalConfig
import com.example.data.remote.StalkerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StalkerClientTest {

    @Test
    fun buildCandidateEndpoints_handlesStandardRootCPath() {
        val endpoints = StalkerClient.buildCandidateEndpoints("http://line.tivi-ott.net:80/c/")
        assertTrue(endpoints.isNotEmpty())
        assertEquals("http://line.tivi-ott.net/portal.php", endpoints[0])
        assertEquals("http://line.tivi-ott.net/server/load.php", endpoints[1])
        assertTrue(endpoints.contains("http://line.tivi-ott.net/stalker_portal/server/load.php"))
        assertFalse(endpoints.any { it.contains("/c/c/") })
    }

    @Test
    fun buildCandidateEndpoints_handlesStalkerPortalSubpath() {
        val endpoints = StalkerClient.buildCandidateEndpoints("http://example.com:8080/stalker_portal/c/")
        assertEquals("http://example.com:8080/stalker_portal/server/load.php", endpoints[0])
        assertEquals("http://example.com:8080/stalker_portal/portal.php", endpoints[1])
        assertTrue(endpoints.contains("http://example.com:8080/portal.php"))
        assertFalse(endpoints.any { it.contains("/c/c/") })
    }

    @Test
    fun buildCandidateEndpoints_preservesDirectPhpEndpoint() {
        val endpoints = StalkerClient.buildCandidateEndpoints("http://demo.panel.tv:25461/portal.php")
        assertEquals("http://demo.panel.tv:25461/portal.php", endpoints[0])
        assertTrue(endpoints.contains("http://demo.panel.tv:25461/server/load.php"))
    }

    @Test
    fun normalizePortalUrl_addsSchemeAndStripsIndexHtml() {
        assertEquals(
            "http://line.tivi-ott.net:80/c",
            StalkerClient.normalizePortalUrl("  line.tivi-ott.net:80/c/index.html ")
        )
        assertEquals(
            "http://line.tivi-ott.net:80/c/",
            StalkerClient.buildRefererUrl("http://line.tivi-ott.net:80/c/")
        )
    }

    @Test
    fun normalizeMacAddress_normalizesDashesLowercaseAndCompactHex() {
        assertEquals("00:1B:79:45:41:2C", StalkerClient.normalizeMacAddress("00-1b-79-45-41-2c"))
        assertEquals("00:1B:79:45:41:2C", StalkerClient.normalizeMacAddress("001b7945412c"))
        assertEquals("00:1B:79:45:41:2C", StalkerClient.normalizeMacAddress(" 00:1B:79:45:41:2C "))
    }

    @Test
    fun extractPlayableUrl_handlesFfmpegFfrtAutoRelativeAndRejectsLocalhost() {
        assertEquals(
            "http://line.tivi-ott.net/movie/12345.mp4?play_token=abc123",
            StalkerClient.extractPlayableUrl(
                "ffmpeg http://line.tivi-ott.net/movie/12345.mp4?play_token=abc123",
                "http://line.tivi-ott.net"
            )
        )
        assertEquals(
            "http://cdn.example.net:8080/live/stream.ts",
            StalkerClient.extractPlayableUrl(
                "ffrt3 http://cdn.example.net:8080/live/stream.ts",
                "http://line.tivi-ott.net"
            )
        )
        assertEquals(
            "http://edge.example.net/vod/film.mkv",
            StalkerClient.extractPlayableUrl(
                "auto http://edge.example.net/vod/film.mkv",
                "http://line.tivi-ott.net"
            )
        )
        assertEquals(
            "http://line.tivi-ott.net/movie/9988.mp4?play_token=xyz",
            StalkerClient.extractPlayableUrl(
                "ffmpeg /movie/9988.mp4?play_token=xyz",
                "http://line.tivi-ott.net"
            )
        )
        assertNull(
            StalkerClient.extractPlayableUrl(
                "ffmpeg http://localhost/ch/123",
                "http://line.tivi-ott.net"
            )
        )
        assertNull(
            StalkerClient.extractPlayableUrl(
                "/media/file_55123.mpg",
                "http://line.tivi-ott.net"
            )
        )
    }

    @Test
    fun normalizePortalConfig_cleansUrlAndMac() {
        val raw = StalkerPortalConfig(
            id = "p1",
            name = "Test",
            portalUrl = "line.tivi-ott.net:80/c/",
            macAddress = "00-1b-79-45-41-2c"
        )
        val norm = StalkerClient.normalizePortalConfig(raw)
        assertEquals("http://line.tivi-ott.net:80/c", norm.portalUrl)
        assertEquals("00:1B:79:45:41:2C", norm.macAddress)
    }
}
