package com.netflixpro.tv.data.remote

import android.util.JsonReader
import android.util.JsonToken
import android.util.LruCache
import com.netflixpro.tv.data.model.EpisodeInfo
import com.netflixpro.tv.data.model.LiveTvCategory
import com.netflixpro.tv.data.model.LiveTvChannel
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.data.model.ResolvedStream
import com.netflixpro.tv.data.model.SeasonInfo
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.data.model.XtreamAccountConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

class XtreamClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 12, readSeconds = 35)
) {
    private val vodCatCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val seriesCatCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val liveCatCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val lastNoteByAccount = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val categoryTtlMs = TimeUnit.MINUTES.toMillis(15)

    fun lastDiagnosticNote(accountId: String): String? = lastNoteByAccount[accountId]

    private val validExtensionRegex = Regex("^[a-zA-Z0-9]{2,5}$")
    private val explicitSeasonInNameRegex = Regex("\\b(?:season|s)\\s*0?(\\d{1,2})\\b", RegexOption.IGNORE_CASE)

    private val nonTargetForeignCategoryRegex = Regex(
        "(?:\\b(?:kurdish|sorani|albania|albanian|bulgaria|bulgarian|persian|farsi|arabic|turkish|" +
            "french|francais|filme|films|german|deutsch|italian|italiano|spanish|espanol|latino|" +
            "portuguese|brazil|russian|polish|dutch|netherlands|sweden|swedish|norway|danish|denmark|" +
            "finland|finnish|greek|greece|romania|romanian|hungary|hungarian|czech|slovak|serbia|" +
            "croatia|bosnia|ex-yu|hebrew|israel|african|vietnam|thai|indonesia|china|chinese|kids\\s*ar|adult|xxx)\\b|" +
            "\\b18\\+|" +
            "^\\s*(?:ku|al|alb|bg|ir|ar|fr|de|it|es|sw|se|nl|pl|tr|pt|br|ru|gr|ro|no|dk|fi|cz|hu)\\s*[-|:>★✪]+|" +
            "[\\u0600-\\u06FF])",
        RegexOption.IGNORE_CASE
    )

    fun clearMemoryCache() {
        vodCatCache.evictAll()
        seriesCatCache.evictAll()
        liveCatCache.evictAll()
    }

    /**
     * Fetches Live TV categories and channels from Xtream (`get_live_categories` + `get_live_streams`),
     * prioritizing Indian/Hindi/Sports/Movies/News/Entertainment categories first for TV browsing.
     */
    suspend fun fetchLiveTvCategories(
        account: XtreamAccountConfig,
        maxCategories: Int = 8,
        maxChannelsPerCategory: Int = 36
    ): List<LiveTvCategory> = withContext(Dispatchers.IO) {
        val normalizedAccount = account.copy(baseUrl = normalizeBaseUrl(account.baseUrl))
        if (normalizedAccount.baseUrl.isBlank()) return@withContext emptyList()

        val liveCategories = fetchLiveCategoryMap(normalizedAccount)
        if (liveCategories.isEmpty()) return@withContext emptyList()

        val orderedCats = liveCategories.entries
            .filter { (_, name) -> !nonTargetForeignCategoryRegex.containsMatchIn(name) }
            .sortedByDescending { (_, name) ->
                val l = name.lowercase()
                var w = 0
                if (l.contains("india") || l.contains("hindi") || l.contains("bolly")) w += 15
                if (l.contains("cricket") || l.contains("sports") || l.contains("sport")) w += 12
                if (l.contains("movie") || l.contains("cinema") || l.contains("entertainment")) w += 10
                if (l.contains("news") || l.contains("music") || l.contains("kids")) w += 8
                if (l.contains("uk") || l.contains("usa") || l.contains("english")) w += 5
                if (l.contains("4k") || l.contains("fhd") || l.contains("hd")) w += 3
                w
            }
            .take(maxCategories)

        coroutineScope {
            orderedCats.map { (catId, catName) ->
                async(Dispatchers.IO) {
                    val channels = mutableListOf<LiveTvChannel>()
                    streamPlayerApiArray(
                        account = normalizedAccount,
                        action = "get_live_streams",
                        extraParams = mapOf("category_id" to catId)
                    ) { fields ->
                        if (channels.size >= maxChannelsPerCategory) return@streamPlayerApiArray false
                        val streamId = validateStreamId(fields["stream_id"], fields["id"])
                        val name = fields["name"].orEmpty().ifBlank { fields["title"].orEmpty() }.trim()
                        if (streamId.isBlank() || name.isBlank()) return@streamPlayerApiArray true

                        val logo = fields["stream_icon"]?.takeIf { it.startsWith("http") }
                        val hlsUrl = buildLiveStreamUrl(normalizedAccount, streamId, "m3u8")
                        val tsUrl = buildLiveStreamUrl(normalizedAccount, streamId, "ts")
                        val directSrc = sanitizeDirectUrl(fields["direct_source"])

                        channels.add(
                            LiveTvChannel(
                                id = "xt_live_${normalizedAccount.id.hashCode()}_$streamId",
                                name = name,
                                number = fields["num"].orEmpty().ifBlank { (channels.size + 1).toString() },
                                categoryId = catId,
                                categoryName = catName,
                                logoUrl = logo,
                                streamUrl = directSrc ?: hlsUrl,
                                fallbackStreamUrl = tsUrl,
                                engine = SourceEngine.XTREAM,
                                sourceName = normalizedAccount.name,
                                headers = mapOf("User-Agent" to PRIMARY_USER_AGENT)
                            )
                        )
                        channels.size < maxChannelsPerCategory
                    }
                    if (channels.isNotEmpty()) {
                        LiveTvCategory(
                            id = "xt_${normalizedAccount.id.hashCode()}_$catId",
                            name = "$catName • ${normalizedAccount.name}",
                            channels = channels
                        )
                    } else {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    suspend fun fetchCatalogItems(
        account: XtreamAccountConfig,
        limitPerType: Int = 18
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val normalizedAccount = account.copy(baseUrl = normalizeBaseUrl(account.baseUrl))
        if (normalizedAccount.baseUrl.isBlank()) return@withContext emptyList()
        val results = mutableListOf<MediaItem>()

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
        lastNoteByAccount.remove(account.id)

        val categories = fetchCategoryMap(normalizedAccount, isSeries = false)
        val rawCandidates = java.util.Collections.synchronizedList(mutableListOf<VodCandidate>())

        fun processVodFields(fields: Map<String, String>, fallbackCategoryName: String): Boolean {
            val rawName = fields["name"].orEmpty()
                .ifBlank { fields["title"].orEmpty() }
                .ifBlank { fields["o_name"].orEmpty() }
                .trim()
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
            val isForeign = nonTargetForeignCategoryRegex.containsMatchIn(probe)
            val hindiHint = !isForeign && (
                probe.contains("hindi") || probe.contains("hin") ||
                    probe.contains("bolly") || probe.contains("dual") ||
                    (probe.contains("multi") && !probe.contains("multi-sub") && !probe.contains("multi sub"))
                )

            synchronized(rawCandidates) {
                rawCandidates.add(
                    VodCandidate(streamId, rawName, ext, directSrc, catName, matchScore, hindiHint)
                )
                if (rawCandidates.size > 28) {
                    rawCandidates.sortWith(
                        compareByDescending<VodCandidate> { if (preferHindi) it.isHindiHint else false }
                            .thenByDescending { !nonTargetForeignCategoryRegex.containsMatchIn("${it.rawName} ${it.categoryName}") }
                            .thenByDescending { it.matchScore }
                    )
                    while (rawCandidates.size > 14) rawCandidates.removeAt(rawCandidates.lastIndex)
                }
            }
            return true
        }

        if (categories.size >= 8) {
            val prioritized = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = false, targetYear = year)
                .filter { (_, catName) -> !nonTargetForeignCategoryRegex.containsMatchIn(catName) }
                .take(20)

            val deadlineMs = System.currentTimeMillis() + 20_000L
            for (batch in prioritized.chunked(2)) {
                if (System.currentTimeMillis() > deadlineMs) break
                coroutineScope {
                    batch.map { (catId, catName) ->
                        async(Dispatchers.IO) {
                            streamPlayerApiArray(
                                account = normalizedAccount,
                                action = "get_vod_streams",
                                extraParams = mapOf("category_id" to catId)
                            ) { fields -> processVodFields(fields, catName) }
                        }
                    }.awaitAll()
                }
                val hasStrong = synchronized(rawCandidates) {
                    rawCandidates.any { (preferHindi && it.isHindiHint && it.matchScore >= 90) || (!preferHindi && it.matchScore >= 95) }
                }
                if (hasStrong) break
            }
        }

        if (rawCandidates.isEmpty()) {
            val globalScanned = streamPlayerApiArray(normalizedAccount, "get_vod_streams") { fields ->
                processVodFields(fields, "")
                val exactReady = synchronized(rawCandidates) {
                    rawCandidates.count { it.matchScore >= 96 && (!preferHindi || it.isHindiHint) } >= 3
                }
                !exactReady
            }
            if (globalScanned == 0 && categories.isNotEmpty()) {
                val remaining = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = false, targetYear = year).take(22)
                val deadlineMs = System.currentTimeMillis() + 18_000L
                for (batch in remaining.chunked(2)) {
                    if (System.currentTimeMillis() > deadlineMs) break
                    coroutineScope {
                        batch.map { (catId, catName) ->
                            async(Dispatchers.IO) {
                                streamPlayerApiArray(normalizedAccount, "get_vod_streams", mapOf("category_id" to catId)) { fields ->
                                    processVodFields(fields, catName)
                                }
                            }
                        }.awaitAll()
                    }
                    if (synchronized(rawCandidates) { rawCandidates.isNotEmpty() }) break
                }
            }
        }

        val topCandidates = synchronized(rawCandidates) {
            rawCandidates
                .distinctBy { it.streamId }
                .sortedWith(
                    compareByDescending<VodCandidate> { if (preferHindi) it.isHindiHint else false }
                        .thenByDescending { !nonTargetForeignCategoryRegex.containsMatchIn("${it.rawName} ${it.categoryName}") }
                        .thenByDescending { it.matchScore }
                )
                .take(6)
        }

        val infoByStreamId = coroutineScope {
            topCandidates.take(2).map { cand ->
                async(Dispatchers.IO) {
                    cand.streamId to withTimeoutOrNull(3_500L) { fetchVodInfo(normalizedAccount, cand.streamId) }
                }
            }.awaitAll().toMap()
        }

        val resolved = mutableListOf<ResolvedStream>()
        val targetYearNum = year.take(4).toIntOrNull()

        for (cand in topCandidates) {
            val info = infoByStreamId[cand.streamId]
            var effectiveMatchScore = cand.matchScore
            if (info != null) {
                if (tmdbId != null && info.tmdbId != null && tmdbId > 0 && info.tmdbId > 0) {
                    if (tmdbId == info.tmdbId) effectiveMatchScore = 100
                    else if (cand.matchScore < 82) continue
                }
                val infoYearNum = info.releaseYear.take(4).toIntOrNull()
                if (effectiveMatchScore < 88 && infoYearNum != null && targetYearNum != null && abs(infoYearNum - targetYearNum) > 2) {
                    continue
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
        lastNoteByAccount.remove(account.id)

        val categories = fetchCategoryMap(normalizedAccount, isSeries = true)

        data class MatchedSeries(
            val seriesId: String,
            val rawName: String,
            val categoryName: String,
            val matchScore: Int,
            val isHindiHint: Boolean
        )

        val matched = java.util.Collections.synchronizedList(mutableListOf<MatchedSeries>())

        fun processSeriesFields(fields: Map<String, String>, fallbackCategoryName: String): Boolean {
            val rawName = fields["name"].orEmpty()
                .ifBlank { fields["title"].orEmpty() }
                .ifBlank { fields["o_name"].orEmpty() }
                .trim()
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
                targetTmdbId = tmdbId,
                isSeries = true
            )
            if (score < 72) return true

            val sid = validateStreamId(fields["series_id"], fields["id"])
            if (sid.isBlank()) return true

            val catName = resolveCategoryNames(fields, categories, fallbackCategoryName)
            val probe = "$rawName $catName".lowercase()
            val isForeign = nonTargetForeignCategoryRegex.containsMatchIn(probe)
            val hindiHint = !isForeign && (
                probe.contains("hindi") || probe.contains("hin") ||
                    probe.contains("bolly") || probe.contains("dual") ||
                    (probe.contains("multi") && !probe.contains("multi-sub") && !probe.contains("multi sub"))
                )

            synchronized(matched) {
                matched.add(MatchedSeries(sid, rawName, catName, score, hindiHint))
                if (matched.size > 20) {
                    matched.sortWith(
                        compareByDescending<MatchedSeries> { if (preferHindi) it.isHindiHint else false }
                            .thenByDescending { !nonTargetForeignCategoryRegex.containsMatchIn("${it.rawName} ${it.categoryName}") }
                            .thenByDescending { it.matchScore }
                    )
                    while (matched.size > 10) matched.removeAt(matched.lastIndex)
                }
            }
            return true
        }

        if (categories.size >= 8) {
            val prioritized = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = true)
                .filter { (_, catName) -> !nonTargetForeignCategoryRegex.containsMatchIn(catName) }
                .take(16)

            val deadlineMs = System.currentTimeMillis() + 18_000L
            for (batch in prioritized.chunked(2)) {
                if (System.currentTimeMillis() > deadlineMs) break
                coroutineScope {
                    batch.map { (catId, catName) ->
                        async(Dispatchers.IO) {
                            streamPlayerApiArray(normalizedAccount, "get_series", mapOf("category_id" to catId)) { fields ->
                                processSeriesFields(fields, catName)
                            }
                        }
                    }.awaitAll()
                }
                val hasStrongMatch = synchronized(matched) {
                    matched.any { (preferHindi && it.isHindiHint && it.matchScore >= 90) || (!preferHindi && it.matchScore >= 95) }
                }
                if (hasStrongMatch) break
            }
        }

        if (matched.isEmpty()) {
            val globalScanned = streamPlayerApiArray(normalizedAccount, "get_series") { fields ->
                processSeriesFields(fields, "")
                val exactReady = synchronized(matched) {
                    matched.count { it.matchScore >= 96 && (!preferHindi || it.isHindiHint) } >= 3
                }
                !exactReady
            }
            if (globalScanned == 0 && categories.isNotEmpty()) {
                val remaining = orderCategoriesForSearch(categories, originalLanguage, preferHindi, isSeries = true).take(20)
                val deadlineMs = System.currentTimeMillis() + 18_000L
                for (batch in remaining.chunked(2)) {
                    if (System.currentTimeMillis() > deadlineMs) break
                    coroutineScope {
                        batch.map { (catId, catName) ->
                            async(Dispatchers.IO) {
                                streamPlayerApiArray(normalizedAccount, "get_series", mapOf("category_id" to catId)) { fields ->
                                    processSeriesFields(fields, catName)
                                }
                            }
                        }.awaitAll()
                    }
                    if (synchronized(matched) { matched.isNotEmpty() }) break
                }
            }
        }

        val topSeries = synchronized(matched) {
            matched
                .distinctBy { it.seriesId }
                .sortedWith(
                    compareByDescending<MatchedSeries> { if (preferHindi) it.isHindiHint else false }
                        .thenByDescending { !nonTargetForeignCategoryRegex.containsMatchIn("${it.rawName} ${it.categoryName}") }
                        .thenByDescending { it.matchScore }
                )
                .take(4)
        }

        val parsedBySeriesId = mutableMapOf<String, ParsedSeriesInfo>()
        for (batch in topSeries.chunked(2)) {
            val batchResults = coroutineScope {
                batch.map { s ->
                    async(Dispatchers.IO) {
                        val rawInfo = withTimeoutOrNull(5_000L) {
                            callPlayerApi(normalizedAccount, "get_series_info", mapOf("series_id" to s.seriesId))
                        }
                        s.seriesId to rawInfo?.let { parseSeriesInfoResponse(normalizedAccount, it) }
                    }
                }.awaitAll()
            }
            batchResults.forEach { (sid, info) -> if (info != null) parsedBySeriesId[sid] = info }
        }

        val resolved = mutableListOf<ResolvedStream>()
        val targetYearNum = year.take(4).toIntOrNull()

        for (s in topSeries) {
            val parsed = parsedBySeriesId[s.seriesId] ?: continue

            var effectiveScore = s.matchScore
            if (tmdbId != null && parsed.tmdbId != null && tmdbId > 0 && parsed.tmdbId > 0) {
                if (tmdbId == parsed.tmdbId) effectiveScore = 100
                else if (s.matchScore < 82) continue
            }
            val infoYearNum = parsed.releaseYear.take(4).toIntOrNull()
            if (effectiveScore < 88 && infoYearNum != null && targetYearNum != null && abs(infoYearNum - targetYearNum) > 10) {
                continue
            }

            val pinnedSeason = explicitSeasonInNameRegex.find(s.rawName)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val ep = parsed.episodesBySeason[seasonNumber]?.firstOrNull { it.episodeNumber == episodeNumber }
                ?: parsed.episodesBySeason.values.flatten().firstOrNull {
                    it.seasonNumber == seasonNumber && it.episodeNumber == episodeNumber
                }
                ?: if (pinnedSeason == seasonNumber && parsed.episodesBySeason.size == 1) {
                    parsed.episodesBySeason.values.firstOrNull()?.firstOrNull { it.episodeNumber == episodeNumber }
                } else null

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
        return if (resolvedNames.isNotEmpty()) resolvedNames.take(2).joinToString(" / ") else fallbackCategoryName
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
            val audioTags = info?.optJSONObject("audio")?.optJSONObject("tags")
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

    private fun parseSeriesInfoResponse(account: XtreamAccountConfig, raw: String): ParsedSeriesInfo = runCatching {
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
                val epNum = ep.optString("episode_num").trim().toIntOrNull() ?: ep.optInt("episode_num", i + 1)
                val ext = sanitizeExtension(ep.optString("container_extension"))
                val directSrc = sanitizeDirectUrl(ep.optString("direct_source"))
                val info = ep.optJSONObject("info")
                val playUrl = directSrc ?: buildSeriesStreamUrl(account, epId, ext)

                episodesMap.getOrPut(epSeason) { mutableListOf() }.add(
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

        when (val episodesRaw = root.opt("episodes")) {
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

        ParsedSeriesInfo(seasons.sortedBy { it.seasonNumber }, sortedMap, tmdbVal, releaseYear, extraMeta)
    }.getOrDefault(ParsedSeriesInfo(emptyList(), emptyMap()))

    private fun orderCategoriesForSearch(
        categories: Map<String, String>,
        originalLanguage: String,
        preferHindi: Boolean,
        isSeries: Boolean,
        targetYear: String = ""
    ): List<Map.Entry<String, String>> {
        val lang = originalLanguage.trim().lowercase()
        val year4 = targetYear.trim().take(4)
        return categories.entries.sortedByDescending { (_, catName) ->
            val l = catName.lowercase()
            var weight = 0
            if (nonTargetForeignCategoryRegex.containsMatchIn(catName)) weight -= 20
            val isFalseCollection = l.contains("indiana jones") ||
                l.contains("indian idol") ||
                l.contains("collection") ||
                l.contains("beauties")
            if (isFalseCollection) weight -= 18

            if (preferHindi) {
                if (l.contains("hindi dub") || l.contains("hin dub")) weight += 10
                if (l.contains("hindi") || l.contains("bollywood") || l.contains("hin")) weight += 8
                if (!l.contains("indiana") && (l.contains("indian") || l.contains("india") || l.startsWith("in "))) weight += 7
                if (l.contains("dual") || (l.contains("multi") && !l.contains("sub"))) weight += 5
            }
            when (lang) {
                "hi" -> {
                    if (!l.contains("indiana") && (l.contains("bollywood") || l.contains("hindi") || l.contains("indian"))) weight += 8
                    if (l.contains("4k") && l.contains("indian")) weight += 5
                }
                "te", "ta", "ml", "kn" -> {
                    if (l.contains("south") && l.contains("hindi")) weight += 12
                    if (l.contains("south") || l.contains("hindi dub")) weight += 7
                    if (l.contains("tamil") || l.contains("telugu") || l.contains("malayalam") || l.contains("kannada")) weight += 3
                }
                "en" -> {
                    if (l.contains("english") && l.contains("hindi")) weight += 12
                    if (l.contains("hollywood") && l.contains("hindi")) weight += 12
                    if (l.contains("english") || l.contains("hollywood")) weight += 6
                }
            }
            if (year4.length == 4 && l.contains(year4)) weight += 10
            if (isSeries) {
                val isOttWebCat = l.contains("netflix") || l.contains("prime") || l.contains("amazon") ||
                    l.contains("hotstar") || l.contains("disney") || l.contains("jio") ||
                    l.contains("zee5") || l.contains("alt balaji") || l.contains("sony liv") ||
                    l.contains("sonyliv") || l.contains("hbo") || l.contains("max") ||
                    l.contains("apple tv") || l.contains("web series") || l.contains("web") ||
                    l.contains("hindi series") || l.contains("hindi web") || l.contains("bollywood series") ||
                    l.contains("multi language") || l.contains("multi-lang")
                if (isOttWebCat) weight += 16
                if (!l.contains("indiana") && (l.contains("srs | indian") || l.contains("in ◉ indian"))) weight += 10

                val isDailySoapOrChannel = l.contains("colors") || l.contains("star plus") ||
                    l.contains("zee tv") || l.contains("sony (set)") || l.contains("sony sab") ||
                    l.contains("sab tv") || l.contains("mtv") || l.contains("reality") ||
                    l.contains("soap") || l.contains("pakistani") || l.contains("24/7") ||
                    l.contains("bangla") || l.contains("marathi") || l.contains("gujarati") ||
                    l.contains("punjabi tv") || l.contains("bhojpuri") || l.contains("drama serial")
                if (isDailySoapOrChannel) weight -= 16
            }
            if (l.contains("cam")) weight -= 3
            if (l.contains("latest") || l.contains("new") || l.contains("2024") || l.contains("2025") || l.contains("2026") || l.contains("4k") || l.contains("fhd")) weight += 2
            weight
        }
    }

    private fun fetchLiveCategoryMap(account: XtreamAccountConfig): Map<String, String> {
        val key = "${account.baseUrl}|${account.username}|lcat"
        val now = System.currentTimeMillis()
        liveCatCache.get(key)?.let { (ts, map) -> if (now - ts < categoryTtlMs) return map }
        val raw = callPlayerApi(account, "get_live_categories") ?: return emptyMap()
        val map = parseCategoryMapJson(raw)
        if (map.isNotEmpty()) liveCatCache.put(key, now to map)
        return map
    }

    private fun fetchCategoryMap(account: XtreamAccountConfig, isSeries: Boolean): Map<String, String> {
        val cache = if (isSeries) seriesCatCache else vodCatCache
        val key = "${account.baseUrl}|${account.username}|${if (isSeries) "scat" else "vcat"}"
        val now = System.currentTimeMillis()
        cache.get(key)?.let { (ts, map) -> if (now - ts < categoryTtlMs) return map }
        val raw = callPlayerApi(account, if (isSeries) "get_series_categories" else "get_vod_categories") ?: return emptyMap()
        val map = parseCategoryMapJson(raw)
        if (map.isNotEmpty()) cache.put(key, now to map)
        return map
    }

    private fun parseCategoryMapJson(raw: String): Map<String, String> = runCatching {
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

    private fun streamPlayerApiArray(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap(),
        onItem: (Map<String, String>) -> Boolean
    ): Int {
        val interestingKeys = setOf(
            "stream_id", "id", "vod_id", "series_id", "num",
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
                            } else reader.skipValue()
                        }
                        else -> reader.skipValue()
                    }
                } else reader.skipValue()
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
                        JsonToken.BEGIN_ARRAY -> consumeArray(reader, reusableMap)
                        JsonToken.BEGIN_OBJECT -> {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                reader.nextName()
                                when (reader.peek()) {
                                    JsonToken.BEGIN_OBJECT -> {
                                        readItemObject(reader, reusableMap)
                                        if (reusableMap.containsKey("name") || reusableMap.containsKey("title") ||
                                            reusableMap.containsKey("stream_id") || reusableMap.containsKey("series_id")
                                        ) {
                                            scannedCount++
                                            if (!onItem(reusableMap)) return scannedCount
                                        }
                                    }
                                    JsonToken.BEGIN_ARRAY -> if (!consumeArray(reader, reusableMap)) return scannedCount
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
        val primaryResp = try {
            httpClient.newCall(primaryReq).execute()
        } catch (e: Exception) {
            lastNoteByAccount[account.id] = shortNetError(e)
            null
        }
        if (primaryResp != null) {
            if (primaryResp.isSuccessful) return primaryResp
            val code = primaryResp.code
            primaryResp.close()
            lastNoteByAccount[account.id] = "HTTP $code"
            if (code == 429) {
                runCatching { Thread.sleep(350L) }
            } else if (code !in setOf(400, 403, 406, 503)) {
                return null
            }
        }
        val fallbackReq = buildPlayerApiRequest(account, action, extraParams, FALLBACK_USER_AGENT) ?: return null
        val fallbackResp = try {
            httpClient.newCall(fallbackReq).execute()
        } catch (e: Exception) {
            lastNoteByAccount[account.id] = shortNetError(e)
            return null
        }
        if (!fallbackResp.isSuccessful) {
            lastNoteByAccount[account.id] = "HTTP ${fallbackResp.code}"
            fallbackResp.close()
            return null
        }
        return fallbackResp
    }

    private fun shortNetError(e: Exception): String = when (e) {
        is java.net.SocketTimeoutException -> "timeout on TV network"
        is java.net.UnknownHostException -> "DNS blocked/unreachable"
        is java.net.ConnectException -> "connection refused"
        else -> e.javaClass.simpleName
    }

    private fun callPlayerApi(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap()
    ): String? = runCatching {
        executePlayerApiWithFallback(account, action, extraParams)?.use { it.body?.string() }
    }.getOrNull()

    private fun validateStreamId(vararg candidates: String?): String {
        for (raw in candidates) {
            val cleaned = raw?.trim().orEmpty()
            if (cleaned.isNotBlank() && cleaned != "0" && !cleaned.equals("null", ignoreCase = true)) return cleaned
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
            (it.startsWith("http://", true) || it.startsWith("https://", true)) && !it.equals("null", true)
        }
    }

    fun buildLiveStreamUrl(account: XtreamAccountConfig, streamId: String, extension: String = "m3u8"): String {
        val cleanBase = normalizeBaseUrl(account.baseUrl)
        val cleanId = streamId.trim()
        val cleanExt = sanitizeExtension(extension)
        val baseHttp = cleanBase.toHttpUrlOrNull()
        return if (baseHttp != null) {
            baseHttp.newBuilder()
                .addPathSegment("live")
                .addPathSegment(account.username.trim())
                .addPathSegment(account.password.trim())
                .addPathSegment("$cleanId.$cleanExt")
                .build()
                .toString()
        } else {
            "$cleanBase/live/${account.username.trim()}/${account.password.trim()}/$cleanId.$cleanExt"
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
            "Mozilla/5.0 (Linux; Android 14; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        fun normalizeBaseUrl(raw: String): String {
            var trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) {
                trimmed = "http://$trimmed"
            }
            trimmed = trimmed.substringBefore("?").substringBefore("#").trimEnd('/')
            for (suffix in listOf("/player_api.php", "/panel_api.php", "/get.php", "/xmltv.php", "/c")) {
                if (trimmed.endsWith(suffix, ignoreCase = true)) {
                    trimmed = trimmed.dropLast(suffix.length).trimEnd('/')
                }
            }
            return trimmed
        }

        /**
         * Extracts `(baseUrl, username, password)` if a user pasted a full Xtream M3U/API link
         * like `http://host:port/get.php?username=USER&password=PASS&type=m3u_plus`.
         */
        fun extractCredentialsFromUrl(rawUrl: String): Triple<String, String, String>? {
            val trimmed = rawUrl.trim()
            if (trimmed.isBlank() || !trimmed.contains("?")) return null
            val candidate = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "http://$trimmed"
            }
            val parsed = candidate.toHttpUrlOrNull() ?: return null
            val user = parsed.queryParameter("username")?.trim()
                ?.ifBlank { parsed.queryParameter("user")?.trim() }
                .orEmpty()
            val pass = parsed.queryParameter("password")?.trim()
                ?.ifBlank { parsed.queryParameter("pass")?.trim() }
                .orEmpty()
            if (user.isBlank() || pass.isBlank()) return null
            val cleanBase = normalizeBaseUrl(candidate)
            if (cleanBase.isBlank()) return null
            return Triple(cleanBase, user, pass)
        }
    }
}