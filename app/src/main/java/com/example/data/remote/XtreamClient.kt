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
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Low-RAM Streaming Xtream Codes IPTV engine.
 * Uses Android's streaming JsonReader pull-parser directly on OkHttp ResponseBody streams so
 * huge 10,000+ item VOD/Series catalogs are scanned in O(1) RAM without ever caching raw
 * JSONArray dumps in memory, while preserving 100% accurate StreamMatcher & Hindi/Dubbed priority.
 */
class XtreamClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 8, readSeconds = 14)
) {
    private val vodCatCache = LruCache<String, Pair<Long, Map<String, String>>>(4)
    private val seriesCatCache = LruCache<String, Pair<Long, Map<String, String>>>(4)
    private val categoryTtlMs = TimeUnit.MINUTES.toMillis(15)

    fun clearMemoryCache() {
        vodCatCache.evictAll()
        seriesCatCache.evictAll()
    }

    suspend fun fetchCatalogItems(
        account: XtreamAccountConfig,
        limitPerType: Int = 18
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<MediaItem>()

        // Stream VOD items and stop reading the HTTP stream as soon as limitPerType is reached
        var vodCount = 0
        streamPlayerApiArray(account, "get_vod_streams") { fields ->
            if (vodCount >= limitPerType) return@streamPlayerApiArray false
            val streamId = fields["stream_id"].orEmpty()
            val name = fields["name"].orEmpty().trim()
            if (name.isBlank() || streamId.isBlank() || streamId == "0") return@streamPlayerApiArray true

            val ext = fields["container_extension"].orEmpty().ifBlank { "mp4" }
            val poster = fields["stream_icon"]?.takeIf { it.startsWith("http") }
            val directUrl = buildMovieStreamUrl(account, streamId, ext)
            results.add(
                MediaItem(
                    id = "xtream_m_${account.id.hashCode()}_$streamId",
                    tmdbId = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull(),
                    title = StreamMatcher.cleanTitle(name).replaceFirstChar { it.uppercase() }.ifBlank { name },
                    originalTitle = name,
                    overview = "Available directly via ${account.name} (Xtream IPTV).",
                    posterUrl = poster,
                    backdropUrl = poster,
                    releaseYear = StreamMatcher.extractYear(name),
                    rating = fields["rating"]?.toDoubleOrNull() ?: 7.5,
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
            vodCount++
            vodCount < limitPerType
        }

        // Stream Series items and stop immediately once limitPerType is collected
        var seriesCount = 0
        streamPlayerApiArray(account, "get_series") { fields ->
            if (seriesCount >= limitPerType) return@streamPlayerApiArray false
            val seriesId = fields["series_id"].orEmpty()
            val name = fields["name"].orEmpty().trim()
            if (name.isBlank() || seriesId.isBlank() || seriesId == "0") return@streamPlayerApiArray true

            val poster = fields["cover"]?.takeIf { it.startsWith("http") }
            results.add(
                MediaItem(
                    id = "xtream_s_${account.id.hashCode()}_$seriesId",
                    tmdbId = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull(),
                    title = StreamMatcher.cleanTitle(name).replaceFirstChar { it.uppercase() }.ifBlank { name },
                    originalTitle = name,
                    overview = fields["plot"].orEmpty().take(260)
                        .ifBlank { "Series on ${account.name} (Xtream IPTV)." },
                    posterUrl = poster,
                    backdropUrl = poster,
                    releaseYear = fields["releaseDate"].orEmpty().take(4).ifBlank { StreamMatcher.extractYear(name) },
                    rating = fields["rating"]?.toDoubleOrNull() ?: 7.8,
                    mediaType = MediaType.SERIES,
                    sourceTag = "XTREAM",
                    directSourceId = account.id,
                    directStreamId = seriesId,
                    directXtreamUrl = account.baseUrl,
                    directXtreamUser = account.username,
                    directXtreamPass = account.password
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
                            overview = info?.optString("plot", "").orEmpty().take(240),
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
        preferHindi: Boolean = true,
        originalLanguage: String = ""
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val categories = fetchCategoryMap(account, isSeries = false)
        val candidates = mutableListOf<ResolvedStream>()

        fun processVodFields(fields: Map<String, String>, fallbackCategoryName: String): Boolean {
            val rawName = fields["name"].orEmpty().trim()
            if (rawName.isBlank()) return true

            val entryTmdb = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull()
            val entryYear = fields["year"].orEmpty()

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
            if (streamId.isBlank() || streamId == "0") return true
            val ext = fields["container_extension"].orEmpty().ifBlank { "mp4" }
            val catName = categories[fields["category_id"]]?.ifBlank { fallbackCategoryName } ?: fallbackCategoryName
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
                    preferHindi = preferHindi,
                    originalLanguage = originalLanguage
                )
            )
            if (candidates.size > 16) {
                candidates.sortWith(
                    compareByDescending<ResolvedStream> { if (preferHindi) it.isHindiPriority else false }
                        .thenByDescending { it.priorityScore }
                )
                while (candidates.size > 8) candidates.removeAt(candidates.lastIndex)
            }
            return true
        }

        // 1. Stream ALL VOD entries across ALL categories in O(1) RAM
        val globalScanned = streamPlayerApiArray(account, "get_vod_streams") { fields ->
            processVodFields(fields, "")
        }

        // 2. If server restricts unfiltered get_vod_streams, scan ALL VOD categories (Hindi/Dubbed categories first)
        if (globalScanned == 0 && categories.isNotEmpty()) {
            val orderedCategories = categories.entries.sortedByDescending { (_, catName) ->
                val l = catName.lowercase()
                when {
                    l.contains("hindi") || l.contains("dub") || l.contains("bollywood") -> 3
                    l.contains("indian") || l.contains("south") || l.contains("dual") || l.contains("multi") -> 2
                    l.contains("english") || l.contains("hollywood") || l.contains("4k") -> 1
                    else -> 0
                }
            }
            for ((catId, catName) in orderedCategories) {
                streamPlayerApiArray(
                    account = account,
                    action = "get_vod_streams",
                    extraParams = mapOf("category_id" to catId)
                ) { fields ->
                    processVodFields(fields, catName)
                }
            }
        }

        candidates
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
        val categories = fetchCategoryMap(account, isSeries = true)

        data class MatchedSeries(
            val seriesId: String,
            val rawName: String,
            val categoryName: String,
            val matchScore: Int,
            val isHindiHint: Boolean
        )

        val matched = mutableListOf<MatchedSeries>()

        fun processSeriesFields(fields: Map<String, String>, fallbackCategoryName: String): Boolean {
            val rawName = fields["name"].orEmpty().trim()
            if (rawName.isBlank()) return true

            val entryTmdb = fields["tmdb"]?.toIntOrNull() ?: fields["tmdb_id"]?.toIntOrNull()
            val entryYear = fields["releaseDate"].orEmpty().take(4)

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

            val sid = fields["series_id"].orEmpty()
            if (sid.isBlank() || sid == "0") return true
            val catName = categories[fields["category_id"]]?.ifBlank { fallbackCategoryName } ?: fallbackCategoryName
            val probe = "$rawName $catName".lowercase()
            val hindiHint = probe.contains("hindi") || probe.contains("dub") ||
                probe.contains("dual") || probe.contains("multi") || probe.contains("indian")

            matched.add(MatchedSeries(sid, rawName, catName, score, hindiHint))
            if (matched.size > 12) {
                matched.sortWith(
                    compareByDescending<MatchedSeries> { if (preferHindi) it.isHindiHint else false }
                        .thenByDescending { it.matchScore }
                )
                while (matched.size > 6) matched.removeAt(matched.lastIndex)
            }
            return true
        }

        // 1. Stream ALL Series across ALL categories in O(1) RAM
        val globalScanned = streamPlayerApiArray(account, "get_series") { fields ->
            processSeriesFields(fields, "")
        }

        // 2. Fallback: if server restricts unfiltered get_series, scan ALL series categories
        if (globalScanned == 0 && categories.isNotEmpty()) {
            val orderedCategories = categories.entries.sortedByDescending { (_, catName) ->
                val l = catName.lowercase()
                when {
                    l.contains("hindi") || l.contains("dub") || l.contains("indian") -> 3
                    l.contains("web") || l.contains("netflix") || l.contains("prime") || l.contains("hotstar") -> 2
                    l.contains("english") || l.contains("dual") || l.contains("multi") -> 1
                    else -> 0
                }
            }
            for ((catId, catName) in orderedCategories) {
                streamPlayerApiArray(
                    account = account,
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
                        preferHindi = preferHindi,
                        originalLanguage = originalLanguage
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
        cache.get(key)?.let { (ts, map) -> if (now - ts < categoryTtlMs) return map }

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

        if (map.isNotEmpty()) cache.put(key, now to map)
        return map
    }

    /**
     * Pull-parses an Xtream player_api.php JSON array one object at a time directly from the
     * network InputStream using JsonReader, keeping peak RAM constant (~8 KB) regardless of
     * whether the provider returns 500 or 50,000 items.
     */
    private fun streamPlayerApiArray(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap(),
        onItem: (Map<String, String>) -> Boolean
    ): Int {
        val interestingKeys = setOf(
            "stream_id", "series_id", "name", "container_extension",
            "stream_icon", "cover", "category_id", "tmdb", "tmdb_id",
            "year", "releaseDate", "rating", "plot"
        )
        var scannedCount = 0
        runCatching {
            val req = buildPlayerApiRequest(account, action, extraParams) ?: return 0
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return 0
                val body = resp.body ?: return 0
                JsonReader(BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8), 8192)).use { reader ->
                    reader.isLenient = true
                    if (reader.peek() != JsonToken.BEGIN_ARRAY) return 0
                    reader.beginArray()
                    val reusableMap = HashMap<String, String>(16)
                    while (reader.hasNext()) {
                        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                            reader.skipValue()
                            continue
                        }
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
                        scannedCount++
                        val shouldContinue = onItem(reusableMap)
                        if (!shouldContinue) return scannedCount
                    }
                    reader.endArray()
                }
            }
        }
        return scannedCount
    }

    private fun buildPlayerApiRequest(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap()
    ): Request? {
        val base = account.baseUrl.trimEnd('/')
        val urlBuilder = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder() ?: return null
        urlBuilder
            .addQueryParameter("username", account.username)
            .addQueryParameter("password", account.password)
            .addQueryParameter("action", action)
        extraParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        return Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", "IPTVSmartersPro/3.0")
            .header("Accept", "application/json")
            .build()
    }

    private fun callPlayerApi(
        account: XtreamAccountConfig,
        action: String,
        extraParams: Map<String, String> = emptyMap()
    ): String? = runCatching {
        val req = buildPlayerApiRequest(account, action, extraParams) ?: return null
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
