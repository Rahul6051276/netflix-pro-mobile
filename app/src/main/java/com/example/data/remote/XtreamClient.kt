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
 * Works purely from user/Gist configured source settings (never hardcoding credentials):
 * - Clean URL normalization, User-Agent fallback retry, UTF-8 BOM handling, and BOTH JSONArray
 *   and PHP associative JSONObject streaming pull-parsing in O(1) RAM.
 * - Reads both `category_id` and XUI.one multi-category `category_ids` arrays so Hindi/Dubbed
 *   category tags are never missed.
 * - Calls `get_vod_streams`, `get_vod_info`, `get_series`, and `get_series_info`, validating
 *   stream IDs and container extensions cleanly before building `/movie/...` and `/series/...` URLs.
 */
class XtreamClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 10, readSeconds = 30)
) {
    private val vodCatCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val seriesCatCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val categoryTtlMs = TimeUnit.MINUTES.toMillis(15)

    private val validExtensionRegex = Regex("^[a-zA-Z0-9]{2,5}$")
    private val explicitSeasonInNameRegex = Regex("\\b(?:season|s)\\s*0?(\\d{1,2})\\b", RegexOption.IGNORE_CASE)

    fun clearMemoryCache() {
        vodCatCache.evictAll()
        seriesCatCache.evictAll()
    }

    suspend fun fetchCatalogItems(
        account: XtreamAccountConfig,
        limitPerType: Int = 18
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val normalizedAccount = account.copy(baseUrl = normalizeBaseUrl(account.baseUrl))
        if (normalizedAccount.baseUrl.isBlank()) return@withContext emptyList()
        val results = mutableListOf<MediaItem>()

        // Stream VOD items and stop reading the HTTP stream as soon as limitPerType is reached
        var vodCount = 0
        streamPlayerApiArray(normalizedAccount, "get_vod_streams") { fields ->
            if (vodCount >= limitPerType) return@streamPlayerApiArray false
            val streamId = validateStreamId(fields["stream_id"], fields["id"], fields["vod_id"])
            val name = fields["name"].orEmpty().ifBlank { fields["title"].orEmpty() }.trim()
            if (name.isBlank() || streamId.isBlank()) return@streamPlayerApiArray true

            val ext = sanitizeExtension(fields["container_extension"])
            val poster = fields["stream_icon"]?.takeIf { it.startsWith("http") }
            val directUrl = sanitizeDirectUrl(fields["direct_source"])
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
            val seriesId = validateStreamId(fields["series_id"], fields["id"])
            val name = fields["name"].orEmpty().ifBlank { fields["title"].orEmpty() }.trim()
            if (name.isBlank() || seriesId.isBlank()) return@streamPlayerApiArray true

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
        if (normalizedAccount.baseUrl.isBlank()) return@withContext emptyList()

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

            val streamId = validateStreamId(fields["stream_id"], fields["id"], fields["vod_id"])
            if (streamId.isBlank()) return true

            val ext = fields["container_extension"].orEmpty().trim()
            val directSrc = sanitizeDirectUrl(fields["direct_source"]).orEmpty()
            val catName = resolveCategoryNames(fields, categories, fallbackCategoryName)

            val probe = "$rawName $catName".lowercase()
            val hindiHint = probe.contains("hindi") || probe.contains("hin") ||
                probe.contains("bolly") || probe.contains("dual") || probe.contains("multi")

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
            if (rawCandidates.size > 24) {
                rawCandidates.sortWith(
                    compareByDescending<VodCandidate> { if (preferHindi) it.isHindiHint else false }
                        .thenByDescending { it.matchScore }
                )
                while (rawCandidates.size > 12) rawCandidates.removeAt(rawCandidates.lastIndex)
            }
            return true
        }

        // 1. Stream ALL VOD entries across ALL categories in O(1) RAM
        val globalScanned = streamPlayerApiArray(normalizedAccount, "get_vod_streams") { fields ->
            processVodFields(fields, "")
        }

        // 2. Category fallback: if server restricts or truncates unfiltered get_vod_streams, scan categories
        val shouldScanCategories = categories.isNotEmpty() && (
            globalScanned == 0 || (globalScanned in 1..400 && rawCandidates.isEmpty() && categories.size > 1)
            )
        if (shouldScanCategories) {
            val orderedCategories = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = false)
            val maxCategoriesToScan = if (globalScanned == 0) orderedCategories.size else minOf(orderedCategories.size, 14)
            val deadlineMs = System.currentTimeMillis() + 20_000L
            for ((catId, catName) in orderedCategories.take(maxCategoriesToScan)) {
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

        // 3. Validate & enrich top VOD matches via `get_vod_info` to confirm stream_id, container_extension,
        //    TMDB ID, release year, audio track tags, and optional direct_source
        for ((index, cand) in topCandidates.withIndex()) {
            val info = if (index < 4) fetchVodInfo(normalizedAccount, cand.streamId) else null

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

            val finalStreamId = validateStreamId(info?.streamId, cand.streamId)
            if (finalStreamId.isBlank()) continue
            val finalExt = sanitizeExtension(info?.extension?.ifBlank { cand.extension } ?: cand.extension)
            val explicitDirect = sanitizeDirectUrl(info?.directSource) ?: sanitizeDirectUrl(cand.directSource)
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
        if (normalizedAccount.baseUrl.isBlank()) return@withContext emptyList()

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

            val sid = validateStreamId(fields["series_id"], fields["id"])
            if (sid.isBlank()) return true

            val catName = resolveCategoryNames(fields, categories, fallbackCategoryName)
            val probe = "$rawName $catName".lowercase()
            val hindiHint = probe.contains("hindi") || probe.contains("hin") ||
                probe.contains("bolly") || probe.contains("dual") || probe.contains("multi")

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

        // 2. Category fallback: if server restricts or truncates unfiltered get_series, scan categories
        val shouldScanCategories = categories.isNotEmpty() && (
            globalScanned == 0 || (globalScanned in 1..400 && matched.isEmpty() && categories.size > 1)
            )
        if (shouldScanCategories) {
            val orderedCategories = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = true)
            val maxCategoriesToScan = if (globalScanned == 0) orderedCategories.size else minOf(orderedCategories.size, 14)
            val deadlineMs = System.currentTimeMillis() + 20_000L
            for ((catId, catName) in orderedCategories.take(maxCategoriesToScan)) {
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

            // Look up requested season & episode; also handle panels that split each season into its own series entry
            val pinnedSeason = explicitSeasonInNameRegex.find(s.rawName)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val ep = parsed.episodesBySeason[seasonNumber]?.firstOrNull { it.episodeNumber == episodeNumber }
                ?: parsed.episodesBySeason.values.flatten().firstOrNull {
                    it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber
                }
                ?: if (pinnedSeason == seasonNumber && parsed.episodesBySeason.size == 1) {
                    parsed.episodesBySeason.values.firstOrNull()?.firstOrNull { it.episodeNumber == episodeNumber }
                } else {
                    null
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

    private fun resolveCategoryNames(
        fields: Map<String, String>,
        categories: Map<String, String>,
        fallbackCategoryName: String
    ): String {
        val ids = buildList {
            fields["category_id"]?.trim()?.takeIf { it.isNotBlank() && it != "0" }?.let { add(it) }
            fields["category_ids"]?.split(",")?.forEach { raw ->
                val cleaned = raw.trim()
                if (cleaned.isNotBlank() && cleaned != "0") add(cleaned)
            }
        }.distinct()

        val resolvedNames = ids.mapNotNull { categories[it]?.takeIf { n -> n.isNotBlank() } }.distinct()
        return when {
            resolvedNames.isNotEmpty() -> resolvedNames.take(2).joinToString(" / ")
            else -> fallbackCategoryName
        }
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
                val epId = validateStreamId(ep.optString("id"), ep.optString("stream_id"))
                if (epId.isBlank()) continue
                val epSeason = ep.optString("season").trim().toIntOrNull() ?: seasonFallback
                val epNum = ep.optString("episode_num").trim().toIntOrNull()
                    ?: ep.optInt("episode_num", i + 1)
                val ext = sanitizeExtension(ep.optString("container_extension"))
                val directSrc = sanitizeDirectUrl(ep.optString("direct_source"))
                val info = ep.optJSONObject("info")
                val playUrl = directSrc ?: buildSeriesStreamUrl(account, epId, ext)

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
                if (l.contains("hindi") || l.contains("bollywood") || l.contains("hin")) weight += 7
                if (l.contains("dual") || l.contains("multi")) weight += 5
                if (l.contains("indian") || l.contains("india")) weight += 3
            }
            when (lang) {
                "hi" -> if (l.contains("bollywood") || l.contains("hindi")) weight += 5
                "te", "ta", "ml", "kn" -> if (l.contains("south") || l.contains("hindi dub") || l.contains("tamil") || l.contains("telugu")) weight += 5
                "en" -> if (l.contains("hollywood") || l.contains("english") || l.contains("4k") || l.contains("hindi dub")) weight += 4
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
     * Supports UTF-8 BOM, standard JSONArray (`[{...}]`), PHP associative JSONObject (`{"0": {...}}`),
     * and XUI.one `category_ids` arrays.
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
            "stream_icon", "cover", "category_id", "category_ids",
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
                        JsonToken.BEGIN_ARRAY -> {
                            if (key == "category_ids") {
                                val catBuilder = StringBuilder()
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    when (reader.peek()) {
                                        JsonToken.STRING, JsonToken.NUMBER -> {
                                            if (catBuilder.isNotEmpty()) catBuilder.append(',')
                                            catBuilder.append(reader.nextString())
                                        }
                                        else -> reader.skipValue()
                                    }
                                }
                                reader.endArray()
                                if (catBuilder.isNotEmpty()) reusableMap[key] = catBuilder.toString()
                            } else {
                                reader.skipValue()
                            }
                        }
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

    private fun validateStreamId(vararg candidates: String?): String {
        for (raw in candidates) {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isNotBlank() &&
                cleaned != "0" &&
                !cleaned.equals("null", ignoreCase = true)
            ) {
                return cleaned
            }
        }
        return ""
    }

    private fun sanitizeExtension(raw: String?): String {
        val cleaned = raw.orEmpty().trim().trimStart('.').lowercase()
        if (cleaned.isBlank() || cleaned == "null" || cleaned == "none") return "mp4"
        return if (validExtensionRegex.matches(cleaned)) cleaned else "mp4"
    }

    private fun sanitizeDirectUrl(raw: String?): String? {
        val cleaned = raw.orEmpty().trim()
        return cleaned.takeIf {
            (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) &&
                !it.equals("null", ignoreCase = true)
        }
    }

    fun buildMovieStreamUrl(account: XtreamAccountConfig, streamId: String, extension: String): String {
        val cleanBase = normalizeBaseUrl(account.baseUrl)
        val cleanId = streamId.trim()
        val cleanExt = sanitizeExtension(extension)
        val baseHttp = cleanBase.toHttpUrlOrNull()
        return if (baseHttp != null) {
            baseHttp.newBuilder()
                .addPathSegment("movie")
                .addPathSegment(account.username.trim())
                .addPathSegment(account.password.trim())
                .addPathSegment("$cleanId.$cleanExt")
                .build()
                .toString()
        } else {
            "$cleanBase/movie/${account.username.trim()}/${account.password.trim()}/$cleanId.$cleanExt"
        }
    }

    fun buildSeriesStreamUrl(account: XtreamAccountConfig, episodeId: String, extension: String): String {
        val cleanBase = normalizeBaseUrl(account.baseUrl)
        val cleanId = episodeId.trim()
        val cleanExt = sanitizeExtension(extension)
        val baseHttp = cleanBase.toHttpUrlOrNull()
        return if (baseHttp != null) {
            baseHttp.newBuilder()
                .addPathSegment("series")
                .addPathSegment(account.username.trim())
                .addPathSegment(account.password.trim())
                .addPathSegment("$cleanId.$cleanExt")
                .build()
                .toString()
        } else {
            "$cleanBase/series/${account.username.trim()}/${account.password.trim()}/$cleanId.$cleanExt"
        }
    }

    companion object {
        const val PRIMARY_USER_AGENT = "IPTVSmartersPro/3.0"
        private const val FALLBACK_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        /**
         * Normalizes any configured Xtream server URL (trimming trailing slashes and endpoint
         * suffixes like `/player_api.php`, `/get.php`, `/panel_api.php`, `/xmltv.php`, `/c`).
         */
        fun normalizeBaseUrl(raw: String): String {
            var trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed = "http://$trimmed"
            }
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
