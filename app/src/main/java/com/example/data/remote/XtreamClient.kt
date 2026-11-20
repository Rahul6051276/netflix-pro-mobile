package com.example.data.remote

import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.ResolvedStream
import com.example.data.model.SeasonInfo
import com.example.data.model.SourceEngine
import com.example.data.model.XtreamAccountConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Full Xtream Codes IPTV engine supporting VOD movies, Series, Seasons/Episodes,
 * category-aware Hindi / Hindi Dubbed priority matching via StreamMatcher, and catalog fallback.
 */
class XtreamClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val vodCache = mutableMapOf<String, Pair<Long, JSONArray>>()
    private val seriesCache = mutableMapOf<String, Pair<Long, JSONArray>>()
    private val vodCatCache = mutableMapOf<String, Pair<Long, Map<String, String>>>()
    private val seriesCatCache = mutableMapOf<String, Pair<Long, Map<String, String>>>()
    private val cacheTtlMs = TimeUnit.MINUTES.toMillis(15)

    suspend fun fetchCatalogItems(
        account: XtreamAccountConfig,
        limitPerType: Int = 25
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<MediaItem>()

        val vods = fetchVodArray(account)
        if (vods != null) {
            for (i in 0 until minOf(vods.length(), limitPerType)) {
                val obj = vods.optJSONObject(i) ?: continue
                val streamId = obj.optString("stream_id").ifBlank { obj.optInt("stream_id", 0).toString() }
                val name = obj.optString("name").trim()
                if (name.isBlank() || streamId == "0") continue
                val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }
                val poster = obj.optString("stream_icon").takeIf { it.startsWith("http") }
                val directUrl = buildMovieStreamUrl(account, streamId, ext)
                results.add(
                    MediaItem(
                        id = "xtream_m_${account.id.hashCode()}_$streamId",
                        tmdbId = obj.optString("tmdb").toIntOrNull() ?: obj.optString("tmdb_id").toIntOrNull(),
                        title = StreamMatcher.cleanTitle(name).replaceFirstChar { it.uppercase() }.ifBlank { name },
                        originalTitle = name,
                        overview = "Available directly via ${account.name} (Xtream IPTV).",
                        posterUrl = poster,
                        backdropUrl = poster,
                        releaseYear = StreamMatcher.extractYear(name),
                        rating = obj.optString("rating").toDoubleOrNull() ?: 7.5,
                        mediaType = MediaType.MOVIE,
                        sourceTag = "XTREAM",
                        directStreamUrl = directUrl,
                        directSourceId = account.id,
                        directStreamId = streamId,
                        directExtension = ext,
                        directXtreamUrl = account.baseUrl,
                        directXtreamUser = account.username,
                        directXtreamPass = account.password
                    )
                )
            }
        }

        val seriesArr = fetchSeriesArray(account)
        if (seriesArr != null) {
            for (i in 0 until minOf(seriesArr.length(), limitPerType)) {
                val obj = seriesArr.optJSONObject(i) ?: continue
                val seriesId = obj.optString("series_id").ifBlank { obj.optInt("series_id", 0).toString() }
                val name = obj.optString("name").trim()
                if (name.isBlank() || seriesId == "0") continue
                val poster = obj.optString("cover").takeIf { it.startsWith("http") }
                results.add(
                    MediaItem(
                        id = "xtream_s_${account.id.hashCode()}_$seriesId",
                        tmdbId = obj.optString("tmdb").toIntOrNull() ?: obj.optString("tmdb_id").toIntOrNull(),
                        title = StreamMatcher.cleanTitle(name).replaceFirstChar { it.uppercase() }.ifBlank { name },
                        originalTitle = name,
                        overview = obj.optString("plot").ifBlank { "Series on ${account.name} (Xtream IPTV)." },
                        posterUrl = poster,
                        backdropUrl = poster,
                        releaseYear = obj.optString("releaseDate").take(4).ifBlank { StreamMatcher.extractYear(name) },
                        rating = obj.optString("rating").toDoubleOrNull() ?: 7.8,
                        mediaType = MediaType.SERIES,
                        sourceTag = "XTREAM",
                        directSourceId = account.id,
                        directStreamId = seriesId,
                        directXtreamUrl = account.baseUrl,
                        directXtreamUser = account.username,
                        directXtreamPass = account.password
                    )
                )
            }
        }

        results
    }

    suspend fun fetchSeriesSeasonsAndEpisodes(
        account: XtreamAccountConfig,
        seriesId: String
    ): Pair<List<SeasonInfo>, Map<Int, List<EpisodeInfo>>> = withContext(Dispatchers.IO) {
        val raw = callPlayerApi(account, "get_series_info", mapOf("series_id" to seriesId))
            ?: return@withContext emptyList<SeasonInfo>() to emptyMap()

        runCatching {
            val root = JSONObject(raw)
            val episodesObj = root.optJSONObject("episodes") ?: return@withContext emptyList<SeasonInfo>() to emptyMap()
            val seasons = mutableListOf<SeasonInfo>()
            val episodesMap = mutableMapOf<Int, List<EpisodeInfo>>()

            val keys = episodesObj.keys()
            while (keys.hasNext()) {
                val seasonKey = keys.next()
                val seasonNum = seasonKey.toIntOrNull() ?: continue
                val epArr = episodesObj.optJSONArray(seasonKey) ?: continue
                val epList = mutableListOf<EpisodeInfo>()
                for (i in 0 until epArr.length()) {
                    val ep = epArr.optJSONObject(i) ?: continue
                    val epId = ep.optString("id")
                    if (epId.isBlank()) continue
                    val epNum = ep.optInt("episode_num", i + 1)
                    val ext = ep.optString("container_extension", "mp4").ifBlank { "mp4" }
                    val info = ep.optJSONObject("info")
                    epList.add(
                        EpisodeInfo(
                            id = "xtream_ep_$epId",
                            seasonNumber = seasonNum,
                            episodeNumber = epNum,
                            title = ep.optString("title").ifBlank { "Episode $epNum" },
                            overview = info?.optString("plot", "").orEmpty(),
                            stillUrl = info?.optString("movie_image")?.takeIf { it.startsWith("http") },
                            runtimeMinutes = info?.optInt("duration_secs", 0)?.div(60) ?: 0,
                            directStreamUrl = buildSeriesStreamUrl(account, epId, ext),
                            directStreamId = epId,
                            directExtension = ext
                        )
                    )
                }
                if (epList.isNotEmpty()) {
                    seasons.add(SeasonInfo(seasonNum, "Season $seasonNum", epList.size))
                    episodesMap[seasonNum] = epList.sortedBy { it.episodeNumber }
                }
            }
            seasons.sortedBy { it.seasonNumber } to episodesMap
        }.getOrDefault(emptyList<SeasonInfo>() to emptyMap())
    }

    suspend fun resolveMovieStreams(
        account: XtreamAccountConfig,
        title: String,
        originalTitle: String,
        year: String,
        tmdbId: Int?,
        preferHindi: Boolean = true
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val vods = fetchVodArray(account) ?: return@withContext emptyList()
        val categories = fetchCategoryMap(account, isSeries = false)

        val candidates = mutableListOf<ResolvedStream>()
        for (i in 0 until vods.length()) {
            val obj = vods.optJSONObject(i) ?: continue
            val rawName = obj.optString("name", "").trim()
            if (rawName.isBlank()) continue

            val entryTmdb = obj.optString("tmdb").toIntOrNull()
                ?: obj.optString("tmdb_id").toIntOrNull()
            val entryYear = obj.optString("year", "")

            val matchScore = StreamMatcher.scoreCandidate(
                candidateRawName = rawName,
                candidateYear = entryYear,
                candidateTmdbId = entryTmdb,
                targetTitle = title,
                targetOriginalTitle = originalTitle,
                targetYear = year,
                targetTmdbId = tmdbId
            )
            if (matchScore < 72) continue

            val streamId = obj.optString("stream_id").ifBlank { obj.optInt("stream_id", 0).toString() }
            if (streamId == "0" || streamId.isBlank()) continue
            val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }
            val catName = categories[obj.optString("category_id")].orEmpty()
            val streamUrl = buildMovieStreamUrl(account, streamId, ext)

            candidates.add(
                StreamMatcher.buildScoredStream(
                    id = "xtream_${account.id}_$streamId",
                    rawTitle = rawName,
                    url = streamUrl,
                    engine = SourceEngine.XTREAM,
                    sourceName = account.name,
                    categoryName = catName,
                    matchScore = matchScore,
                    headers = mapOf("User-Agent" to "IPTVSmartersPro/3.0"),
                    preferHindi = preferHindi
                )
            )
        }

        // Return top matches ranked with Hindi / Hindi Dubbed & highest match accuracy first!
        candidates
            .sortedWith(
                compareByDescending<ResolvedStream> { if (preferHindi) it.isHindiPriority else false }
                    .thenByDescending { it.priorityScore }
            )
            .take(6)
    }

    suspend fun resolveSeriesEpisodeStreams(
        account: XtreamAccountConfig,
        title: String,
        originalTitle: String,
        year: String,
        tmdbId: Int?,
        seasonNumber: Int,
        episodeNumber: Int,
        preferHindi: Boolean = true
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val seriesArr = fetchSeriesArray(account) ?: return@withContext emptyList()
        val categories = fetchCategoryMap(account, isSeries = true)

        data class MatchedSeries(
            val seriesId: String,
            val rawName: String,
            val categoryName: String,
            val matchScore: Int,
            val isHindiHint: Boolean
        )

        val matched = mutableListOf<MatchedSeries>()
        for (i in 0 until seriesArr.length()) {
            val obj = seriesArr.optJSONObject(i) ?: continue
            val rawName = obj.optString("name", "").trim()
            if (rawName.isBlank()) continue

            val entryTmdb = obj.optString("tmdb").toIntOrNull()
                ?: obj.optString("tmdb_id").toIntOrNull()
            val entryYear = obj.optString("releaseDate", "").take(4)

            val score = StreamMatcher.scoreCandidate(
                candidateRawName = rawName,
                candidateYear = entryYear,
                candidateTmdbId = entryTmdb,
                targetTitle = title,
                targetOriginalTitle = originalTitle,
                targetYear = year,
                targetTmdbId = tmdbId
            )
            if (score < 72) continue

            val sid = obj.optString("series_id").ifBlank { obj.optInt("series_id", 0).toString() }
            if (sid == "0" || sid.isBlank()) continue
            val catName = categories[obj.optString("category_id")].orEmpty()
            val probe = "$rawName $catName".lowercase()
            val hindiHint = probe.contains("hindi") || probe.contains("dub") ||
                probe.contains("dual") || probe.contains("multi") || probe.contains("indian")

            matched.add(MatchedSeries(sid, rawName, catName, score, hindiHint))
        }

        val topSeries = matched.sortedWith(
            compareByDescending<MatchedSeries> { if (preferHindi) it.isHindiHint else false }
                .thenByDescending { it.matchScore }
        ).take(4)

        val resolved = mutableListOf<ResolvedStream>()
        for (s in topSeries) {
            val (_, episodesBySeason) = fetchSeriesSeasonsAndEpisodes(account, s.seriesId)
            val ep = episodesBySeason[seasonNumber]?.firstOrNull { it.episodeNumber == episodeNumber }
            val url = ep?.directStreamUrl
            if (!url.isNullOrBlank()) {
                resolved.add(
                    StreamMatcher.buildScoredStream(
                        id = "xtream_ep_${account.id}_${s.seriesId}_s${seasonNumber}e$episodeNumber",
                        rawTitle = "${s.rawName} • S${seasonNumber}E${episodeNumber}",
                        url = url,
                        engine = SourceEngine.XTREAM,
                        sourceName = account.name,
                        categoryName = s.categoryName,
                        matchScore = s.matchScore,
                        headers = mapOf("User-Agent" to "IPTVSmartersPro/3.0"),
                        preferHindi = preferHindi
                    )
                )
            }
        }
        resolved
    }

    private fun fetchCategoryMap(account: XtreamAccountConfig, isSeries: Boolean): Map<String, String> {
        val cache = if (isSeries) seriesCatCache else vodCatCache
        val key = "${account.baseUrl}|${account.username}|${if (isSeries) "scat" else "vcat"}"
        val now = System.currentTimeMillis()
        cache[key]?.let { (ts, map) -> if (now - ts < cacheTtlMs) return map }

        val action = if (isSeries) "get_series_categories" else "get_vod_categories"
        val raw = callPlayerApi(account, action) ?: return emptyMap()
        val map = runCatching {
            val arr = JSONArray(raw)
            buildMap {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("category_id")
                    val name = obj.optString("category_name")
                    if (id.isNotBlank() && name.isNotBlank()) put(id, name)
                }
            }
        }.getOrDefault(emptyMap())

        if (map.isNotEmpty()) cache[key] = now to map
        return map
    }

    private fun fetchVodArray(account: XtreamAccountConfig): JSONArray? {
        val key = "${account.baseUrl}|${account.username}|vod"
        val now = System.currentTimeMillis()
        vodCache[key]?.let { (ts, arr) -> if (now - ts < cacheTtlMs) return arr }
        val raw = callPlayerApi(account, "get_vod_streams") ?: return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        vodCache[key] = now to arr
        return arr
    }

    private fun fetchSeriesArray(account: XtreamAccountConfig): JSONArray? {
        val key = "${account.baseUrl}|${account.username}|series"
        val now = System.currentTimeMillis()
        seriesCache[key]?.let { (ts, arr) -> if (now - ts < cacheTtlMs) return arr }
        val raw = callPlayerApi(account, "get_series") ?: return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        seriesCache[key] = now to arr
        return arr
    }

    private fun callPlayerApi(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap()
    ): String? = runCatching {
        val base = account.baseUrl.trimEnd('/')
        val urlBuilder = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder() ?: return null
        urlBuilder
            .addQueryParameter("username", account.username)
            .addQueryParameter("password", account.password)
            .addQueryParameter("action", action)
        extraParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", "IPTVSmartersPro/3.0")
            .header("Accept", "application/json")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }.getOrNull()

    fun buildMovieStreamUrl(account: XtreamAccountConfig, streamId: String, extension: String): String {
        val cleanBase = account.baseUrl.trimEnd('/')
        val cleanExt = extension.trim().trimStart('.').ifBlank { "mp4" }
        return "$cleanBase/movie/${account.username}/${account.password}/$streamId.$cleanExt"
    }

    fun buildSeriesStreamUrl(account: XtreamAccountConfig, episodeId: String, extension: String): String {
        val cleanBase = account.baseUrl.trimEnd('/')
        val cleanExt = extension.trim().trimStart('.').ifBlank { "mp4" }
        return "$cleanBase/series/${account.username}/${account.password}/$episodeId.$cleanExt"
    }
}
