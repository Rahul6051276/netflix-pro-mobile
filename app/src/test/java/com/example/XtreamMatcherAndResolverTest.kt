package com.example

import com.example.data.model.SourceEngine
import com.example.data.model.XtreamAccountConfig
import com.example.data.remote.NetworkClients
import com.example.data.remote.StreamMatcher
import com.example.data.remote.XtreamClient
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class XtreamMatcherAndResolverTest {

    @Test
    fun `stream matcher normalizes prefixes tags and avoids false hindi dubbed badges`() {
        assertEquals("pushpa 2 the rule", StreamMatcher.cleanTitle("IN - Pushpa 2: The Rule (2024) [Hindi Dubbed] 4K"))
        assertEquals("kgf 2", StreamMatcher.cleanTitle("S.I. - K.G.F: Chapter 2 (2022) [HIN]"))
        assertEquals("1917", StreamMatcher.cleanTitle("EN - 1917 (2019) 1080p WEB-DL"))

        val scoreExact = StreamMatcher.scoreCandidate(
            candidateRawName = "IN - Pushpa 2: The Rule (2024) [HIN DUB]",
            targetTitle = "Pushpa 2: The Rule",
            targetYear = "2024"
        )
        assertTrue("Expected high match score, got $scoreExact", scoreExact >= 90)

        // Ensure Tamil Dubbed is NOT falsely tagged as Hindi Dubbed
        val tamilDub = StreamMatcher.buildScoredStream(
            id = "1",
            rawTitle = "Avengers Endgame (2019) [Tamil Dubbed]",
            url = "http://example.com/movie/u/p/1.mp4",
            engine = SourceEngine.XTREAM,
            sourceName = "Test",
            categoryName = "Tamil Dubbed Movies",
            matchScore = 95,
            preferHindi = true,
            originalLanguage = "en"
        )
        assertFalse("Tamil Dubbed must not get Hindi priority", tamilDub.isHindiPriority)
        assertEquals("Tamil Dubbed", tamilDub.languageLabel)

        val hindiDub = StreamMatcher.buildScoredStream(
            id = "2",
            rawTitle = "Avengers Endgame (2019) [Hindi Dubbed]",
            url = "http://example.com/movie/u/p/2.mp4",
            engine = SourceEngine.XTREAM,
            sourceName = "Test",
            categoryName = "Hollywood Hindi Dubbed",
            matchScore = 95,
            preferHindi = true,
            originalLanguage = "en"
        )
        assertTrue("Hindi Dubbed must get Hindi priority", hindiDub.isHindiPriority)
        assertEquals("Hindi Dubbed", hindiDub.languageLabel)
        assertTrue(hindiDub.priorityScore > tamilDub.priorityScore)

        // Ensure short single-word titles do not falsely match unrelated words or prefixed titles
        assertEquals(
            "Japan must not match Jawan",
            0,
            StreamMatcher.scoreCandidate("Japan (2023)", targetTitle = "Jawan", targetYear = "2023")
        )
        assertEquals(
            "My Animal must not match Animal",
            0,
            StreamMatcher.scoreCandidate("EN ★ My Animal - 2023 [4K]", targetTitle = "Animal", targetYear = "2023")
        )
        assertEquals(
            "The Animal Kingdom must not match Animal",
            0,
            StreamMatcher.scoreCandidate("The Animal Kingdom (2023)", targetTitle = "Animal", targetYear = "2023")
        )

        // Ensure clean FHD/Hindi ranks above CAM rips
        val cleanPushpa = StreamMatcher.buildScoredStream(
            id = "3",
            rawTitle = "Pushpa 2 - The Rule (2024) (Hindi)",
            url = "http://example.com/movie/u/p/3.mp4",
            engine = SourceEngine.XTREAM,
            sourceName = "Test",
            categoryName = "SOUTH INDIAN | HINDI DUBBED",
            matchScore = 99,
            preferHindi = true,
            originalLanguage = "te"
        )
        val camPushpa = StreamMatcher.buildScoredStream(
            id = "4",
            rawTitle = "Pushpa 2 - The Rule (2024) (Hindi) (CAM)",
            url = "http://example.com/movie/u/p/4.mp4",
            engine = SourceEngine.XTREAM,
            sourceName = "Test",
            categoryName = "SOUTH INDIAN | HINDI DUBBED CAM",
            matchScore = 99,
            preferHindi = true,
            originalLanguage = "te"
        )
        assertTrue("Clean stream must rank above CAM rip", cleanPushpa.priorityScore > camPushpa.priorityScore)

        // Ensure MULTI-SUB English stream is not falsely flagged as Hindi Dual Audio
        val multiSubEn = StreamMatcher.buildScoredStream(
            id = "5",
            rawTitle = "EN ★ Deadpool & Wolverine - 2024 [FHD]",
            url = "http://example.com/movie/u/p/5.mp4",
            engine = SourceEngine.XTREAM,
            sourceName = "Test",
            categoryName = "EN ✪ MULTI-SUB [2025/2026]",
            matchScore = 99,
            preferHindi = true,
            originalLanguage = "en"
        )
        assertFalse("MULTI-SUB must not be flagged as Hindi Dual Audio", multiSubEn.isHindiPriority)
    }

    @Test
    fun `optional live xtream diagnostic when env vars are set`() = runBlocking {
        val url = System.getenv("XTREAM_TEST_URL")?.trim().orEmpty()
        val user = System.getenv("XTREAM_TEST_USER")?.trim().orEmpty()
        val pass = System.getenv("XTREAM_TEST_PASS")?.trim().orEmpty()
        if (url.isBlank() || user.isBlank() || pass.isBlank()) {
            println("XTREAM_DIAG: skipped (env vars not set)")
            return@runBlocking
        }

        val cleanBase = XtreamClient.normalizeBaseUrl(url)
        val http = NetworkClients.withTimeouts(connectSeconds = 12, readSeconds = 35)

        // 1. Check account auth & server_info
        val authUrl = "$cleanBase/player_api.php?username=$user&password=$pass"
        val authReq = Request.Builder()
            .url(authUrl)
            .header("User-Agent", XtreamClient.PRIMARY_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        runCatching {
            http.newCall(authReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                println("XTREAM_DIAG_AUTH: code=${resp.code}, finalUrl=${resp.request.url}, body=${body.take(800)}")
            }
        }.onFailure { e ->
            println("XTREAM_DIAG_AUTH_ERR: ${e.javaClass.simpleName}: ${e.message}")
        }

        // 2. Check VOD categories
        val catUrl = "$cleanBase/player_api.php?username=$user&password=$pass&action=get_vod_categories"
        runCatching {
            val req = Request.Builder().url(catUrl).header("User-Agent", XtreamClient.PRIMARY_USER_AGENT).build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                println("XTREAM_DIAG_VOD_CATS: code=${resp.code}, len=${body.length}, sample=${body.take(800)}")
            }
        }.onFailure { e ->
            println("XTREAM_DIAG_VOD_CATS_ERR: ${e.javaClass.simpleName}: ${e.message}")
        }

        // 3. Check Series categories
        val sCatUrl = "$cleanBase/player_api.php?username=$user&password=$pass&action=get_series_categories"
        runCatching {
            val req = Request.Builder().url(sCatUrl).header("User-Agent", XtreamClient.PRIMARY_USER_AGENT).build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                println("XTREAM_DIAG_SERIES_CATS: code=${resp.code}, len=${body.length}, sample=${body.take(600)}")
            }
        }.onFailure { e ->
            println("XTREAM_DIAG_SERIES_CATS_ERR: ${e.javaClass.simpleName}: ${e.message}")
        }

        // 4. Test actual XtreamClient resolution for real movies
        val client = XtreamClient()
        val account = XtreamAccountConfig(
            id = "diag",
            name = "DiagXtream",
            baseUrl = cleanBase,
            username = user,
            password = pass
        )
        val t0 = System.currentTimeMillis()
        val sampleCatalog = client.fetchCatalogItems(account, limitPerType = 5)
        println("XTREAM_DIAG_CATALOG: count=${sampleCatalog.size}, ms=${System.currentTimeMillis() - t0}, titles=${sampleCatalog.map { "${it.mediaType}:${it.originalTitle}(${it.releaseYear})" }}")

        val testTargets = listOf(
            Triple("Jawan", "2023", "hi"),
            Triple("Animal", "2023", "hi"),
            Triple("Pushpa 2: The Rule", "2024", "te"),
            Triple("Deadpool & Wolverine", "2024", "en")
        )
        var firstStreamUrl: String? = null
        var firstStreamHeaders: Map<String, String> = emptyMap()
        for ((title, year, lang) in testTargets) {
            val start = System.currentTimeMillis()
            val streams = client.resolveMovieStreams(
                account = account,
                title = title,
                originalTitle = title,
                year = year,
                tmdbId = null,
                preferHindi = true,
                originalLanguage = lang
            )
            println("XTREAM_DIAG_MOVIE[$title]: count=${streams.size}, ms=${System.currentTimeMillis() - start}")
            streams.forEach { s ->
                println("   -> [${s.languageLabel}|hi=${s.isHindiPriority}|score=${s.matchScore}|pri=${s.priorityScore}] ${s.title} | cat=${s.categoryName} | url=${s.url.replace(pass, "***")}")
                if (firstStreamUrl == null) {
                    firstStreamUrl = s.url
                    firstStreamHeaders = s.headers
                }
            }
        }

        // 5. Test Series resolution
        val sStart = System.currentTimeMillis()
        val seriesStreams = client.resolveSeriesEpisodeStreams(
            account = account,
            title = "Mirzapur",
            originalTitle = "Mirzapur",
            year = "2018",
            tmdbId = null,
            seasonNumber = 1,
            episodeNumber = 1,
            preferHindi = true,
            originalLanguage = "hi"
        )
        println("XTREAM_DIAG_SERIES[Mirzapur S01E01]: count=${seriesStreams.size}, ms=${System.currentTimeMillis() - sStart}")
        seriesStreams.take(3).forEach { s ->
            println("   -> [${s.languageLabel}|hi=${s.isHindiPriority}|score=${s.matchScore}] ${s.title} | cat=${s.categoryName} | url=${s.url.replace(pass, "***")}")
        }

        // 6. Test actual video playback HTTP response (single 4KB Range request, closed immediately)
        firstStreamUrl?.let { mediaUrl ->
            runCatching {
                val playerHttp = NetworkClients.createPlayerHttpClient()
                val reqBuilder = Request.Builder()
                    .url(mediaUrl)
                    .header("Range", "bytes=0-4095")
                firstStreamHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
                playerHttp.newCall(reqBuilder.build()).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty()
                    val contentLength = resp.header("Content-Length").orEmpty()
                    val contentRange = resp.header("Content-Range").orEmpty()
                    val bytes = resp.body?.bytes() ?: ByteArray(0)
                    val hexHead = bytes.take(12).joinToString(" ") { "%02X".format(it) }
                    println("XTREAM_DIAG_PLAYBACK_PROBE: code=${resp.code}, finalHost=${resp.request.url.host}, type=$contentType, len=$contentLength, range=$contentRange, readBytes=${bytes.size}, hexHead=$hexHead")
                }
            }.onFailure { e ->
                println("XTREAM_DIAG_PLAYBACK_PROBE_ERR: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        Unit
    }

    @Test
    fun `optional live gist xtream diagnostic when DIAG_GIST is set`() = runBlocking {
        if (System.getenv("DIAG_GIST") != "1") return@runBlocking
        val gistClient = com.example.data.remote.GistSourceClient()
        val bundle = gistClient.fetchBundle(com.example.data.local.SettingsDataStore.DEFAULT_GIST_URL)
        println("GIST_DIAG: error=${bundle.error}, xtream=${bundle.xtreamAccounts.size}, stalker=${bundle.stalkerPortals.size}, stremio=${bundle.stremioAddons.size}")
        val http = NetworkClients.withTimeouts(connectSeconds = 10, readSeconds = 30)
        val xtreamClient = XtreamClient()
        bundle.xtreamAccounts.forEachIndexed { idx, acc ->
            val cleanBase = XtreamClient.normalizeBaseUrl(acc.baseUrl)
            val authUrl = "$cleanBase/player_api.php?username=${acc.username}&password=${acc.password}"
            val authResp = runCatching {
                val req = Request.Builder().url(authUrl).header("User-Agent", XtreamClient.PRIMARY_USER_AGENT).build()
                http.newCall(req).execute().use { r -> "code=${r.code} body=${r.body?.string().orEmpty().take(350)}" }
            }.getOrElse { "ERR=${it.javaClass.simpleName}:${it.message}" }
            println("GIST_XTREAM[$idx] name=${acc.name} base=$cleanBase -> $authResp")
            if (authResp.contains("\"auth\":1") || authResp.contains("\"auth\":\"1\"")) {
                val t0 = System.currentTimeMillis()
                val sample = xtreamClient.fetchCatalogItems(acc, limitPerType = 4)
                println("   ACTIVE_CATALOG: count=${sample.size}, ms=${System.currentTimeMillis() - t0}, sample=${sample.map { "${it.mediaType}:${it.originalTitle}" }}")
                val testMovies = listOf(
                    Triple("Jawan", "2023", "hi"),
                    Triple("Animal", "2023", "hi"),
                    Triple("Pushpa 2: The Rule", "2024", "te"),
                    Triple("Stree 2", "2024", "hi"),
                    Triple("Deadpool & Wolverine", "2024", "en")
                )
                for ((title, year, lang) in testMovies) {
                    val ms0 = System.currentTimeMillis()
                    val found = xtreamClient.resolveMovieStreams(acc, title, title, year, null, true, lang)
                    println("   MOVIE[$title]: count=${found.size}, ms=${System.currentTimeMillis() - ms0}")
                    found.take(3).forEach { s ->
                        println("      -> [${s.languageLabel}|hi=${s.isHindiPriority}|score=${s.matchScore}|verified=${s.isVerifiedReachable}] ${s.title} | cat=${s.categoryName}")
                    }
                }
            }
        }
    }
}
