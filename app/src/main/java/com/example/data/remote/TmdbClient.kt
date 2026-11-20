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
    private val memoryCache = LruCache<String, Pair<Long, String>>(12)
    private val cacheTtlMs = TimeUnit.MINUTES.toMillis(10)

    fun clearMemoryCache() {
        memoryCache.evictAll()
    }

    private fun todayDateIso(): String {
        val cal = java.util.Calendar.getInstance()
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    suspend fun fetchBollywoodLatestMovies(): List<MediaItem> {
        val today = todayDateIso()
        val json = fetchCachedJson(
            cacheKey = "tmdb_v2_bollywood_latest",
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
            cacheKey = "tmdb_v2_south_latest",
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
            cacheKey = "tmdb_v2_hollywood_latest",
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
            cacheKey = "tmdb_v2_action_adventure_mix",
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
            cacheKey = "tmdb_v2_thriller_suspense_mix",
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

    suspend fun fetchCrimeMysteryMix(filterSoaps: Boolean): List<MediaItem> {
        val today = todayDateIso()
        val moviesJson = fetchCachedJson(
            cacheKey = "tmdb_v2_crime_mystery_m",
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
        val tvJson = fetchCachedJson(
            cacheKey = "tmdb_v2_crime_mystery_tv",
            path = "/discover/tv",
            params = mapOf(
                "with_genres" to "80|9648",
                "sort_by" to "popularity.desc",
                "without_genres" to "10766,10767,10763,10764",
                "vote_count.gte" to "20"
            )
        )
        val movies = moviesJson?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        val series = tvJson?.let { parseMediaList(it, MediaType.SERIES, filterSoaps) }.orEmpty()
        return interleaveLists(movies, series)
    }

    suspend fun fetchTrendingHindiWebSeries(filterSoaps: Boolean): List<MediaItem> {
        val json = fetchCachedJson(
            cacheKey = "tmdb_v2_trending_hindi_web_series",
            path = "/discover/tv",
            params = mapOf(
                "with_original_language" to "hi",
                "with_origin_country" to "IN",
                "sort_by" to "popularity.desc",
                "without_genres" to "10766,10767,10763,10764",
                "vote_count.gte" to "6"
            )
        ) ?: return emptyList()
        return parseMediaList(json, forcedType = MediaType.SERIES, filterSoaps = filterSoaps)
    }

    suspend fun discoverByOttPlatform(
        providerId: Int,
        region: String = "IN",
        sortOption: SortOption = SortOption.POPULAR,
        filterSoaps: Boolean = true
    ): List<MediaItem> {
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
        val moviesJson = fetchCachedJson(
            cacheKey = "tmdb_ott_m_${providerId}_${sortOption.name}",
            path = "/discover/movie",
            params = mapOf(
                "with_watch_providers" to providerId.toString(),
                "watch_region" to region,
                "sort_by" to movieSort,
                "vote_count.gte" to "20"
            )
        )
        val tvJson = fetchCachedJson(
            cacheKey = "tmdb_ott_tv_${providerId}_${sortOption.name}",
            path = "/discover/tv",
            params = mapOf(
                "with_watch_providers" to providerId.toString(),
                "watch_region" to region,
                "sort_by" to tvSort,
                "without_genres" to "10766,10767,10763",
                "vote_count.gte" to "15"
            )
        )
        val movies = moviesJson?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        val series = tvJson?.let { parseMediaList(it, MediaType.SERIES, filterSoaps) }.orEmpty()
        return interleaveLists(movies, series)
    }

    suspend fun discoverByGenre(
        movieGenreId: Int,
        tvGenreId: Int,
        sortOption: SortOption = SortOption.POPULAR,
        filterSoaps: Boolean = true
    ): List<MediaItem> {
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
        val moviesJson = fetchCachedJson(
            cacheKey = "tmdb_genre_m_${movieGenreId}_${sortOption.name}",
            path = "/discover/movie",
            params = mapOf(
                "with_genres" to movieGenreId.toString(),
                "sort_by" to movieSort,
                "vote_count.gte" to "30"
            )
        )
        val tvJson = fetchCachedJson(
            cacheKey = "tmdb_genre_tv_${tvGenreId}_${sortOption.name}",
            path = "/discover/tv",
            params = mapOf(
                "with_genres" to tvGenreId.toString(),
                "sort_by" to tvSort,
                "without_genres" to "10766,10767,10763",
                "vote_count.gte" to "20"
            )
        )
        val movies = moviesJson?.let { parseMediaList(it, MediaType.MOVIE, false) }.orEmpty()
        val series = tvJson?.let { parseMediaList(it, MediaType.SERIES, filterSoaps) }.orEmpty()
        return interleaveLists(movies, series)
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
        return parseMediaList(raw, forcedType = null, filterSoaps = filterSoaps)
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

    private fun parseMediaList(
        rawJson: String,
        forcedType: MediaType?,
        filterSoaps: Boolean
    ): List<MediaItem> = runCatching {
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
                if (title.isBlank()) continue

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
                        mediaType = type
                    )
                ) {
                    continue
                }

                val poster = TmdbConfig.posterUrl(obj.optString("poster_path"))
                val backdrop = TmdbConfig.backdropUrl(obj.optString("backdrop_path"))
                if (poster == null && backdrop == null) continue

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

    companion object {
        fun defaultHttpClient(): OkHttpClient = NetworkClients.withTimeouts(
            connectSeconds = 10,
            readSeconds = 12
        )
    }
}
