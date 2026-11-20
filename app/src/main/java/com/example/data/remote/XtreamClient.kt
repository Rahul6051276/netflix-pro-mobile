package com.example.data.remote

import android.util.JsonReader
import android.util.JsonToken
import android.util.LruCache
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
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * High-reliability, Low-RAM Streaming Xtream Codes IPTV engine.
 * - Handles real-world Xtream / XUI.one / XtreamUI panels (including http://livebox.pro) with
 *   clean URL normalization, User-Agent fallback retry, UTF-8 BOM handling, and BOTH JSONArray
 *   and PHP associative JSONObject streaming pull-parsing in O(1) RAM.
 * - Calls `get_vod_streams`, `get_vod_info`, `get_series`, and `get_series_info` properly.
 * - Builds valid `{baseUrl}/movie/{username}/{password}/{streamId}.{ext}` and
 *   `{baseUrl}/series/{username}/{password}/{streamId}.{ext}` playback URLs.
 */
class XtreamClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 10, readSeconds = 30)
) {
    private val vodCatCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val seriesCatCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val categoryTtlMs = TimeUnit.MINUTES.toMillis(15)

    fun clearMemoryCache() {
        vodCatCache.evictAll()
        seriesCatCache.evictAll()
    }

    suspend fun fetchCatalogItems(
        account: XtreamAccountConfig,
        limitPerType: Int = 18
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val normalizedAccount = account.copy(baseUrl = normalizeBaseUrl(account.baseUrl))
        val results = mutableListOf<MediaItem>()

        // Stream VOD items and stop reading the HTTP stream as soon as limitPerType is reached
        var vodCount = 0
        streamPlayerApiArray(normalizedAccount, "get_vod_streams") { fields ->
            if (vodCount >= limitPerType) return@streamPlayerApiArray false
            val streamId = fields["stream_id"].orEmpty().ifBlank { fields["id"].orEmpty() }
            val name = fields["name"].orEmpty().ifBlank { fields["title"].orEmpty() }.trim()
            if (name.isBlank() || streamId.isBlank() || streamId == "0") return@streamPlayerApiArray true

            val ext = fields["container_extension"].orEmpty().ifBlank { "mp4" }
            val poster = fields["stream_icon"]?.takeIf { it.startsWith("http") }
            val directUrl = fields["direct_source"]?.takeIf { it.startsWith("http") }
                ?: buildMovieStreamUrl(normalizedAccount, streamId, ext)
            results.add(
                MediaItem(
                    id = "xtream_m_${normalizedAccount.id.hashCode()}_$streamId",
                    tmdbId = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull(),
                    title = StreamMatcher.cleanTitle(name).replaceFirstChar { it.uppercase() }.ifBlank { name },
                    originalTitle = name,
                    overview = "Available directly via ${normalizedAccount.name} (Xtream IPTV).",
                    posterUrl = poster,
                    backdropUrl = poster,
                    releaseYear = fields["year"].orEmpty().take(4).ifBlank { StreamMatcher.extractYear(name) },
                    rating = fields["rating"]?.toDoubleOrNull() ?: 7.5,
                    mediaType = MediaType.MOVIE,
                    sourceTag = "XTREAM",
                    directStreamUrl = directUrl,
                    directSourceId = normalizedAccount.id,
                    directStreamId = streamId,
                    directExtension = ext,
                    directXtreamUrl = normalizedAccount.baseUrl,
                    directXtreamUser = normalizedAccount.username,
                    directXtreamPass = normalizedAccount.password
                )
            )
            vodCount++
            vodCount < limitPerType
        }

        // Stream Series items and stop immediately once limitPerType is collected
        var seriesCount = 0
        streamPlayerApiArray(normalizedAccount, "get_series") { fields ->
            if (seriesCount >= limitPerType) return@streamPlayerApiArray false
            val seriesId = fields["series_id"].orEmpty().ifBlank { fields["id"].orEmpty() }
            val name = fields["name"].orEmpty().ifBlank { fields["title"].orEmpty() }.trim()
            if (name.isBlank() || seriesId.isBlank() || seriesId == "0") return@streamPlayerApiArray true

            val poster = fields["cover"]?.takeIf { it.startsWith("http") }
            results.add(
                MediaItem(
                    id = "xtream_s_${normalizedAccount.id.hashCode()}_$seriesId",
                    tmdbId = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull(),
                    title = StreamMatcher.cleanTitle(name).replaceFirstChar { it.uppercase() }.ifBlank { name },
                    originalTitle = name,
                    overview = fields["plot"].orEmpty().take(260)
                        .ifBlank { "Series on ${normalizedAccount.name} (Xtream IPTV)." },
                    posterUrl = poster,
                    backdropUrl = poster,
                    releaseYear = fields["releaseDate"].orEmpty().ifBlank { fields["release_date"].orEmpty() }
                        .take(4).ifBlank { StreamMatcher.extractYear(name) },
                    rating = fields["rating"]?.toDoubleOrNull() ?: 7.8,
                    mediaType = MediaType.SERIES,
                    sourceTag = "XTREAM",
                    directSourceId = normalizedAccount.id,
                    directStreamId = seriesId,
                    directXtreamUrl = normalizedAccount.baseUrl,
                    directXtreamUser = normalizedAccount.username,
                    directXtreamPass = normalizedAccount.password
                )
            )
            seriesCount++
            seriesCount < limitPerType
        }

        results
    }

    suspend fun fetchSeriesSeasonsAndEpisodes(
        account: XtreamAccountConfig,
        seriesId: String
    ): Pair<List<SeasonInfo>, Map<Int, List<EpisodeInfo>>> = withContext(Dispatchers.IO) {
        val normalizedAccount = account.copy(baseUrl = normalizeBaseUrl(account.baseUrl))
        val raw = callPlayerApi(normalizedAccount, "get_series_info", mapOf("series_id" to seriesId))
            ?: return@withContext emptyList<SeasonInfo>() to emptyMap()

        parseSeriesInfoResponse(normalizedAccount, raw).let { it.seasons to it.episodesBySeason }
    }

    private data class VodCandidate(
        val streamId: String,
        val rawName: String,
        val extension: String,
        val directSource: String,
        val categoryName: String,
        val matchScore: Int,
        val isHindiHint: Boolean
    )

    private data class VodInfoDetails(
        val streamId: String,
        val extension: String,
        val directSource: String,
        val tmdbId: Int?,
        val releaseYear: String,
        val extraAudioMeta: String,
        val confirmed: Boolean
    )

    private data class ParsedSeriesInfo(
        val seasons: List<SeasonInfo>,
        val episodesBySeason: Map<Int, List<EpisodeInfo>>,
        val tmdbId: Int? = null,
        val releaseYear: String = "",
        val extraMeta: String = ""
    )

    suspend fun resolveMovieStreams(
        account: XtreamAccountConfig,
        title: String,
        originalTitle: String,
        year: String,
        tmdbId: Int?,
        preferHindi: Boolean = true,
        originalLanguage: String = ""
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val normalizedAccount = account.copy(baseUrl = normalizeBaseUrl(account.baseUrl))
        val categories = fetchCategoryMap(normalizedAccount, isSeries = false)
        val rawCandidates = mutableListOf<VodCandidate>()

        fun processVodFields(fields: Map<String, String>, fallbackCategoryName: String): Boolean {
            val rawName = fields["name"].orEmpty().ifBlank { fields["title"].orEmpty() }.trim()
            if (rawName.isBlank()) return true

            val entryTmdb = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull()
            val entryYear = fields["year"].orEmpty()
                .ifBlank { fields["releaseDate"].orEmpty() }
                .ifBlank { fields["release_date"].orEmpty() }
                .take(4)

            val matchScore = StreamMatcher.scoreCandidate(
                candidateRawName = rawName,
                candidateYear = entryYear,
                candidateTmdbId = entryTmdb,
                targetTitle = title,
                targetOriginalTitle = originalTitle,
                targetYear = year,
                targetTmdbId = tmdbId
            )
            if (matchScore < 72) return true

            val streamId = fields["stream_id"].orEmpty()
                .ifBlank { fields["id"].orEmpty() }
                .ifBlank { fields["vod_id"].orEmpty() }
            if (streamId.isBlank() || streamId == "0") return true

            val ext = fields["container_extension"].orEmpty().trim()
            val directSrc = fields["direct_source"].orEmpty().trim()
            val catId = fields["category_id"].orEmpty()
            val catName = categories[catId]?.ifBlank { fallbackCategoryName } ?: fallbackCategoryName

            val probe = "$rawName $catName".lowercase()
            val hindiHint = probe.contains("hindi") || probe.contains("hin") || probe.contains("dub") ||
                probe.contains("dual") || probe.contains("multi") || probe.contains("bolly") || probe.contains("indian")

            rawCandidates.add(
                VodCandidate(
                    streamId = streamId,
                    rawName = rawName,
                    extension = ext,
                    directSource = directSrc,
                    categoryName = catName,
                    matchScore = matchScore,
                    isHindiHint = hindiHint
                )
            )
            if (rawCandidates.size > 20) {
                rawCandidates.sortWith(
                    compareByDescending<VodCandidate> { if (preferHindi) it.isHindiHint else false }
                        .thenByDescending { it.matchScore }
                )
                while (rawCandidates.size > 10) rawCandidates.removeAt(rawCandidates.lastIndex)
            }
            return true
        }

        // 1. Stream ALL VOD entries across ALL categories in O(1) RAM
        val globalScanned = streamPlayerApiArray(normalizedAccount, "get_vod_streams") { fields ->
            processVodFields(fields, "")
        }

        // 2. Fallback: if server restricts unfiltered get_vod_streams (returns 0), scan categories (Hindi/Dubbed first)
        if (globalScanned == 0 && categories.isNotEmpty()) {
            val orderedCategories = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = false)
            val deadlineMs = System.currentTimeMillis() + 20_000L
            for ((catId, catName) in orderedCategories) {
                if (System.currentTimeMillis() > deadlineMs && rawCandidates.isNotEmpty()) break
                streamPlayerApiArray(
                    account = normalizedAccount,
                    action = "get_vod_streams",
                    extraParams = mapOf("category_id" to catId)
                ) { fields ->
                    processVodFields(fields, catName)
                }
            }
        }

        val topCandidates = rawCandidates
            .distinctBy { it.streamId }
            .sortedWith(
                compareByDescending<VodCandidate> { if (preferHindi) it.isHindiHint else false }
                    .thenByDescending { it.matchScore }
            )
            .take(5)

        val resolved = mutableListOf<ResolvedStream>()
        val targetYearNum = year.take(4).toIntOrNull()

        // 3. Enrich & verify top VOD matches via `get_vod_info` to confirm container_extension, TMDB ID, audio metadata & direct_source
        for ((index, cand) in topCandidates.withIndex()) {
            val info = if (index < 4) fetchVodInfo(normalizedAccount, cand.streamId) else null

            // Cross-check TMDB ID / release year returned by get_vod_info to avoid false positives
            var effectiveMatchScore = cand.matchScore
            if (info != null) {
                if (tmdbId != null && info.tmdbId != null && tmdbId > 0 && info.tmdbId > 0) {
                    if (tmdbId == info.tmdbId) {
                        effectiveMatchScore = 100
                    } else if (cand.matchScore < 95) {
                        continue // Conflicting TMDB ID confirmed by provider metadata
                    }
                }
                val infoYearNum = info.releaseYear.take(4).toIntOrNull()
                if (effectiveMatchScore < 100 && infoYearNum != null && targetYearNum != null &&
                    abs(infoYearNum - targetYearNum) > 1
                ) {
                    continue // Confirmed release year mismatch
                }
            }

            val finalStreamId = info?.streamId?.ifBlank { cand.streamId } ?: cand.streamId
            val finalExt = info?.extension?.ifBlank { cand.extension }
                ?.ifBlank { "mp4" }
                ?: cand.extension.ifBlank { "mp4" }
            val explicitDirect = info?.directSource?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: cand.directSource.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val streamUrl = explicitDirect ?: buildMovieStreamUrl(normalizedAccount, finalStreamId, finalExt)

            resolved.add(
                StreamMatcher.buildScoredStream(
                    id = "xtream_${normalizedAccount.id}_$finalStreamId",
                    rawTitle = cand.rawName,
                    url = streamUrl,
                    engine = SourceEngine.XTREAM,
                    sourceName = normalizedAccount.name,
                    categoryName = cand.categoryName,
                    matchScore = effectiveMatchScore,
                    headers = mapOf("User-Agent" to PRIMARY_USER_AGENT),
                    preferHindi = preferHindi,
                    originalLanguage = originalLanguage,
                    extraMeta = info?.extraAudioMeta.orEmpty()
                ).copy(isVerifiedReachable = info?.confirmed == true)
            )
        }

        resolved
            .distinctBy { it.url }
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
        preferHindi: Boolean = true,
        originalLanguage: String = ""
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val normalizedAccount = account.copy(baseUrl = normalizeBaseUrl(account.baseUrl))
        val categories = fetchCategoryMap(normalizedAccount, isSeries = true)

        data class MatchedSeries(
            val seriesId: String,
            val rawName: String,
            val categoryName: String,
            val matchScore: Int,
            val isHindiHint: Boolean
        )

        val matched = mutableListOf<MatchedSeries>()

        fun processSeriesFields(fields: Map<String, String>, fallbackCategoryName: String): Boolean {
            val rawName = fields["name"].orEmpty().ifBlank { fields["title"].orEmpty() }.trim()
            if (rawName.isBlank()) return true

            val entryTmdb = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull()
            val entryYear = fields["releaseDate"].orEmpty()
                .ifBlank { fields["release_date"].orEmpty() }
                .ifBlank { fields["year"].orEmpty() }
                .take(4)

            val score = StreamMatcher.scoreCandidate(
                candidateRawName = rawName,
                candidateYear = entryYear,
                candidateTmdbId = entryTmdb,
                targetTitle = title,
                targetOriginalTitle = originalTitle,
                targetYear = year,
                targetTmdbId = tmdbId
            )
            if (score < 72) return true

            val sid = fields["series_id"].orEmpty().ifBlank { fields["id"].orEmpty() }
            if (sid.isBlank() || sid == "0") return true

            val catName = categories[fields["category_id"]]?.ifBlank { fallbackCategoryName } ?: fallbackCategoryName
            val probe = "$rawName $catName".lowercase()
            val hindiHint = probe.contains("hindi") || probe.contains("hin") || probe.contains("dub") ||
                probe.contains("dual") || probe.contains("multi") || probe.contains("indian")

            matched.add(MatchedSeries(sid, rawName, catName, score, hindiHint))
            if (matched.size > 16) {
                matched.sortWith(
                    compareByDescending<MatchedSeries> { if (preferHindi) it.isHindiHint else false }
                        .thenByDescending { it.matchScore }
                )
                while (matched.size > 8) matched.removeAt(matched.lastIndex)
            }
            return true
        }

        // 1. Stream ALL Series across ALL categories in O(1) RAM
        val globalScanned = streamPlayerApiArray(normalizedAccount, "get_series") { fields ->
            processSeriesFields(fields, "")
        }

        // 2. Fallback: if server restricts unfiltered get_series, scan categories (Hindi/Indian/OTT first)
        if (globalScanned == 0 && categories.isNotEmpty()) {
            val orderedCategories = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = true)
            val deadlineMs = System.currentTimeMillis() + 20_000L
            for ((catId, catName) in orderedCategories) {
                if (System.currentTimeMillis() > deadlineMs && matched.isNotEmpty()) break
                streamPlayerApiArray(
                    account = normalizedAccount,
                    action = "get_series",
                    extraParams = mapOf("category_id" to catId)
                ) { fields ->
                    processSeriesFields(fields, catName)
                }
            }
        }

        val topSeries = matched
            .distinctBy { it.seriesId }
            .sortedWith(
                compareByDescending<MatchedSeries> { if (preferHindi) it.isHindiHint else false }
                    .thenByDescending { it.matchScore }
            )
            .take(4)

        val resolved = mutableListOf<ResolvedStream>()
        val targetYearNum = year.take(4).toIntOrNull()

        for (s in topSeries) {
            val rawSeriesInfo = callPlayerApi(normalizedAccount, "get_series_info", mapOf("series_id" to s.seriesId))
                ?: continue
            val parsed = parseSeriesInfoResponse(normalizedAccount, rawSeriesInfo)

            var effectiveScore = s.matchScore
            if (tmdbId != null && parsed.tmdbId != null && tmdbId > 0 && parsed.tmdbId > 0) {
                if (tmdbId == parsed.tmdbId) {
                    effectiveScore = 100
                } else if (s.matchScore < 95) {
                    continue
                }
            }
            val infoYearNum = parsed.releaseYear.take(4).toIntOrNull()
            if (effectiveScore < 100 && infoYearNum != null && targetYearNum != null &&
                abs(infoYearNum - targetYearNum) > 2
            ) {
                continue
            }

            val ep = parsed.episodesBySeason[seasonNumber]?.firstOrNull { it.episodeNumber == episodeNumber }
                ?: parsed.episodesBySeason.values.flatten().firstOrNull {
                    it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber
                }
            val url = ep?.directStreamUrl
            if (!url.isNullOrBlank()) {
                resolved.add(
                    StreamMatcher.buildScoredStream(
                        id = "xtream_ep_${normalizedAccount.id}_${s.seriesId}_s${seasonNumber}e$episodeNumber",
                        rawTitle = "${s.rawName} • S${seasonNumber}E${episodeNumber}",
                        url = url,
                        engine = SourceEngine.XTREAM,
                        sourceName = normalizedAccount.name,
                        categoryName = s.categoryName,
                        matchScore = effectiveScore,
                        headers = mapOf("User-Agent" to PRIMARY_USER_AGENT),
                        preferHindi = preferHindi,
                        originalLanguage = originalLanguage,
                        extraMeta = "${parsed.extraMeta} ${ep.title}"
                    ).copy(isVerifiedReachable = true)
                )
            }
        }

        resolved
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<ResolvedStream> { if (preferHindi) it.isHindiPriority else false }
                    .thenByDescending { it.priorityScore }
            )
    }

    private fun fetchVodInfo(account: XtreamAccountConfig, streamId: String): VodInfoDetails? {
        val raw = callPlayerApi(account, "get_vod_info", mapOf("vod_id" to streamId)) ?: return null
        return runCatching {
            val cleaned = raw.trim().removePrefix("\uFEFF")
            if (!cleaned.startsWith("{")) return@runCatching null
            val root = JSONObject(cleaned)
            val movieData = root.optJSONObject("movie_data")
            val info = root.optJSONObject("info")

            val confirmedId = movieData?.optString("stream_id").orEmpty().trim()
            val ext = movieData?.optString("container_extension").orEmpty().trim()
            val directSrc = movieData?.optString("direct_source").orEmpty().trim()
            val tmdbVal = info?.optString("tmdb_id").orEmpty().toIntOrNull()
                ?: info?.optString("tmdb").orEmpty().toIntOrNull()
            val releaseYear = info?.optString("releasedate").orEmpty()
                .ifBlank { info?.optString("release_date").orEmpty() }
                .ifBlank { info?.optString("year").orEmpty() }
                .take(4)

            val audioObj = info?.optJSONObject("audio")
            val audioTags = audioObj?.optJSONObject("tags")
            val extraAudio = listOfNotNull(
                info?.optString("name")?.takeIf { it.isNotBlank() },
                info?.optString("o_name")?.takeIf { it.isNotBlank() },
                info?.optString("country")?.takeIf { it.isNotBlank() },
                audioTags?.optString("language")?.takeIf { it.isNotBlank() },
                audioTags?.optString("title")?.takeIf { it.isNotBlank() },
                movieData?.optString("name")?.takeIf { it.isNotBlank() }
            ).joinToString(" ")

            VodInfoDetails(
                streamId = confirmedId.ifBlank { streamId },
                extension = ext,
                directSource = directSrc,
                tmdbId = tmdbVal,
                releaseYear = releaseYear,
                extraAudioMeta = extraAudio,
                confirmed = movieData != null || info != null
            )
        }.getOrNull()
    }

    private fun parseSeriesInfoResponse(
        account: XtreamAccountConfig,
        raw: String
    ): ParsedSeriesInfo = runCatching {
        val cleaned = raw.trim().removePrefix("\uFEFF")
        val root = JSONObject(cleaned)
        val infoObj = root.optJSONObject("info")
        val tmdbVal = infoObj?.optString("tmdb_id").orEmpty().toIntOrNull()
            ?: infoObj?.optString("tmdb").orEmpty().toIntOrNull()
        val releaseYear = infoObj?.optString("releaseDate").orEmpty()
            .ifBlank { infoObj?.optString("release_date").orEmpty() }
            .ifBlank { infoObj?.optString("year").orEmpty() }
            .take(4)
        val extraMeta = listOfNotNull(
            infoObj?.optString("name")?.takeIf { it.isNotBlank() },
            infoObj?.optString("genre")?.takeIf { it.isNotBlank() }
        ).joinToString(" ")

        val seasons = mutableListOf<SeasonInfo>()
        val episodesMap = mutableMapOf<Int, MutableList<EpisodeInfo>>()

        fun parseEpisodeArray(seasonFallback: Int, epArr: JSONArray) {
            for (i in 0 until epArr.length()) {
                val ep = epArr.optJSONObject(i) ?: continue
                val epId = ep.optString("id").ifBlank { ep.optString("stream_id") }.trim()
                if (epId.isBlank() || epId == "0") continue
                val epSeason = ep.optString("season").toIntOrNull() ?: seasonFallback
                val epNum = ep.optString("episode_num").trim().toIntOrNull()
                    ?: ep.optInt("episode_num", i + 1)
                val ext = ep.optString("container_extension", "mp4").trim().ifBlank { "mp4" }
                val directSrc = ep.optString("direct_source").trim()
                val info = ep.optJSONObject("info")
                val playUrl = directSrc.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: buildSeriesStreamUrl(account, epId, ext)

                val bucket = episodesMap.getOrPut(epSeason) { mutableListOf() }
                bucket.add(
                    EpisodeInfo(
                        id = "xtream_ep_$epId",
                        seasonNumber = epSeason,
                        episodeNumber = epNum,
                        title = ep.optString("title").ifBlank { "Episode $epNum" },
                        overview = info?.optString("plot", "").orEmpty().take(240),
                        stillUrl = info?.optString("movie_image")?.takeIf { it.startsWith("http") },
                        runtimeMinutes = info?.optInt("duration_secs", 0)?.div(60) ?: 0,
                        directStreamUrl = playUrl,
                        directStreamId = epId,
                        directExtension = ext
                    )
                )
            }
        }

        val episodesRaw = root.opt("episodes")
        when (episodesRaw) {
            is JSONObject -> {
                val keys = episodesRaw.keys()
                while (keys.hasNext()) {
                    val seasonKey = keys.next()
                    val seasonNum = seasonKey.trim().toIntOrNull() ?: continue
                    val epArr = episodesRaw.optJSONArray(seasonKey) ?: continue
                    parseEpisodeArray(seasonNum, epArr)
                }
            }
            is JSONArray -> {
                for (i in 0 until episodesRaw.length()) {
                    when (val entry = episodesRaw.opt(i)) {
                        is JSONArray -> parseEpisodeArray(i, entry)
                        is JSONObject -> parseEpisodeArray(1, JSONArray().put(entry))
                    }
                }
            }
        }

        val sortedMap = mutableMapOf<Int, List<EpisodeInfo>>()
        episodesMap.entries.sortedBy { it.key }.forEach { (seasonNum, list) ->
            val sortedEps = list.distinctBy { it.episodeNumber }.sortedBy { it.episodeNumber }
            if (sortedEps.isNotEmpty()) {
                seasons.add(SeasonInfo(seasonNum, "Season $seasonNum", sortedEps.size))
                sortedMap[seasonNum] = sortedEps
            }
        }

        ParsedSeriesInfo(
            seasons = seasons.sortedBy { it.seasonNumber },
            episodesBySeason = sortedMap,
            tmdbId = tmdbVal,
            releaseYear = releaseYear,
            extraMeta = extraMeta
        )
    }.getOrDefault(ParsedSeriesInfo(emptyList(), emptyMap()))

    private fun orderCategoriesForSearch(
        categories: Map<String, String>,
        originalLanguage: String,
        preferHindi: Boolean,
        isSeries: Boolean
    ): List<Map.Entry<String, String>> {
        val lang = originalLanguage.trim().lowercase()
        return categories.entries.sortedByDescending { (_, catName) ->
            val l = catName.lowercase()
            var weight = 0
            if (preferHindi) {
                if (l.contains("hindi") || l.contains("bollywood") || l.contains("dub")) weight += 6
                if (l.contains("indian") || l.contains("india") || l.contains("dual") || l.contains("multi")) weight += 4
            }
            when (lang) {
                "hi" -> if (l.contains("bollywood") || l.contains("hindi")) weight += 5
                "te", "ta", "ml", "kn" -> if (l.contains("south") || l.contains("dub") || l.contains("tamil") || l.contains("telugu")) weight += 5
                "en" -> if (l.contains("hollywood") || l.contains("english") || l.contains("4k") || l.contains("dub")) weight += 4
            }
            if (isSeries && (l.contains("web") || l.contains("netflix") || l.contains("prime") || l.contains("hotstar"))) {
                weight += 3
            }
            if (l.contains("latest") || l.contains("new") || l.contains("202") || l.contains("4k")) weight += 1
            weight
        }
    }

    private fun fetchCategoryMap(account: XtreamAccountConfig, isSeries: Boolean): Map<String, String> {
        val cache = if (isSeries) seriesCatCache else vodCatCache
        val key = "${account.baseUrl}|${account.username}|${if (isSeries) "scat" else "vcat"}"
        val now = System.currentTimeMillis()
        cache.get(key)?.let { (ts, map) -> if (now - ts < categoryTtlMs) return map }

        val action = if (isSeries) "get_series_categories" else "get_vod_categories"
        val raw = callPlayerApi(account, action) ?: return emptyMap()
        val map = runCatching {
            val cleaned = raw.trim().removePrefix("\uFEFF")
            buildMap {
                when {
                    cleaned.startsWith("[") -> {
                        val arr = JSONArray(cleaned)
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = obj.optString("category_id").trim()
                            val name = obj.optString("category_name").trim()
                            if (id.isNotBlank() && name.isNotBlank()) put(id, name)
                        }
                    }
                    cleaned.startsWith("{") -> {
                        val root = JSONObject(cleaned)
                        val keys = root.keys()
                        while (keys.hasNext()) {
                            val obj = root.optJSONObject(keys.next()) ?: continue
                            val id = obj.optString("category_id").trim()
                            val name = obj.optString("category_name").trim()
                            if (id.isNotBlank() && name.isNotBlank()) put(id, name)
                        }
                    }
                }
            }
        }.getOrDefault(emptyMap())

        if (map.isNotEmpty()) cache.put(key, now to map)
        return map
    }

    /**
     * Pull-parses an Xtream player_api.php JSON response one object at a time directly from the
     * network InputStream using JsonReader, keeping peak RAM constant (~16 KB) regardless of
     * whether the provider returns 500 or 60,000 items.
     * Supports UTF-8 BOM, standard JSONArray (`[{...}]`), and PHP associative JSONObject (`{"0": {...}}`).
     */
    private fun streamPlayerApiArray(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap(),
        onItem: (Map<String, String>) -> Boolean
    ): Int {
        val interestingKeys = setOf(
            "stream_id", "id", "vod_id", "series_id",
            "name", "title", "o_name",
            "container_extension", "direct_source",
            "stream_icon", "cover", "category_id",
            "tmdb", "tmdb_id", "year", "releaseDate", "release_date",
            "rating", "plot"
        )
        var scannedCount = 0

        fun readItemObject(reader: JsonReader, reusableMap: HashMap<String, String>) {
            reusableMap.clear()
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                if (key in interestingKeys) {
                    when (reader.peek()) {
                        JsonToken.STRING -> reusableMap[key] = reader.nextString()
                        JsonToken.NUMBER -> reusableMap[key] = reader.nextString()
                        JsonToken.BOOLEAN -> reusableMap[key] = reader.nextBoolean().toString()
                        JsonToken.NULL -> reader.nextNull()
                        else -> reader.skipValue()
                    }
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
        }

        fun consumeArray(reader: JsonReader, reusableMap: HashMap<String, String>): Boolean {
            reader.beginArray()
            while (reader.hasNext()) {
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    reader.skipValue()
                    continue
                }
                readItemObject(reader, reusableMap)
                scannedCount++
                if (!onItem(reusableMap)) return false
            }
            reader.endArray()
            return true
        }

        runCatching {
            executePlayerApiWithFallback(account, action, extraParams)?.use { resp ->
                val body = resp.body ?: return 0
                val buffered = BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8), 16_384)
                // Skip optional UTF-8 BOM
                buffered.mark(2)
                val firstChar = buffered.read()
                if (firstChar == -1) return 0
                if (firstChar != 0xFEFF) buffered.reset()

                JsonReader(buffered).use { reader ->
                    reader.isLenient = true
                    val reusableMap = HashMap<String, String>(20)
                    when (reader.peek()) {
                        JsonToken.BEGIN_ARRAY -> {
                            consumeArray(reader, reusableMap)
                        }
                        JsonToken.BEGIN_OBJECT -> {
                            // PHP json_encode on filtered associative arrays yields {"12": {...}, "45": {...}}
                            // or wrapper objects like {"vod_streams": [...]}
                            reader.beginObject()
                            while (reader.hasNext()) {
                                reader.nextName()
                                when (reader.peek()) {
                                    JsonToken.BEGIN_OBJECT -> {
                                        readItemObject(reader, reusableMap)
                                        if (reusableMap.containsKey("name") ||
                                            reusableMap.containsKey("title") ||
                                            reusableMap.containsKey("stream_id") ||
                                            reusableMap.containsKey("series_id")
                                        ) {
                                            scannedCount++
                                            if (!onItem(reusableMap)) return scannedCount
                                        }
                                    }
                                    JsonToken.BEGIN_ARRAY -> {
                                        if (!consumeArray(reader, reusableMap)) return scannedCount
                                    }
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                        }
                        else -> return 0
                    }
                }
            }
        }
        return scannedCount
    }

    private fun buildPlayerApiRequest(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap(),
        userAgent: String = PRIMARY_USER_AGENT
    ): Request? {
        val base = normalizeBaseUrl(account.baseUrl)
        val urlBuilder = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder() ?: return null
        urlBuilder
            .addQueryParameter("username", account.username.trim())
            .addQueryParameter("password", account.password.trim())
            .addQueryParameter("action", action)
        extraParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        return Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", userAgent)
            .header("Accept", "application/json, text/plain, */*")
            .build()
    }

    private fun executePlayerApiWithFallback(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap()
    ): Response? {
        val primaryReq = buildPlayerApiRequest(account, action, extraParams, PRIMARY_USER_AGENT) ?: return null
        val primaryResp = runCatching { httpClient.newCall(primaryReq).execute() }.getOrNull()
        if (primaryResp != null) {
            if (primaryResp.isSuccessful) return primaryResp
            val code = primaryResp.code
            primaryResp.close()
            if (code !in setOf(400, 403, 406, 503)) return null
        }

        val fallbackReq = buildPlayerApiRequest(account, action, extraParams, FALLBACK_USER_AGENT) ?: return null
        val fallbackResp = runCatching { httpClient.newCall(fallbackReq).execute() }.getOrNull() ?: return null
        if (!fallbackResp.isSuccessful) {
            fallbackResp.close()
            return null
        }
        return fallbackResp
    }

    private fun callPlayerApi(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap()
    ): String? = runCatching {
        executePlayerApiWithFallback(account, action, extraParams)?.use { resp ->
            resp.body?.string()
        }
    }.getOrNull()

    fun buildMovieStreamUrl(account: XtreamAccountConfig, streamId: String, extension: String): String {
        val cleanBase = normalizeBaseUrl(account.baseUrl)
        val cleanExt = extension.trim().trimStart('.').ifBlank { "mp4" }
        val baseHttp = cleanBase.toHttpUrlOrNull()
        return if (baseHttp != null) {
            baseHttp.newBuilder()
                .addPathSegment("movie")
                .addPathSegment(account.username.trim())
                .addPathSegment(account.password.trim())
                .addPathSegment("${streamId.trim()}.$cleanExt")
                .build()
                .toString()
        } else {
            "$cleanBase/movie/${account.username.trim()}/${account.password.trim()}/${streamId.trim()}.$cleanExt"
        }
    }

    fun buildSeriesStreamUrl(account: XtreamAccountConfig, episodeId: String, extension: String): String {
        val cleanBase = normalizeBaseUrl(account.baseUrl)
        val cleanExt = extension.trim().trimStart('.').ifBlank { "mp4" }
        val baseHttp = cleanBase.toHttpUrlOrNull()
        return if (baseHttp != null) {
            baseHttp.newBuilder()
                .addPathSegment("series")
                .addPathSegment(account.username.trim())
                .addPathSegment(account.password.trim())
                .addPathSegment("${episodeId.trim()}.$cleanExt")
                .build()
                .toString()
        } else {
            "$cleanBase/series/${account.username.trim()}/${account.password.trim()}/${episodeId.trim()}.$cleanExt"
        }
    }

    companion object {
        const val PRIMARY_USER_AGENT = "IPTVSmartersPro/3.0"
        private const val FALLBACK_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        /**
         * Normalizes any Xtream server input (`livebox.pro`, `http://livebox.pro/`,
         * `http://livebox.pro/player_api.php?...`, `http://livebox.pro/get.php?...`)
         * into a clean `{scheme}://{host}[:port][optional_subpath]` with no trailing slash.
         */
        fun normalizeBaseUrl(raw: String): String {
            var trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed = "http://$trimmed"
            }
            // Strip query string / fragment if user pasted a full player_api.php or get.php link
            trimmed = trimmed.substringBefore("?").substringBefore("#").trimEnd('/')

            val knownSuffixes = listOf(
                "/player_api.php",
                "/panel_api.php",
                "/get.php",
                "/xmltv.php",
                "/c"
            )
            for (suffix in knownSuffixes) {
                if (trimmed.endsWith(suffix, ignoreCase = true)) {
                    trimmed = trimmed.dropLast(suffix.length).trimEnd('/')
                }
            }
            return trimmed
        }
    }
}
