package com.example.data.remote

import android.util.LruCache
import com.example.data.local.AppDao
import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaDetails
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.SeasonInfo
import com.example.data.model.SortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class TmdbClient(
    @Suppress("UNUSED_PARAMETER") private val appDao: AppDao,
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    // Strictly bounded in-memory LRU cache (zero catalog JSON written to internal storage)
    private val memoryCache = LruCache<String, Pair<Long, String>>(32)
    private val cacheTtlMs = TimeUnit.MINUTES.toMillis(10)

    @Volatile
    private var indiaProviderDirectoryCache: Pair<Long, Map<Int, String>>? = null
    private val providerDirectoryTtlMs = TimeUnit.HOURS.toMillis(6)

    // Verified TMDB TV Network IDs for genuine OTT Web Series platforms (excludes StarPlus/Colors/Zee TV/SAB TV daily soaps)
    private val ottOriginalNetworkIds = mapOf(
        8 to listOf(213),                 // Netflix
        119 to listOf(1024),              // Amazon Prime Video
        122 to listOf(3919, 2739),        // Disney+ Hotstar / Disney+
        220 to listOf(6563, 2667),        // JioCinema / Voot
        237 to listOf(3758),              // SonyLIV Originals
        232 to listOf(3510),              // ZEE5 Originals
        515 to listOf(3409, 5289, 2777),  // MX Player / Amazon miniTV / TVFPlay
        350 to listOf(2552),              // Apple TV+
        1899 to listOf(49, 3186, 6783)    // HBO / Max
    )

    private val allIndianOttOriginalNetworksParam =
        "213|1024|3919|3758|3510|3409|5289|6563|2777|2667|2475"

    fun clearMemoryCache() {
        memoryCache.evictAll()
        indiaProviderDirectoryCache = null
    }

    private fun todayDateIso(): String {
        val cal = java.util.Calendar.getInstance()
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    /**
     * Dynamically fetches TMDB's live India watch-provider directory so platform rebrands
     * (e.g. Amazon MX Player / miniTV, JioHotstar / Hotstar) automatically resolve to every active ID.
     */
    private suspend fun getIndiaProviderDirectory(): Map<Int, String> {
        val cached = indiaProviderDirectoryCache
        val now = System.currentTimeMillis()
        if (cached != null && (now - cached.first) < providerDirectoryTtlMs && cached.second.isNotEmpty()) {
            return cached.second
        }
        val map = coroutineScope {
            val movieProvDeferred = async {
                executeGet("/watch/providers/movie", mapOf("watch_region" to "IN"))
            }
            val tvProvDeferred = async {
                executeGet("/watch/providers/tv", mapOf("watch_region" to "IN"))
            }
            val combined = linkedMapOf<Int, String>()
            listOfNotNull(movieProvDeferred.await(), tvProvDeferred.await()).forEach { raw ->
                runCatching {
                    val arr = JSONObject(raw).optJSONArray("results") ?: return@runCatching
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optInt("provider_id", 0)
                        val name = obj.optString("provider_name", "").trim()
                        if (id > 0 && name.isNotBlank()) combined[id] = name
                    }
                }
            }
            combined
        }
        if (map.isNotEmpty()) {
            indiaProviderDirectoryCache = now to map
        }
        return map
    }

    private suspend fun resolveProviderParam(providerId: Int, region: String): String {
        if (!region.equals("IN", ignoreCase = true)) return providerId.toString()
        val dir = getIndiaProviderDirectory()
        val ids = linkedSetOf(providerId)

        fun addMatching(predicate: (String) -> Boolean) {
            dir.forEach { (id, name) ->
                if (predicate(name.lowercase())) ids.add(id)
            }
        }

        when (providerId) {
            8 -> addMatching { it == "netflix" || it.contains("netflix standard") }
            119 -> addMatching {
                (it.contains("amazon prime") || it == "prime video") &&
                    !it.contains("channel") && !it.contains("mx player")
            }
            122 -> addMatching { it.contains("hotstar") || it.contains("jiohotstar") }
            220 -> addMatching { it.contains("jiocinema") || it.contains("jio cinema") || it.contains("jiohotstar") }
            237 -> addMatching { it.contains("sonyliv") || it.contains("sony liv") }
            232 -> addMatching { it.contains("zee5") || it.contains("zee 5") }
            515 -> addMatching {
                it.contains("mx player") || it.contains("mxplayer") ||
                    it.contains("minitv") || it.contains("mini tv") || it.contains("amazon mx")
            }
            350 -> addMatching { it.contains("apple tv") }
        }
        return ids.joinToString("|")
    }

    suspend fun fetchBollywoodLatestMovies(): List<MediaItem> {
        val today = todayDateIso()
        val json = fetchCachedJson(
            cacheKey = "tmdb_v3_bollywood_latest",
            path = "/discover/movie",
            params = mapOf(
                "with_original_language" to "hi",
                "sort_by" to "primary_release_date.desc",
                "primary_release_date.lte" to today,
                "vote_count.gte" to "5",
                "include_adult" to "false"
            )
        ) ?: return emptyList()
        return parseMediaList(json, forcedType = MediaType.MOVIE, filterSoaps = false)
    }

    suspend fun fetchSouthLatestMovies(): List<MediaItem> {
        val today = todayDateIso()
        val json = fetchCachedJson(
            cacheKey = "tmdb_v3_south_latest",
            path = "/discover/movie",
            params = mapOf(
                "with_original_language" to "te|ta|ml|kn",
                "sort_by" to "primary_release_date.desc",
                "primary_release_date.lte" to today,
                "vote_count.gte" to "5",
                "include_adult" to "false"
            )
        ) ?: return emptyList()
        return parseMediaList(json, forcedType = MediaType.MOVIE, filterSoaps = false)
    }

    suspend fun fetchHollywoodLatestMovies(): List<MediaItem> {
        val today = todayDateIso()
        val json = fetchCachedJson(
            cacheKey = "tmdb_v3_hollywood_latest",
            path = "/discover/movie",
            params = mapOf(
                "with_original_language" to "en",
                "sort_by" to "primary_release_date.desc",
                "primary_release_date.lte" to today,
                "vote_count.gte" to "40",
                "include_adult" to "false"
            )
        ) ?: return emptyList()
        return parseMediaList(json, forcedType = MediaType.MOVIE, filterSoaps = false)
    }

    suspend fun fetchActionAdventureMix(): List<MediaItem> {
        val today = todayDateIso()
        val json = fetchCachedJson(
            cacheKey = "tmdb_v3_action_adventure_mix",
            path = "/discover/movie",
            params = mapOf(
                "with_genres" to "28|12",
                "with_original_language" to "hi|te|ta|ml|kn|en",
                "sort_by" to "popularity.desc",
                "primary_release_date.lte" to today,
                "vote_count.gte" to "25",
                "include_adult" to "false"
            )
        ) ?: return emptyList()
        return parseMediaList(json, forcedType = MediaType.MOVIE, filterSoaps = false)
    }

    suspend fun fetchThrillerSuspenseMix(): List<MediaItem> {
        val today = todayDateIso()
        val json = fetchCachedJson(
            cacheKey = "tmdb_v3_thriller_suspense_mix",
            path = "/discover/movie",
            params = mapOf(
                "with_genres" to "53",
                "with_original_language" to "hi|te|ta|ml|kn|en",
                "sort_by" to "popularity.desc",
                "primary_release_date.lte" to today,
                "vote_count.gte" to "20",
                "include_adult" to "false"
            )
        ) ?: return emptyList()
        return parseMediaList(json, forcedType = MediaType.MOVIE, filterSoaps = false)
    }

    suspend fun fetchCrimeMysteryMix(filterSoaps: Boolean): List<MediaItem> = coroutineScope {
        val today = todayDateIso()
        val moviesDeferred = async {
            fetchCachedJson(
                cacheKey = "tmdb_v3_crime_mystery_m",
                path = "/discover/movie",
                params = mapOf(
                    "with_genres" to "80|9648",
                    "with_original_language" to "hi|te|ta|ml|kn|en",
                    "sort_by" to "primary_release_date.desc",
                    "primary_release_date.lte" to today,
                    "vote_count.gte" to "20",
                    "include_adult" to "false"
                )
            )
        }
        val tvDeferred = async {
            fetchCachedJson(
                cacheKey = "tmdb_v3_crime_mystery_tv",
                path = "/discover/tv",
                params = mapOf(
                    "with_genres" to "80|9648",
                    "sort_by" to "popularity.desc",
                    "without_genres" to "10766,10767,10763,10764,10762",
                    "vote_count.gte" to "20"
                )
            )
        }
        val movies = moviesDeferred.await()?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        val series = tvDeferred.await()?.let { parseMediaList(it, MediaType.SERIES, filterSoaps) }.orEmpty()
        interleaveLists(movies, series)
    }

    /**
     * Fetches genuine Trending Hindi OTT Web Series (Top 1 to 10) with strict daily-soap elimination:
     * 1. Queries pure OTT original networks (Netflix, Prime, Hotstar, SonyLIV, ZEE5, MX Player, miniTV, JioCinema, TVF)
     *    so linear broadcast daily soaps (StarPlus, Colors, Zee TV, SAB TV, Sony TV) are excluded at the API level.
     * 2. Supplements with Indian OTT watch-provider web series (2018+, scripted/miniseries only) and verifies
     *    top extra candidates against broadcast-TV soap networks and episode count (<75 episodes).
     */
    suspend fun fetchTrendingHindiWebSeries(filterSoaps: Boolean): List<MediaItem> = coroutineScope {
        val today = todayDateIso()
        val ottNetworksDeferred = async {
            fetchCachedJson(
                cacheKey = "tmdb_v3_hindi_ott_networks_series",
                path = "/discover/tv",
                params = mapOf(
                    "with_original_language" to "hi",
                    "with_origin_country" to "IN",
                    "with_networks" to allIndianOttOriginalNetworksParam,
                    "sort_by" to "popularity.desc",
                    "without_genres" to "10766,10767,10763,10764,10762,10751",
                    "first_air_date.gte" to "2016-01-01",
                    "first_air_date.lte" to today,
                    "vote_count.gte" to "4"
                )
            )
        }

        val ottProvidersParamDeferred = async {
            listOf(8, 119, 122, 220, 237, 232, 515)
                .map { async { resolveProviderParam(it, "IN") } }
                .awaitAll()
                .flatMap { it.split("|") }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString("|")
        }

        val ottNetworkItems = ottNetworksDeferred.await()
            ?.let { parseMediaList(it, forcedType = MediaType.SERIES, filterSoaps = filterSoaps, strictWebSeriesOnly = filterSoaps) }
            .orEmpty()

        val allOttProviderParam = ottProvidersParamDeferred.await().ifBlank { "8|119|122|220|237|232|515" }
        val ottProviderJson = fetchCachedJson(
            cacheKey = "tmdb_v3_hindi_ott_providers_series",
            path = "/discover/tv",
            params = mapOf(
                "with_original_language" to "hi",
                "with_origin_country" to "IN",
                "watch_region" to "IN",
                "with_watch_providers" to allOttProviderParam,
                "with_type" to "4|2",
                "sort_by" to "popularity.desc",
                "without_genres" to "10766,10767,10763,10764,10762,10751",
                "first_air_date.gte" to "2018-01-01",
                "first_air_date.lte" to today,
                "vote_count.gte" to "6"
            )
        )

        val ottProviderItems = ottProviderJson
            ?.let { parseMediaList(it, forcedType = MediaType.SERIES, filterSoaps = filterSoaps, strictWebSeriesOnly = filterSoaps) }
            .orEmpty()

        if (!filterSoaps) {
            return@coroutineScope (ottNetworkItems + ottProviderItems).distinctBy { it.id }
        }

        // Verify any extra provider-only candidates against broadcast soap networks & daily-serial episode counts
        val networkIdsSet = ottNetworkItems.map { it.id }.toSet()
        val extraCandidates = ottProviderItems.filter { it.id !in networkIdsSet }.take(12)
        val verifiedExtras = extraCandidates.map { item ->
            async {
                if (isConfirmedDailySoapViaDetails(item)) null else item
            }
        }.awaitAll().filterNotNull()

        // Also double-check the top OTT-network items in case a linear serial was cross-tagged with an OTT network
        val verifiedPrimary = ottNetworkItems.take(14).map { item ->
            async {
                if (isConfirmedDailySoapViaDetails(item)) null else item
            }
        }.awaitAll().filterNotNull()

        val remainingPrimary = ottNetworkItems.drop(14)
        (verifiedPrimary + verifiedExtras + remainingPrimary).distinctBy { it.id }
    }

    /**
     * Balanced multi-language OTT discovery:
     * For Indian OTTs (SonyLIV, ZEE5, Prime Video, MX Player, Hotstar, JioCinema, Netflix), fetches
     * Hindi + South Indian (Telugu/Tamil/Malayalam/Kannada) + English releases in parallel (both Movies
     * and Web Series) with daily-soap filtering and interleaves them evenly so no single language drowns out others.
     */
    suspend fun discoverByOttPlatform(
        providerId: Int,
        region: String = "IN",
        sortOption: SortOption = SortOption.POPULAR,
        filterSoaps: Boolean = true,
        mediaTypeFilter: MediaType? = null
    ): List<MediaItem> = coroutineScope {
        val today = todayDateIso()
        val providerParam = resolveProviderParam(providerId, region)
        val ottNetworks = ottOriginalNetworkIds[providerId].orEmpty().joinToString("|")

        val movieSort = when (sortOption) {
            SortOption.POPULAR -> "popularity.desc"
            SortOption.LATEST -> "primary_release_date.desc"
            SortOption.TOP_RATED -> "vote_average.desc"
        }
        val tvSort = when (sortOption) {
            SortOption.POPULAR -> "popularity.desc"
            SortOption.LATEST -> "first_air_date.desc"
            SortOption.TOP_RATED -> "vote_average.desc"
        }

        val includeMovies = mediaTypeFilter == null || mediaTypeFilter == MediaType.MOVIE
        val includeSeries = mediaTypeFilter == null || mediaTypeFilter == MediaType.SERIES

        // Global US-only platforms (e.g. Max/HBO, Apple TV+) keep straightforward Movie + Series interleave
        if (!region.equals("IN", ignoreCase = true) || providerId == 350 || providerId == 1899) {
            val moviesDeferred = async {
                if (!includeMovies) null else fetchCachedJson(
                    cacheKey = "tmdb_v3_ott_g_m_${providerId}_${region}_${sortOption.name}",
                    path = "/discover/movie",
                    params = mapOf(
                        "with_watch_providers" to providerParam,
                        "watch_region" to region,
                        "sort_by" to movieSort,
                        "primary_release_date.lte" to today,
                        "vote_count.gte" to "15",
                        "include_adult" to "false"
                    )
                )
            }
            val tvDeferred = async {
                if (!includeSeries) null else fetchCachedJson(
                    cacheKey = "tmdb_v3_ott_g_tv_${providerId}_${region}_${sortOption.name}",
                    path = "/discover/tv",
                    params = mapOf(
                        "with_watch_providers" to providerParam,
                        "watch_region" to region,
                        "sort_by" to tvSort,
                        "first_air_date.lte" to today,
                        "without_genres" to "10766,10767,10763,10764",
                        "vote_count.gte" to "12"
                    )
                )
            }
            val movies = moviesDeferred.await()?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
            val series = tvDeferred.await()?.let { parseMediaList(it, MediaType.SERIES, filterSoaps) }.orEmpty()
            return@coroutineScope interleaveLists(movies, series)
        }

        // Indian OTT platforms: fetch Hindi + South + English Movies & Web Series in parallel
        val hindiMoviesDeferred = async {
            if (!includeMovies) emptyList() else fetchCachedJson(
                cacheKey = "tmdb_v3_ott_hi_m_${providerId}_${sortOption.name}",
                path = "/discover/movie",
                params = mapOf(
                    "with_watch_providers" to providerParam,
                    "watch_region" to "IN",
                    "with_original_language" to "hi",
                    "sort_by" to movieSort,
                    "primary_release_date.lte" to today,
                    "vote_count.gte" to "2",
                    "include_adult" to "false"
                )
            )?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        }

        val hindiSeriesDeferred = async {
            if (!includeSeries) emptyList() else {
                val byProviderDeferred = async {
                    fetchCachedJson(
                        cacheKey = "tmdb_v3_ott_hi_tv_${providerId}_${sortOption.name}",
                        path = "/discover/tv",
                        params = mapOf(
                            "with_watch_providers" to providerParam,
                            "watch_region" to "IN",
                            "with_original_language" to "hi",
                            "sort_by" to tvSort,
                            "without_genres" to "10766,10767,10763,10764,10762",
                            "first_air_date.gte" to "2016-01-01",
                            "first_air_date.lte" to today,
                            "vote_count.gte" to "2"
                        )
                    )?.let { parseMediaList(it, MediaType.SERIES, filterSoaps, strictWebSeriesOnly = filterSoaps) }.orEmpty()
                }
                val byNetworkDeferred = async {
                    if (ottNetworks.isBlank()) emptyList() else fetchCachedJson(
                        cacheKey = "tmdb_v3_ott_hi_net_${providerId}_${sortOption.name}",
                        path = "/discover/tv",
                        params = mapOf(
                            "with_networks" to ottNetworks,
                            "with_original_language" to "hi",
                            "sort_by" to tvSort,
                            "without_genres" to "10766,10767,10763,10764,10762",
                            "first_air_date.gte" to "2016-01-01",
                            "first_air_date.lte" to today,
                            "vote_count.gte" to "2"
                        )
                    )?.let { parseMediaList(it, MediaType.SERIES, filterSoaps, strictWebSeriesOnly = filterSoaps) }.orEmpty()
                }
                // Put verified OTT network originals first so SonyLIV/ZEE5/MX Player/Prime Hindi web series always shine!
                (byNetworkDeferred.await() + byProviderDeferred.await()).distinctBy { it.id }
            }
        }

        val southMoviesDeferred = async {
            if (!includeMovies) emptyList() else fetchCachedJson(
                cacheKey = "tmdb_v3_ott_south_m_${providerId}_${sortOption.name}",
                path = "/discover/movie",
                params = mapOf(
                    "with_watch_providers" to providerParam,
                    "watch_region" to "IN",
                    "with_original_language" to "te|ta|ml|kn",
                    "sort_by" to movieSort,
                    "primary_release_date.lte" to today,
                    "vote_count.gte" to "2",
                    "include_adult" to "false"
                )
            )?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        }

        val southSeriesDeferred = async {
            if (!includeSeries) emptyList() else fetchCachedJson(
                cacheKey = "tmdb_v3_ott_south_tv_${providerId}_${sortOption.name}",
                path = "/discover/tv",
                params = mapOf(
                    "with_watch_providers" to providerParam,
                    "watch_region" to "IN",
                    "with_original_language" to "te|ta|ml|kn",
                    "sort_by" to tvSort,
                    "without_genres" to "10766,10767,10763,10764,10762",
                    "first_air_date.gte" to "2016-01-01",
                    "first_air_date.lte" to today,
                    "vote_count.gte" to "2"
                )
            )?.let { parseMediaList(it, MediaType.SERIES, filterSoaps, strictWebSeriesOnly = filterSoaps) }.orEmpty()
        }

        val englishMoviesDeferred = async {
            if (!includeMovies) emptyList() else fetchCachedJson(
                cacheKey = "tmdb_v3_ott_en_m_${providerId}_${sortOption.name}",
                path = "/discover/movie",
                params = mapOf(
                    "with_watch_providers" to providerParam,
                    "watch_region" to "IN",
                    "with_original_language" to "en",
                    "sort_by" to movieSort,
                    "primary_release_date.lte" to today,
                    "vote_count.gte" to "10",
                    "include_adult" to "false"
                )
            )?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        }

        val englishSeriesDeferred = async {
            if (!includeSeries) emptyList() else fetchCachedJson(
                cacheKey = "tmdb_v3_ott_en_tv_${providerId}_${sortOption.name}",
                path = "/discover/tv",
                params = mapOf(
                    "with_watch_providers" to providerParam,
                    "watch_region" to "IN",
                    "with_original_language" to "en",
                    "sort_by" to tvSort,
                    "without_genres" to "10766,10767,10763,10764,10762",
                    "first_air_date.lte" to today,
                    "vote_count.gte" to "10"
                )
            )?.let { parseMediaList(it, MediaType.SERIES, filterSoaps) }.orEmpty()
        }

        val hindiMix = interleaveLists(hindiSeriesDeferred.await(), hindiMoviesDeferred.await())
        val southMix = interleaveLists(southMoviesDeferred.await(), southSeriesDeferred.await())
        val englishMix = interleaveLists(englishMoviesDeferred.await(), englishSeriesDeferred.await())

        val combined = interleaveMany(listOf(hindiMix, southMix, englishMix))
        if (combined.isNotEmpty()) {
            return@coroutineScope combined
        }

        // Fallback if regional watch-provider index is temporarily empty (e.g. brand-new provider rebrand)
        val fallbackMovies = if (!includeMovies) emptyList() else fetchCachedJson(
            cacheKey = "tmdb_v3_ott_fb_m_${providerId}_${sortOption.name}",
            path = "/discover/movie",
            params = mapOf(
                "with_watch_providers" to providerParam,
                "watch_region" to "IN",
                "sort_by" to movieSort,
                "primary_release_date.lte" to today,
                "vote_count.gte" to "3",
                "include_adult" to "false"
            )
        )?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()

        val fallbackSeries = if (!includeSeries) emptyList() else fetchCachedJson(
            cacheKey = "tmdb_v3_ott_fb_tv_${providerId}_${sortOption.name}",
            path = "/discover/tv",
            params = mapOf(
                "with_watch_providers" to providerParam,
                "watch_region" to "IN",
                "sort_by" to tvSort,
                "first_air_date.lte" to today,
                "vote_count.gte" to "3",
                "without_genres" to "10766,10767,10763,10764,10762"
            )
        )?.let { parseMediaList(it, MediaType.SERIES, filterSoaps, strictWebSeriesOnly = filterSoaps) }.orEmpty()

        interleaveLists(fallbackMovies, fallbackSeries)
    }

    suspend fun discoverByGenre(
        movieGenreId: Int,
        tvGenreId: Int,
        sortOption: SortOption = SortOption.POPULAR,
        filterSoaps: Boolean = true
    ): List<MediaItem> = coroutineScope {
        val movieSort = when (sortOption) {
            SortOption.POPULAR -> "popularity.desc"
            SortOption.LATEST -> "primary_release_date.desc"
            SortOption.TOP_RATED -> "vote_average.desc"
        }
        val tvSort = when (sortOption) {
            SortOption.POPULAR -> "popularity.desc"
            SortOption.LATEST -> "first_air_date.desc"
            SortOption.TOP_RATED -> "vote_average.desc"
        }
        val moviesDeferred = async {
            fetchCachedJson(
                cacheKey = "tmdb_v3_genre_m_${movieGenreId}_${sortOption.name}",
                path = "/discover/movie",
                params = mapOf(
                    "with_genres" to movieGenreId.toString(),
                    "with_original_language" to "hi|te|ta|ml|kn|en",
                    "sort_by" to movieSort,
                    "vote_count.gte" to "25",
                    "include_adult" to "false"
                )
            )
        }
        val tvDeferred = async {
            fetchCachedJson(
                cacheKey = "tmdb_v3_genre_tv_${tvGenreId}_${sortOption.name}",
                path = "/discover/tv",
                params = mapOf(
                    "with_genres" to tvGenreId.toString(),
                    "with_original_language" to "hi|te|ta|ml|kn|en",
                    "sort_by" to tvSort,
                    "without_genres" to "10766,10767,10763,10764,10762",
                    "vote_count.gte" to "15"
                )
            )
        }
        val movies = moviesDeferred.await()?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        val series = tvDeferred.await()?.let { parseMediaList(it, MediaType.SERIES, filterSoaps) }.orEmpty()
        interleaveLists(movies, series)
    }

    /**
     * Checks cached TMDB `/tv/{id}` details to confirm whether an Indian series is a broadcast daily soap
     * (e.g. StarPlus/Colors/Zee TV/SAB TV/Sony TV serial or >=75 episodes).
     */
    private suspend fun isConfirmedDailySoapViaDetails(item: MediaItem): Boolean {
        val tmdbId = item.tmdbId ?: return false
        val raw = fetchCachedJson(
            cacheKey = "tmdb_soap_check_$tmdbId",
            path = "/tv/$tmdbId"
        ) ?: return false
        return runCatching {
            val obj = JSONObject(raw)
            val numEpisodes = obj.optInt("number_of_episodes", 0)
            val tvType = obj.optString("type", "")
            val networksArr = obj.optJSONArray("networks") ?: JSONArray()
            val netIds = mutableListOf<Int>()
            val netNames = mutableListOf<String>()
            for (i in 0 until networksArr.length()) {
                val n = networksArr.optJSONObject(i) ?: continue
                val id = n.optInt("id", 0)
                val name = n.optString("name", "").trim()
                if (id > 0) netIds.add(id)
                if (name.isNotBlank()) netNames.add(name)
            }
            val genresArr = obj.optJSONArray("genres") ?: JSONArray()
            val genreIds = mutableListOf<Int>()
            for (i in 0 until genresArr.length()) {
                val gid = genresArr.optJSONObject(i)?.optInt("id", 0) ?: 0
                if (gid > 0) genreIds.add(gid)
            }
            SoapFilter.isBroadcastSerialDetails(netIds, netNames, numEpisodes, tvType) ||
                SoapFilter.isSoapShow(
                    title = item.title,
                    originalTitle = item.originalTitle,
                    overview = obj.optString("overview", item.overview),
                    genreIds = genreIds.ifEmpty { item.genreIds },
                    originCountry = item.originCountry,
                    originalLanguage = item.originalLanguage,
                    mediaType = MediaType.SERIES,
                    strictIndianWebSeriesOnly = true
                )
        }.getOrDefault(false)
    }

    suspend fun searchMulti(query: String, filterSoaps: Boolean): List<MediaItem> {
        if (!TmdbConfig.isConfigured || query.isBlank()) return emptyList()
        val raw = executeGet(
            path = "/search/multi",
            params = mapOf(
                "query" to query.trim(),
                "include_adult" to "false"
            )
        ) ?: return emptyList()
        return parseMediaList(raw, forcedType = null, filterSoaps = filterSoaps, requireReleased = false)
    }

    suspend fun fetchDetails(item: MediaItem): MediaDetails {
        val tmdbId = item.tmdbId ?: return MediaDetails(item = item)
        if (!TmdbConfig.isConfigured) return MediaDetails(item = item)

        val endpoint = if (item.mediaType == MediaType.SERIES) "/tv/$tmdbId" else "/movie/$tmdbId"
        val raw = fetchCachedJson(
            cacheKey = "tmdb_detail_${item.mediaType.apiValue}_$tmdbId",
            path = endpoint,
            params = mapOf("append_to_response" to "external_ids,credits")
        ) ?: return MediaDetails(item = item)

        return runCatching {
            val obj = JSONObject(raw)
            val ext = obj.optJSONObject("external_ids")
            val imdbId = ext?.optString("imdb_id")?.takeIf { it.startsWith("tt") }
                ?: obj.optString("imdb_id").takeIf { it.startsWith("tt") }
                ?: item.imdbId

            val runtime = if (item.mediaType == MediaType.MOVIE) {
                obj.optInt("runtime", 0)
            } else {
                obj.optJSONArray("episode_run_time")?.optInt(0, 0) ?: 0
            }

            val genres = buildList {
                val arr = obj.optJSONArray("genres") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }

            val cast = buildList {
                val castArr = obj.optJSONObject("credits")?.optJSONArray("cast") ?: JSONArray()
                for (i in 0 until minOf(castArr.length(), 8)) {
                    castArr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }

            val seasons = buildList {
                val seasonsArr = obj.optJSONArray("seasons") ?: JSONArray()
                for (i in 0 until seasonsArr.length()) {
                    val s = seasonsArr.optJSONObject(i) ?: continue
                    val number = s.optInt("season_number", 0)
                    val epCount = s.optInt("episode_count", 0)
                    if (number > 0 && epCount > 0) {
                        add(
                            SeasonInfo(
                                seasonNumber = number,
                                name = s.optString("name", "Season $number"),
                                episodeCount = epCount,
                                posterUrl = TmdbConfig.posterUrl(s.optString("poster_path"))
                            )
                        )
                    }
                }
            }

            MediaDetails(
                item = item.copy(
                    imdbId = imdbId,
                    overview = obj.optString("overview").ifBlank { item.overview },
                    backdropUrl = TmdbConfig.backdropUrl(obj.optString("backdrop_path")) ?: item.backdropUrl,
                    posterUrl = TmdbConfig.posterUrl(obj.optString("poster_path")) ?: item.posterUrl
                ),
                imdbId = imdbId,
                runtimeMinutes = runtime,
                genres = genres,
                cast = cast,
                tagline = obj.optString("tagline", ""),
                seasons = seasons
            )
        }.getOrElse { MediaDetails(item = item) }
    }

    suspend fun fetchSeasonEpisodes(tmdbId: Int, seasonNumber: Int): List<EpisodeInfo> {
        if (!TmdbConfig.isConfigured) return emptyList()
        val raw = fetchCachedJson(
            cacheKey = "tmdb_tv_${tmdbId}_s$seasonNumber",
            path = "/tv/$tmdbId/season/$seasonNumber"
        ) ?: return emptyList()

        return runCatching {
            val arr = JSONObject(raw).optJSONArray("episodes") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val ep = arr.optJSONObject(i) ?: continue
                    val epNum = ep.optInt("episode_number", i + 1)
                    add(
                        EpisodeInfo(
                            id = "tmdb_${tmdbId}_s${seasonNumber}_e$epNum",
                            seasonNumber = seasonNumber,
                            episodeNumber = epNum,
                            title = ep.optString("name").ifBlank { "Episode $epNum" },
                            overview = ep.optString("overview", ""),
                            stillUrl = TmdbConfig.stillUrl(ep.optString("still_path")),
                            runtimeMinutes = ep.optInt("runtime", 0),
                            airDate = ep.optString("air_date", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchCachedJson(
        cacheKey: String,
        path: String,
        params: Map<String, String> = emptyMap()
    ): String? {
        if (!TmdbConfig.isConfigured) return null

        val cached = memoryCache.get(cacheKey)
        val now = System.currentTimeMillis()
        if (cached != null && (now - cached.first) < cacheTtlMs && cached.second.isNotBlank()) {
            return cached.second
        }

        val fresh = executeGet(path, params)
        if (!fresh.isNullOrBlank()) {
            memoryCache.put(cacheKey, now to fresh)
            return fresh
        }
        return cached?.second
    }

    private suspend fun executeGet(
        path: String,
        params: Map<String, String> = emptyMap()
    ): String? = withContext(Dispatchers.IO) {
        val key = TmdbConfig.apiKey
        if (key.isBlank()) return@withContext null

        runCatching {
            val urlBuilder = "${TmdbConfig.BASE_URL}$path".toHttpUrl().newBuilder()
                .addQueryParameter("api_key", key)
                .addQueryParameter("language", "en-US")
            params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }.getOrNull()
    }

    private fun isDummyOrPlaceholderTitle(title: String): Boolean {
        val t = title.trim().lowercase()
        if (t.isBlank()) return true
        return t == "untitled" ||
            t.startsWith("untitled ") ||
            t == "tba" ||
            t == "tbd" ||
            t == "test" ||
            t.startsWith("test ") ||
            t.contains("dummy") ||
            t.contains("placeholder") ||
            t.contains("sample video")
    }

    private fun parseMediaList(
        rawJson: String,
        forcedType: MediaType?,
        filterSoaps: Boolean,
        strictWebSeriesOnly: Boolean = false,
        requireReleased: Boolean = true
    ): List<MediaItem> = runCatching {
        val today = todayDateIso()
        val results = JSONObject(rawJson).optJSONArray("results") ?: return emptyList()
        buildList {
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val mediaTypeStr = obj.optString("media_type", "")
                if (mediaTypeStr.equals("person", ignoreCase = true)) continue

                val type = forcedType ?: when {
                    mediaTypeStr.equals("tv", ignoreCase = true) -> MediaType.SERIES
                    mediaTypeStr.equals("movie", ignoreCase = true) -> MediaType.MOVIE
                    obj.has("first_air_date") && !obj.has("title") -> MediaType.SERIES
                    else -> MediaType.MOVIE
                }

                val tmdbId = obj.optInt("id", 0)
                if (tmdbId == 0) continue

                val title = if (type == MediaType.SERIES) {
                    obj.optString("name").ifBlank { obj.optString("original_name") }
                } else {
                    obj.optString("title").ifBlank { obj.optString("original_title") }
                }
                if (isDummyOrPlaceholderTitle(title)) continue

                val originalTitle = if (type == MediaType.SERIES) {
                    obj.optString("original_name", title)
                } else {
                    obj.optString("original_title", title)
                }

                val dateStr = if (type == MediaType.SERIES) {
                    obj.optString("first_air_date", "")
                } else {
                    obj.optString("release_date", "")
                }
                val year = dateStr.take(4)
                if (requireReleased) {
                    if (year.length != 4 || year.toIntOrNull() == null) continue
                    if (dateStr.length >= 10 && dateStr.take(10) > today) continue
                }

                val genreIds = buildList {
                    val arr = obj.optJSONArray("genre_ids") ?: JSONArray()
                    for (g in 0 until arr.length()) add(arr.optInt(g))
                }
                val originCountry = buildList {
                    val arr = obj.optJSONArray("origin_country") ?: JSONArray()
                    for (c in 0 until arr.length()) {
                        arr.optString(c).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
                val origLang = obj.optString("original_language", "en")
                val overview = obj.optString("overview", "")

                if (filterSoaps && SoapFilter.isSoapShow(
                        title = title,
                        originalTitle = originalTitle,
                        overview = overview,
                        genreIds = genreIds,
                        originCountry = originCountry,
                        originalLanguage = origLang,
                        mediaType = type,
                        strictIndianWebSeriesOnly = strictWebSeriesOnly
                    )
                ) {
                    continue
                }

                // Strictly require a real TMDB poster so no dummy/placeholder cards ever enter the catalog
                val poster = TmdbConfig.posterUrl(obj.optString("poster_path")) ?: continue
                val backdrop = TmdbConfig.backdropUrl(obj.optString("backdrop_path"))

                add(
                    MediaItem(
                        id = "tmdb_${type.apiValue}_$tmdbId",
                        tmdbId = tmdbId,
                        title = title,
                        originalTitle = originalTitle,
                        overview = overview,
                        posterUrl = poster,
                        backdropUrl = backdrop ?: poster,
                        releaseYear = year,
                        rating = obj.optDouble("vote_average", 0.0),
                        mediaType = type,
                        genreIds = genreIds,
                        originalLanguage = origLang,
                        originCountry = originCountry,
                        sourceTag = "TMDB"
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun interleaveLists(a: List<MediaItem>, b: List<MediaItem>): List<MediaItem> {
        val result = mutableListOf<MediaItem>()
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) {
            if (i < a.size) result.add(a[i])
            if (i < b.size) result.add(b[i])
        }
        return result.distinctBy { it.id }
    }

    private fun interleaveMany(lists: List<List<MediaItem>>): List<MediaItem> {
        val nonEmpty = lists.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return emptyList()
        val max = nonEmpty.maxOf { it.size }
        val result = mutableListOf<MediaItem>()
        for (i in 0 until max) {
            for (list in nonEmpty) {
                if (i < list.size) result.add(list[i])
            }
        }
        return result.distinctBy { it.id }
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = NetworkClients.withTimeouts(
            connectSeconds = 10,
            readSeconds = 12
        )
    }
}
