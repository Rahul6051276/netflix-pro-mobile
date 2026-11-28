package com.netflixpro.tv

import com.netflixpro.tv.data.model.StalkerPortalConfig
import com.netflixpro.tv.data.remote.StalkerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvStalkerClientTest {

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
        assertFalse(endpoints.any { it.contains("/c/c/") })
    }

    @Test
    fun normalizeMacAndExtractPlayableUrl_workAcrossPortalFormats() {
        assertEquals("00:1B:79:45:41:2C", StalkerClient.normalizeMacAddress("00-1b-79-45-41-2c"))
        assertEquals("00:1B:79:45:41:2C", StalkerClient.normalizeMacAddress("001b7945412c"))

        assertEquals(
            "http://line.tivi-ott.net/movie/777.mp4?play_token=tok1",
            StalkerClient.extractPlayableUrl(
                "ffmpeg http://line.tivi-ott.net/movie/777.mp4?play_token=tok1",
                "http://line.tivi-ott.net"
            )
        )
        assertEquals(
            "http://line.tivi-ott.net/movie/888.mkv?play_token=tok2",
            StalkerClient.extractPlayableUrl(
                "ffrt /movie/888.mkv?play_token=tok2",
                "http://line.tivi-ott.net"
            )
        )
        assertNull(
            StalkerClient.extractPlayableUrl(
                "ffmpeg http://127.0.0.1:8080/ch/1",
                "http://line.tivi-ott.net"
            )
        )

        val norm = StalkerClient.normalizePortalConfig(
            StalkerPortalConfig(
                id = "tv_p1",
                name = "TV Stalker",
                portalUrl = "line.tivi-ott.net:80/c/index.html",
                macAddress = "00-1b-79-45-41-2c"
            )
        )
        assertEquals("http://line.tivi-ott.net:80/c", norm.portalUrl)
        assertEquals("00:1B:79:45:41:2C", norm.macAddress)
    }
}
