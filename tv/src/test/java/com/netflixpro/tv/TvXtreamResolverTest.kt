package com.netflixpro.tv

import com.netflixpro.tv.data.local.SettingsDataStore
import com.netflixpro.tv.data.model.CatalogTaxonomy
import com.netflixpro.tv.data.model.EpisodeInfo
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.data.remote.GistSourceClient
import com.netflixpro.tv.data.remote.NetworkClients
import com.netflixpro.tv.data.remote.SoapFilter
import com.netflixpro.tv.data.remote.StalkerClient
import com.netflixpro.tv.data.remote.StreamMatcher
import com.netflixpro.tv.data.remote.StremioClient
import com.netflixpro.tv.data.remote.XtreamClient
import com.netflixpro.tv.data.repository.StreamResolver
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TvXtreamResolverTest {

    @Test
    fun `stream matcher basic sanity`() {
        val score = StreamMatcher.scoreCandidate(
            candidateRawName = "IN - Chhaava (2025) [Hindi]",
            targetTitle = "Chhaava",
            targetYear = "2025"
        )
        assertTrue("Expected high score for Chhaava, got $score", score >= 90)
    }

    @Test
    fun `multi-season series with newer season year still matches`() {
        val score = StreamMatcher.scoreCandidate(
            candidateRawName = "IN - Mirzapur (2024) [Hindi]",
            candidateYear = "2024",
            targetTitle = "Mirzapur",
            targetYear = "2018",
            isSeries = true
        )
        assertTrue("Expected high score for multi-season series, got $score", score >= 90)
    }

    @Test
    fun `extract credentials from pasted xtream m3u url`() {
        val parsed = XtreamClient.extractCredentialsFromUrl(
            "http://example-iptv.test:8080/get.php?username=demoUser&password=demoPass&type=m3u_plus"
        )
        assertNotNull(parsed)
        assertEquals("http://example-iptv.test:8080", parsed?.first)
        assertEquals("demoUser", parsed?.second)
        assertEquals("demoPass", parsed?.third)
    }

    @Test
    fun `compiled target preserves typo and acronym matching at high speed`() {
        val chhaavaTarget = StreamMatcher.compileTarget("Chhaava", "Chhaava", "2025")
        assertTrue(StreamMatcher.scoreCandidate("IN - Chhaava (2025) [Hindi]", "2025", null, chhaavaTarget) >= 90)
        assertTrue(StreamMatcher.scoreCandidate("IN - Chaava (2025) [Hindi]", "2025", null, chhaavaTarget) >= 85)

        val kgfTarget = StreamMatcher.compileTarget("K.G.F: Chapter 2", "K.G.F: Chapter 2", "2022")
        assertTrue(StreamMatcher.scoreCandidate("IN - K G F 2 (2022) Hindi", "2022", null, kgfTarget) >= 85)

        val t0 = System.currentTimeMillis()
        var nonMatchHits = 0
        for (i in 0 until 50_000) {
            if (StreamMatcher.scoreCandidate("EN - Unrelated Movie Title #$i (2023)", "2023", null, chhaavaTarget) > 0) {
                nonMatchHits++
            }
        }
        val elapsedMs = System.currentTimeMillis() - t0
        assertEquals(0, nonMatchHits)
        assertTrue("Expected 50,000 non-matches to scan in < 1500ms, took ${elapsedMs}ms", elapsedMs < 1500L)
    }

    @Test
    fun `soap filter blocks indian daily soaps but preserves genuine hindi ott web series`() {
        // Daily soaps MUST be blocked even when TMDB only tags them as Drama (18) or Comedy (35)
        assertTrue(SoapFilter.isSoapShow("Anupamaa", genreIds = listOf(18), originCountry = listOf("IN"), originalLanguage = "hi"))
        assertTrue(SoapFilter.isSoapShow("Taarak Mehta Ka Ooltah Chashmah", genreIds = listOf(35), originCountry = listOf("IN"), originalLanguage = "hi"))
        assertTrue(SoapFilter.isSoapShow("CID", genreIds = listOf(80, 18), originCountry = listOf("IN"), originalLanguage = "hi"))
        assertTrue(SoapFilter.isSoapShow("Bhabiji Ghar Par Hain!", genreIds = listOf(35), originCountry = listOf("IN"), originalLanguage = "hi"))
        assertTrue(SoapFilter.isSoapShow("Some Family Serial", genreIds = listOf(18, 10751), originCountry = listOf("IN"), originalLanguage = "hi", strictIndianWebSeriesOnly = true))
        assertTrue(SoapFilter.isBroadcastSerialDetails(listOf(237), listOf("StarPlus"), 1200, "Scripted"))
        assertTrue(SoapFilter.isBroadcastSerialDetails(emptyList(), emptyList(), 150, "Scripted"))

        // Real Hindi OTT Web Series MUST be preserved
        assertFalse(SoapFilter.isSoapShow("Mirzapur", genreIds = listOf(80, 18, 10759), originCountry = listOf("IN"), originalLanguage = "hi", strictIndianWebSeriesOnly = true))
        assertFalse(SoapFilter.isSoapShow("Panchayat", genreIds = listOf(35, 18), originCountry = listOf("IN"), originalLanguage = "hi", strictIndianWebSeriesOnly = true))
        assertFalse(SoapFilter.isSoapShow("Scam 1992: The Harshad Mehta Story", genreIds = listOf(80, 18), originCountry = listOf("IN"), originalLanguage = "hi", strictIndianWebSeriesOnly = true))
        assertFalse(SoapFilter.isSoapShow("Aashram", genreIds = listOf(80, 18), originCountry = listOf("IN"), originalLanguage = "hi", strictIndianWebSeriesOnly = true))
        assertFalse(SoapFilter.isBroadcastSerialDetails(listOf(1024), listOf("Amazon"), 29, "Scripted"))
        // Words containing 'cid' substring must NOT false-positive
        assertFalse(SoapFilter.isSoapShow("Accidental Witness", genreIds = listOf(80, 9648), originCountry = listOf("IN"), originalLanguage = "hi", strictIndianWebSeriesOnly = true))

        // Verify key Indian OTT platforms exist in CatalogTaxonomy (SonyLIV, ZEE5, Prime, MX Player)
        val ids = CatalogTaxonomy.ottPlatforms.map { it.id }.toSet()
        assertTrue(119 in ids) // Prime Video
        assertTrue(237 in ids) // SonyLIV
        assertTrue(232 in ids) // ZEE5
        assertTrue(515 in ids) // MX Player
    }

    @Test
    fun `optional live tv gist diagnostic`() = runBlocking {
        if (System.getenv("DIAG_TV_GIST") != "1") return@runBlocking
        val gistClient = GistSourceClient()
        val bundle = gistClient.fetchBundle(SettingsDataStore.DEFAULT_GIST_URL)
        println("TV_DIAG_GIST: err=${bundle.error}, xtream=${bundle.xtreamAccounts.size}, stalker=${bundle.stalkerPortals.size}, stremio=${bundle.stremioAddons.size}")
        bundle.xtreamAccounts.forEachIndexed { idx, a ->
            println("  XT[$idx]: name=${a.name} url=${a.baseUrl} user=${a.username}")
        }

        val xtreamClient = XtreamClient()
        val resolver = StreamResolver(xtreamClient, StalkerClient(), StremioClient())

        val testItems = listOf(
            MediaItem(id = "m1", tmdbId = 1233413, imdbId = "tt27922706", title = "Chhaava", originalTitle = "Chhaava", originalLanguage = "hi", releaseYear = "2025", mediaType = MediaType.MOVIE) to null,
            MediaItem(id = "m2", tmdbId = 857598, imdbId = "tt16539454", title = "Pushpa 2: The Rule", originalTitle = "పుష్ప 2: ది రూల్", originalLanguage = "te", releaseYear = "2024", mediaType = MediaType.MOVIE) to null,
            // Deliberately pass episode = null for Mirzapur to verify TV S1E1 fallback resolves Xtream series!
            MediaItem(id = "s1", tmdbId = 84105, imdbId = "tt6473300", title = "Mirzapur", originalTitle = "Mirzapur", originalLanguage = "hi", releaseYear = "2018", mediaType = MediaType.SERIES) to null,
            MediaItem(id = "s2", tmdbId = 101352, imdbId = "tt12004706", title = "Panchayat", originalTitle = "Panchayat", originalLanguage = "hi", releaseYear = "2020", mediaType = MediaType.SERIES) to EpisodeInfo("e2", 1, 1, "Gram Panchayat Phulera"),
            MediaItem(id = "s6", tmdbId = 66732, imdbId = "tt4574334", title = "Stranger Things", originalTitle = "Stranger Things", originalLanguage = "en", releaseYear = "2016", mediaType = MediaType.SERIES) to EpisodeInfo("e6", 1, 1, "Chapter One")
        )

        val playerHttp = NetworkClients.createPlayerHttpClient()
        for ((item, ep) in testItems) {
            val t0 = System.currentTimeMillis()
            val events = resolver.resolveStreamsProgressively(item, item.imdbId, ep, bundle, emptyList(), true).toList()
            val firstStremioEventIdx = events.indexOfFirst { ev -> ev.newStreams.any { it.engine == SourceEngine.STREMIO } }
            val lastIptvEventIdx = events.indexOfLast { ev ->
                ev.newStreams.any { it.engine == SourceEngine.XTREAM || it.engine == SourceEngine.STALKER }
            }
            if (firstStremioEventIdx >= 0 && lastIptvEventIdx >= 0) {
                assertTrue(
                    "PHASE ORDER VIOLATION for ${item.title}: lastIptvEventIdx=$lastIptvEventIdx >= firstStremioEventIdx=$firstStremioEventIdx",
                    lastIptvEventIdx < firstStremioEventIdx
                )
            }
            val streams = StreamResolver.sortStreams(events.flatMap { it.newStreams }.distinctBy { it.url }, true)
            val xtStreams = streams.filter { it.engine == SourceEngine.XTREAM }
            val stStreams = streams.filter { it.engine == SourceEngine.STREMIO }
            println("TV_DIAG_ITEM[${item.mediaType}:${item.title}]: total=${streams.size} (xtream=${xtStreams.size}, stremio=${stStreams.size}) order(lastIptv=$lastIptvEventIdx, firstStremio=$firstStremioEventIdx) ms=${System.currentTimeMillis() - t0}")
            xtStreams.take(3).forEach { s ->
                println("   XT -> [${s.languageLabel}|hi=${s.isHindiPriority}|score=${s.matchScore}] ${s.title} | ${s.sourceName}")
            }
            // Probe first Xtream URL for actual HTTP playability
            xtStreams.firstOrNull()?.let { s ->
                runCatching {
                    val rb = Request.Builder().url(s.url).header("Range", "bytes=0-2047")
                    s.headers.forEach { (k, v) -> rb.header(k, v) }
                    playerHttp.newCall(rb.build()).execute().use { r ->
                        println("   XT_PROBE: code=${r.code} type=${r.header("Content-Type")} len=${r.header("Content-Length")}")
                    }
                }.onFailure { e ->
                    println("   XT_PROBE_ERR: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }
    }
}
