package com.netflixpro.tv.data.remote

import android.util.LruCache
import com.netflixpro.tv.data.model.LiveTvCategory
import com.netflixpro.tv.data.model.LiveTvChannel
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.data.model.ResolvedStream
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.data.model.StalkerPlaybackMeta
import com.netflixpro.tv.data.model.StalkerPortalConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Universal Stalker / Ministra / XUI.ONE / Xtream-UI MAG STB Portal client for Android TV:
 * - Supports ANY portal URL format (`/c/`, `/stalker_portal/c/`, `/portal.php`, `/server/load.php`, bare host:port)
 * - Full MAG handshake + `PHPSESSID` cookie jar + `get_profile` activation (with `random`, `metrics`, `sn`, `device_id`)
 * - Automatic session re-authentication whenever a portal token expires early
 * - Multi-page VOD & Series search (`category=*`, `p=1..3`) + Ministra 5.x 2-step `movie_id` file resolution
 * - Single-token protection: only mints `create_link` for the active stream (backups resolve lazily on demand)
 * - On-demand `refreshPlayableStream` so forward seeks / expired `play_token`s recover seamlessly without failing
 */
class StalkerClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 12, readSeconds = 15)
) {
    private data class StalkerSession(
        val endpointUrl: String,
        val originUrl: String,
        val refererUrl: String,
        val token: String,
        val random: String,
        val serverCookies: Map<String, String>,
        val createdAtMs: Long
    )

    private data class MatchedPortalItem(
        val json: JSONObject,
        val itemId: String,
        val name: String,
        val categoryName: String,
        val matchScore: Int,
        val hindiBoost: Boolean,
        val isSeriesItem: Boolean,
        val sourceType: String
    )

    private data class RawHttpResult(
        val code: Int,
        val body: String?,
        val setCookies: Map<String, String>
    )

    private data class ResolvedCmdTarget(
        val cmd: String,
        val mediaType: String,
        val episodeNum: Int?
    )

    private val sessionCache = LruCache<String, StalkerSession>(12)
    private val categoryCache = LruCache<String, Pair<Long, Map<String, String>>>(12)
    private val sessionTtlMs = TimeUnit.MINUTES.toMillis(10)
    private val categoryTtlMs = TimeUnit.MINUTES.toMillis(20)

    fun clearMemoryCache() {
        sessionCache.evictAll()
        categoryCache.evictAll()
    }

    /**
     * Loads Stalker Live TV (ITV) channels using MAC + Device ID session authentication.
     */
    suspend fun fetchLiveTvCategories(
        portal: StalkerPortalConfig,
        limit: Int = 50
    ): List<LiveTvCategory> = withContext(Dispatchers.IO) {
        val normPortal = normalizePortalConfig(portal)
        val session = authenticate(normPortal) ?: return@withContext emptyList()
        val genresRaw = stalkerGet(session, normPortal, mapOf("type" to "itv", "action" to "get_genres"))
        val genreMap = runCatching {
            val arr = JSONObject(genresRaw.orEmpty()).optJSONArray("js") ?: return@runCatching emptyMap()
            buildMap {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val title = obj.optString("title")
                    if (id.isNotBlank() && title.isNotBlank()) put(id, title)
                }
            }
        }.getOrDefault(emptyMap())

        val channelsRaw = stalkerGet(
            session = session,
            portal = normPortal,
            params = mapOf(
                "type" to "itv",
                "action" to "get_ordered_list",
                "genre" to "*",
                "p" to "1"
            )
        ) ?: return@withContext emptyList()

        val channels = runCatching {
            val arr = JSONObject(channelsRaw).optJSONObject("js")?.optJSONArray("data") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until minOf(arr.length(), limit)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name").trim()
                    val cmd = obj.optString("cmd").trim()
                    if (id.isBlank() || name.isBlank() || cmd.isBlank()) continue
                    val genreId = obj.optString("tv_genre_id")
                    val genreName = genreMap[genreId].orEmpty().ifBlank { "Live TV" }
                    val logo = obj.optString("logo").takeIf { it.isNotBlank() && it != "null" }?.let { rawLogo ->
                        if (rawLogo.startsWith("http", ignoreCase = true)) rawLogo else "${session.originUrl}/${rawLogo.trimStart('/')}"
                    }
                    add(
                        LiveTvChannel(
                            id = "stalker_itv_${normPortal.id.hashCode()}_$id",
                            name = name,
                            number = obj.optString("number").ifBlank { (i + 1).toString() },
                            categoryId = genreId,
                            categoryName = genreName,
                            logoUrl = logo,
                            engine = SourceEngine.STALKER,
                            sourceName = normPortal.name,
                            headers = buildMediaPlaybackHeaders(normPortal, session, session.originUrl, useFullStbHeaders = false),
                            stalkerPortal = normPortal,
                            stalkerCmd = cmd
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

        if (channels.isEmpty()) return@withContext emptyList()
        channels.groupBy { it.categoryName }.map { (catName, list) ->
            LiveTvCategory(
                id = "st_itv_${normPortal.id.hashCode()}_${catName.hashCode()}",
                name = "$catName • ${normPortal.name}",
                channels = list
            )
        }
    }

    suspend fun resolveLiveChannel(
        portal: StalkerPortalConfig,
        cmd: String,
        channelName: String
    ): ResolvedStream? = withContext(Dispatchers.IO) {
        val normPortal = normalizePortalConfig(portal)
        val session = authenticate(normPortal) ?: return@withContext null
        val url = createLinkWithFallback(
            session = session,
            portal = normPortal,
            cmd = cmd,
            episodeNum = null,
            mediaType = "itv",
            movieId = ""
        ) ?: return@withContext null

        val latestSession = getCachedSession(normPortal) ?: session
        ResolvedStream(
            id = "stalker_live_${cmd.hashCode()}",
            title = channelName,
            url = url,
            engine = SourceEngine.STALKER,
            sourceName = normPortal.name,
            quality = "LIVE",
            languageLabel = "Live TV",
            isVerifiedReachable = true,
            priorityScore = 1700,
            headers = buildMediaPlaybackHeaders(normPortal, latestSession, url, useFullStbHeaders = false),
            stalkerMeta = StalkerPlaybackMeta(
                portal = normPortal,
                cmd = cmd,
                mediaType = "itv",
                episodeNum = null,
                movieId = "",
                isSeries = false
            )
        )
    }

    suspend fun fetchCatalogItems(portal: StalkerPortalConfig, limit: Int = 20): List<MediaItem> = withContext(Dispatchers.IO) {
        val normPortal = normalizePortalConfig(portal)
        val session = authenticate(normPortal) ?: return@withContext emptyList()
        val raw = stalkerGet(
            session = session,
            portal = normPortal,
            params = mapOf(
                "type" to "vod",
                "action" to "get_ordered_list",
                "category" to "*",
                "genre" to "*",
                "sortby" to "added",
                "not_ended" to "0",
                "fav" to "0",
                "p" to "1"
            )
        ) ?: return@withContext emptyList()

        runCatching {
            val dataArr = JSONObject(raw).optJSONObject("js")?.optJSONArray("data") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until minOf(dataArr.length(), limit)) {
                    val obj = dataArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name").trim()
                    val cmd = obj.optString("cmd")
                    if (name.isBlank() || id.isBlank()) continue
                    val screenshot = obj.optString("screenshot_uri").takeIf { it.isNotBlank() && it != "null" }?.let { uri ->
                        if (uri.startsWith("http", ignoreCase = true)) uri else "${session.originUrl}/${uri.trimStart('/')}"
                    }
                    val isSeries = obj.optInt("is_series", 0) == 1
                    add(
                        MediaItem(
                            id = "stalker_${normPortal.id.hashCode()}_$id",
                            title = name,
                            overview = obj.optString("description").ifBlank { "Available via ${normPortal.name} (Stalker Portal)." },
                            posterUrl = screenshot,
                            backdropUrl = screenshot,
                            releaseYear = obj.optString("year").take(4),
                            rating = obj.optString("rating_imdb").toDoubleOrNull() ?: 7.6,
                            mediaType = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                            sourceTag = "STALKER",
                            directSourceId = normPortal.id,
                            directStreamId = cmd.ifBlank { id },
                            directPortalUrl = normPortal.portalUrl,
                            directMac = normPortal.macAddress,
                            directDeviceId = normPortal.deviceId.takeIf { it.isNotBlank() },
                            directDeviceId2 = normPortal.deviceId2.takeIf { it.isNotBlank() },
                            directSerialNumber = normPortal.serialNumber.takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun resolveDirectCmd(
        portal: StalkerPortalConfig,
        cmd: String,
        title: String,
        preferHindi: Boolean = true,
        originalLanguage: String = ""
    ): ResolvedStream? = withContext(Dispatchers.IO) {
        val normPortal = normalizePortalConfig(portal)
        val session = authenticate(normPortal) ?: return@withContext null
        val streamUrl = createLinkWithFallback(
            session = session,
            portal = normPortal,
            cmd = cmd,
            episodeNum = null,
            mediaType = "vod",
            movieId = ""
        ) ?: return@withContext null

        val latestSession = getCachedSession(normPortal) ?: session
        StreamMatcher.buildScoredStream(
            id = "stalker_direct_${cmd.hashCode()}",
            rawTitle = title,
            url = streamUrl,
            engine = SourceEngine.STALKER,
            sourceName = normPortal.name,
            matchScore = 100,
            headers = buildMediaPlaybackHeaders(normPortal, latestSession, streamUrl, useFullStbHeaders = false),
            preferHindi = preferHindi,
            originalLanguage = originalLanguage
        ).copy(
            stalkerMeta = StalkerPlaybackMeta(
                portal = normPortal,
                cmd = cmd,
                mediaType = "vod",
                episodeNum = null,
                movieId = "",
                isSeries = false
            )
        )
    }

    /**
     * Mints a fresh Stalker `create_link` URL + headers on demand for lazy backup sources
     * and automatic seek / token-expiration recovery inside TvVideoPlayerScreen.
     */
    suspend fun refreshPlayableStream(
        meta: StalkerPlaybackMeta,
        forceReAuth: Boolean = false,
        useFullStbHeaders: Boolean = false
    ): Pair<String, Map<String, String>>? = withContext(Dispatchers.IO) {
        val normPortal = normalizePortalConfig(meta.portal)
        val session = authenticate(normPortal, forceRefresh = forceReAuth) ?: return@withContext null
        val freshUrl = createLinkWithFallback(
            session = session,
            portal = normPortal,
            cmd = meta.cmd,
            episodeNum = meta.episodeNum,
            mediaType = meta.mediaType,
            movieId = meta.movieId
        ) ?: return@withContext null

        val latestSession = getCachedSession(normPortal) ?: session
        val headers = buildMediaPlaybackHeaders(
            portal = normPortal,
            session = latestSession,
            streamUrl = freshUrl,
            useFullStbHeaders = useFullStbHeaders
        )
        freshUrl to headers
    }

    suspend fun resolveStreams(
        portal: StalkerPortalConfig,
        title: String,
        originalTitle: String = title,
        releaseYear: String = "",
        tmdbId: Int? = null,
        mediaType: MediaType,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        preferHindi: Boolean = true,
        originalLanguage: String = ""
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val normPortal = normalizePortalConfig(portal)
        val session = authenticate(normPortal) ?: return@withContext emptyList()
        val searchQueries = buildEnhancedSearchQueries(title, originalTitle)
        if (searchQueries.isEmpty()) return@withContext emptyList()

        val searchTypes = if (mediaType == MediaType.SERIES) listOf("series", "vod") else listOf("vod")
        val vodCategories = fetchCategoryMap(session, normPortal, "vod")
        val seriesCategories = if (mediaType == MediaType.SERIES) {
            fetchCategoryMap(session, normPortal, "series")
        } else {
            emptyMap()
        }
        val candidatesById = linkedMapOf<String, MatchedPortalItem>()

        for ((qIdx, query) in searchQueries.withIndex()) {
            if (qIdx >= 3 && candidatesById.isNotEmpty()) break

            for (searchType in searchTypes) {
                val catMap = if (searchType == "series") seriesCategories else vodCategories
                var maxPages = 1
                var page = 1
                while (page <= maxPages && page <= 3) {
                    val raw = stalkerGet(
                        session = session,
                        portal = normPortal,
                        params = mapOf(
                            "type" to searchType,
                            "action" to "get_ordered_list",
                            "category" to "*",
                            "genre" to "*",
                            "sortby" to "added",
                            "not_ended" to "0",
                            "fav" to "0",
                            "search" to query,
                            "p" to page.toString()
                        )
                    ) ?: break

                    val jsObj = runCatching { JSONObject(raw).optJSONObject("js") }.getOrNull() ?: break
                    val dataArr = jsObj.optJSONArray("data") ?: break
                    if (dataArr.length() == 0) break

                    if (page == 1) {
                        val totalItems = jsObj.optInt("total_items", dataArr.length())
                        val perPage = jsObj.optInt("max_page_items", 14).coerceAtLeast(1)
                        maxPages = ((totalItems + perPage - 1) / perPage).coerceIn(1, 3)
                    }

                    for (i in 0 until dataArr.length()) {
                        val obj = dataArr.optJSONObject(i) ?: continue
                        val itemId = obj.optString("id").ifBlank { "${searchType}_${page}_$i" }
                        val itemName = obj.optString("name", "").trim()
                        if (itemName.isBlank()) continue
                        val itemYear = obj.optString("year", "")
                        val itemTmdb = obj.optString("tmdb_id").toIntOrNull()
                            ?: obj.optString("tmdb").toIntOrNull()
                        val catName = catMap[obj.optString("category_id")].orEmpty()

                        val matchScore = StreamMatcher.scoreCandidate(
                            candidateRawName = itemName,
                            candidateYear = itemYear,
                            candidateTmdbId = itemTmdb,
                            targetTitle = title,
                            targetOriginalTitle = originalTitle,
                            targetYear = releaseYear,
                            targetTmdbId = tmdbId
                        )
                        if (matchScore < 70) continue

                        val hasSeriesArray = obj.optJSONArray("series")?.let { it.length() > 0 } == true
                        val isSeriesItem = obj.optInt("is_series", 0) == 1 || searchType == "series" || hasSeriesArray
                        val metaProbe = "$itemName $catName".lowercase(Locale.US)
                        val hindiBoost = metaProbe.contains("hindi") ||
                            metaProbe.contains("dub") ||
                            metaProbe.contains("dual") ||
                            metaProbe.contains("multi") ||
                            metaProbe.contains("bollywood") ||
                            metaProbe.contains("indian")

                        val key = "${searchType}_$itemId"
                        val existing = candidatesById[key]
                        if (existing == null || matchScore > existing.matchScore) {
                            candidatesById[key] = MatchedPortalItem(
                                json = obj,
                                itemId = itemId,
                                name = itemName,
                                categoryName = catName,
                                matchScore = matchScore,
                                hindiBoost = hindiBoost,
                                isSeriesItem = isSeriesItem,
                                sourceType = searchType
                            )
                        }
                    }

                    if (candidatesById.values.any { it.matchScore >= 92 && (!preferHindi || it.hindiBoost) }) {
                        break
                    }
                    page++
                }
            }

            if (candidatesById.values.any { it.matchScore >= 90 && (!preferHindi || it.hindiBoost) }) break
        }

        if (candidatesById.isEmpty()) return@withContext emptyList()
        val rankedCandidates = candidatesById.values.sortedWith(
            compareByDescending<MatchedPortalItem> { if (preferHindi) it.hindiBoost else false }
                .thenByDescending { it.matchScore }
        ).take(5)

        val resolvedStreams = mutableListOf<ResolvedStream>()
        var mintedPrimaryLink = false

        for ((idx, candidate) in rankedCandidates.withIndex()) {
            val target = resolveCandidateCmdTarget(
                session = session,
                portal = normPortal,
                candidate = candidate,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber
            ) ?: continue

            val meta = StalkerPlaybackMeta(
                portal = normPortal,
                cmd = target.cmd,
                mediaType = target.mediaType,
                episodeNum = target.episodeNum,
                movieId = candidate.itemId,
                isSeries = candidate.isSeriesItem
            )

            val displayRawTitle = if (seasonNumber != null && episodeNumber != null) {
                "${candidate.name} • S${seasonNumber}E${episodeNumber}"
            } else {
                candidate.name
            }

            if (!mintedPrimaryLink) {
                val streamUrl = createLinkWithFallback(
                    session = session,
                    portal = normPortal,
                    cmd = target.cmd,
                    episodeNum = target.episodeNum,
                    mediaType = target.mediaType,
                    movieId = candidate.itemId
                ) ?: continue

                mintedPrimaryLink = true
                val latestSession = getCachedSession(normPortal) ?: session
                resolvedStreams.add(
                    StreamMatcher.buildScoredStream(
                        id = "stalker_${normPortal.id}_${candidate.itemId}_$idx",
                        rawTitle = displayRawTitle,
                        url = streamUrl,
                        engine = SourceEngine.STALKER,
                        sourceName = normPortal.name,
                        categoryName = candidate.categoryName,
                        matchScore = candidate.matchScore,
                        headers = buildMediaPlaybackHeaders(
                            portal = normPortal,
                            session = latestSession,
                            streamUrl = streamUrl,
                            useFullStbHeaders = false
                        ),
                        preferHindi = preferHindi,
                        originalLanguage = originalLanguage
                    ).copy(
                        isVerifiedReachable = true,
                        stalkerMeta = meta
                    )
                )
            } else {
                val lazyUri = "stalker://lazy/${normPortal.id.hashCode()}/${candidate.itemId}/$idx"
                resolvedStreams.add(
                    StreamMatcher.buildScoredStream(
                        id = "stalker_${normPortal.id}_${candidate.itemId}_$idx",
                        rawTitle = displayRawTitle,
                        url = lazyUri,
                        engine = SourceEngine.STALKER,
                        sourceName = normPortal.name,
                        categoryName = candidate.categoryName,
                        matchScore = candidate.matchScore,
                        headers = emptyMap(),
                        preferHindi = preferHindi,
                        originalLanguage = originalLanguage
                    ).copy(stalkerMeta = meta)
                )
            }
        }
        resolvedStreams
    }

    private fun resolveCandidateCmdTarget(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        candidate: MatchedPortalItem,
        seasonNumber: Int?,
        episodeNumber: Int?
    ): ResolvedCmdTarget? {
        val itemObj = candidate.json
        val rawCmd = itemObj.optString("cmd").trim()

        if (candidate.isSeriesItem && seasonNumber != null && episodeNumber != null) {
            val inlineEpisodes = itemObj.optJSONArray("series")
            if (inlineEpisodes != null && inlineEpisodes.length() > 0 && rawCmd.isNotBlank()) {
                return ResolvedCmdTarget(
                    cmd = rawCmd,
                    mediaType = if (candidate.sourceType == "series") "series" else "vod",
                    episodeNum = episodeNumber
                )
            }

            findSeriesEpisodeTarget(
                session = session,
                portal = portal,
                movieId = candidate.itemId,
                preferredType = candidate.sourceType,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber
            )?.let { return it }

            if (rawCmd.isNotBlank()) {
                return ResolvedCmdTarget(cmd = rawCmd, mediaType = candidate.sourceType, episodeNum = episodeNumber)
            }
            return null
        }

        val effectiveCmd = rawCmd.ifBlank {
            resolveVodFileCmd(session, portal, candidate.itemId)
                ?: "/media/file_${candidate.itemId}.mpg"
        }
        return ResolvedCmdTarget(cmd = effectiveCmd, mediaType = "vod", episodeNum = null)
    }

    private fun resolveVodFileCmd(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        movieId: String
    ): String? {
        if (movieId.isBlank()) return null
        val raw = stalkerGet(
            session = session,
            portal = portal,
            params = mapOf(
                "type" to "vod",
                "action" to "get_ordered_list",
                "movie_id" to movieId,
                "p" to "1"
            )
        ) ?: return null

        return runCatching {
            val arr = JSONObject(raw).optJSONObject("js")?.optJSONArray("data") ?: return null
            for (i in 0 until arr.length()) {
                val fileObj = arr.optJSONObject(i) ?: continue
                val fileCmd = fileObj.optString("cmd").trim()
                if (fileCmd.isNotBlank()) return fileCmd
                val fileId = fileObj.optString("id").trim()
                if (fileId.isNotBlank()) return "/media/file_$fileId.mpg"
            }
            null
        }.getOrNull()
    }

    private fun fetchCategoryMap(session: StalkerSession, portal: StalkerPortalConfig, type: String): Map<String, String> {
        val key = "${portal.portalUrl}|${portal.macAddress}|$type"
        val now = System.currentTimeMillis()
        categoryCache.get(key)?.let { (ts, map) -> if (now - ts < categoryTtlMs) return map }
        val raw = stalkerGet(session, portal, mapOf("type" to type, "action" to "get_categories")) ?: return emptyMap()
        val map = runCatching {
            val arr = JSONObject(raw).optJSONArray("js") ?: return emptyMap()
            buildMap {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val title = obj.optString("title")
                    if (id.isNotBlank() && title.isNotBlank()) put(id, title)
                }
            }
        }.getOrDefault(emptyMap())
        if (map.isNotEmpty()) categoryCache.put(key, now to map)
        return map
    }

    private fun findSeriesEpisodeTarget(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        movieId: String,
        preferredType: String,
        seasonNumber: Int,
        episodeNumber: Int
    ): ResolvedCmdTarget? {
        if (movieId.isBlank()) return null
        val typesToTry = if (preferredType == "series") listOf("series", "vod") else listOf("vod", "series")

        for (apiType in typesToTry) {
            val seasonsRaw = stalkerGet(
                session, portal,
                mapOf("type" to apiType, "action" to "get_ordered_list", "movie_id" to movieId, "p" to "1")
            ) ?: continue

            val seasonArr = runCatching { JSONObject(seasonsRaw).optJSONObject("js")?.optJSONArray("data") }.getOrNull()
            if (seasonArr == null || seasonArr.length() == 0) continue

            val seasonObj = selectSeasonObject(seasonArr, seasonNumber) ?: continue
            val seasonCmd = seasonObj.optString("cmd").trim()
            val seasonSeriesArr = seasonObj.optJSONArray("series")

            if (seasonSeriesArr != null && seasonSeriesArr.length() > 0 && seasonCmd.isNotBlank()) {
                return ResolvedCmdTarget(cmd = seasonCmd, mediaType = apiType, episodeNum = episodeNumber)
            }

            val seasonId = seasonObj.optString("id").trim()
            if (seasonId.isNotBlank()) {
                val targetPage = ((episodeNumber - 1) / 14 + 1).coerceAtLeast(1)
                val pagesToCheck = if (targetPage > 1) listOf(targetPage, 1) else listOf(1)
                for (epPage in pagesToCheck) {
                    val episodesRaw = stalkerGet(
                        session, portal,
                        mapOf(
                            "type" to apiType,
                            "action" to "get_ordered_list",
                            "movie_id" to movieId,
                            "season_id" to seasonId,
                            "p" to epPage.toString()
                        )
                    ) ?: continue

                    val epArr = runCatching { JSONObject(episodesRaw).optJSONObject("js")?.optJSONArray("data") }.getOrNull()
                    if (epArr != null && epArr.length() > 0) {
                        val epObj = selectEpisodeObject(epArr, episodeNumber)
                        val epCmd = epObj?.optString("cmd")?.trim().orEmpty()
                        val epId = epObj?.optString("id")?.trim().orEmpty()
                        if (epCmd.isNotBlank()) {
                            return ResolvedCmdTarget(cmd = epCmd, mediaType = apiType, episodeNum = episodeNumber)
                        }
                        if (epId.isNotBlank()) {
                            return ResolvedCmdTarget(cmd = "/media/file_$epId.mpg", mediaType = apiType, episodeNum = episodeNumber)
                        }
                    }
                }
            }

            if (seasonCmd.isNotBlank()) {
                return ResolvedCmdTarget(cmd = seasonCmd, mediaType = apiType, episodeNum = episodeNumber)
            }
        }
        return null
    }

    private fun selectSeasonObject(arr: JSONArray, seasonNumber: Int): JSONObject? {
        val objects = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        if (objects.isEmpty()) return null
        return objects.firstOrNull { s ->
            s.optInt("season_number", -1) == seasonNumber ||
                s.optString("season_number").toIntOrNull() == seasonNumber ||
                s.optString("name").contains("Season $seasonNumber", ignoreCase = true) ||
                Regex("\\bS0?$seasonNumber\\b", RegexOption.IGNORE_CASE).containsMatchIn(s.optString("name")) ||
                s.optString("id").endsWith(":$seasonNumber")
        } ?: objects.getOrNull((seasonNumber - 1).coerceIn(0, objects.lastIndex))
    }

    private fun selectEpisodeObject(arr: JSONArray, episodeNumber: Int): JSONObject? {
        val objects = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        if (objects.isEmpty()) return null
        val padded = episodeNumber.toString().padStart(2, '0')
        return objects.firstOrNull { e ->
            e.optInt("episode_number", -1) == episodeNumber ||
                e.optString("episode_number").toIntOrNull() == episodeNumber ||
                e.optInt("series_number", -1) == episodeNumber ||
                e.optString("name").contains("Episode $episodeNumber", ignoreCase = true) ||
                e.optString("name").contains("E$padded", ignoreCase = true)
        } ?: objects.getOrNull((episodeNumber - 1).coerceIn(0, objects.lastIndex))
    }

    private fun createLinkWithFallback(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        cmd: String,
        episodeNum: Int?,
        mediaType: String,
        movieId: String
    ): String? {
        val typesToTry = when (mediaType) {
            "series" -> listOf("series", "vod")
            "itv" -> listOf("itv")
            else -> listOf("vod")
        }
        for (tryType in typesToTry) {
            createLinkRaw(session, portal, cmd, episodeNum, tryType)?.let { return it }
        }

        if (mediaType != "itv" && movieId.isNotBlank()) {
            val fileCmd = resolveVodFileCmd(session, portal, movieId)
            if (!fileCmd.isNullOrBlank() && fileCmd != cmd) {
                createLinkRaw(session, portal, fileCmd, episodeNum, "vod")?.let { return it }
            }
        }

        if (episodeNum == null) {
            extractPlayableUrl(cmd, session.originUrl)?.let { return it }
        }

        return null
    }

    private fun createLinkRaw(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        cmd: String,
        episodeNum: Int?,
        mediaType: String
    ): String? {
        val params = mutableMapOf(
            "type" to mediaType,
            "action" to "create_link",
            "cmd" to cmd,
            "forced_storage" to "0",
            "disable_ad" to "0",
            "download" to "0",
            "force_ch_link_check" to "0"
        )
        if (episodeNum != null) params["series"] = episodeNum.toString()
        appendDeviceIdentityParams(params, portal)

        val raw = stalkerGet(session, portal, params) ?: return null
        val resolvedCmd = runCatching {
            val js = JSONObject(raw).opt("js")
            when (js) {
                is JSONObject -> js.optString("cmd").ifBlank { js.optString("url") }
                is String -> js
                else -> ""
            }
        }.getOrDefault("")

        return extractPlayableUrl(resolvedCmd, session.originUrl)
    }

    private fun authenticate(
        portal: StalkerPortalConfig,
        forceRefresh: Boolean = false
    ): StalkerSession? {
        val cacheKey = sessionCacheKey(portal)
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            sessionCache.get(cacheKey)?.let { if (now - it.createdAtMs < sessionTtlMs) return it }
        } else {
            sessionCache.remove(cacheKey)
        }

        val refererUrl = buildRefererUrl(portal.portalUrl)
        for (endpoint in buildCandidateEndpoints(portal.portalUrl)) {
            val handshakeParams = mutableMapOf(
                "type" to "stb",
                "action" to "handshake",
                "token" to "",
                "prehash" to "0",
                "JsHttpRequest" to "1-xml"
            )
            appendDeviceIdentityParams(handshakeParams, portal)
            val handshakeResp = rawRequest(endpoint, refererUrl, portal, null, emptyMap(), handshakeParams) ?: continue
            val body = handshakeResp.body ?: continue
            val jsObj = runCatching { JSONObject(body).optJSONObject("js") }.getOrNull() ?: continue
            val token = jsObj.optString("token").trim()
            if (token.isBlank()) continue
            val random = jsObj.optString("random").trim()

            val originUrl = extractOriginUrl(endpoint) ?: extractOriginUrl(portal.portalUrl) ?: portal.portalUrl.trimEnd('/')
            var cookies = handshakeResp.setCookies

            val sn = portal.serialNumber.ifBlank { deriveSerialFromMac(portal.macAddress) }
            val metricsJson = JSONObject().apply {
                put("mac", portal.macAddress)
                put("sn", sn)
                put("model", "MAG250")
                put("type", "STB")
                put("uid", portal.deviceId)
                if (random.isNotBlank()) put("random", random)
            }.toString()

            val profileParams = mutableMapOf(
                "type" to "stb",
                "action" to "get_profile",
                "hd" to "1",
                "ver" to "ImageDescription: 0.2.18-r14-pub-250; ImageDate: Fri Jan 15 15:20:44 EET 2016; PORTAL version: 5.1.0; API Version: JS API version: 328; STB API version: 134; Player Engine version: 0x566",
                "num_banks" to "2",
                "sn" to sn,
                "stb_type" to "MAG250",
                "image_version" to "218",
                "video_out" to "hdmi",
                "auth_second_step" to "1",
                "hw_version" to "1.7-BD-00",
                "not_valid_token" to "0",
                "client_type" to "STB",
                "timestamp" to (now / 1000L).toString(),
                "api_signature" to "263",
                "metrics" to metricsJson,
                "JsHttpRequest" to "1-xml"
            )
            appendDeviceIdentityParams(profileParams, portal)
            val profileResp = rawRequest(endpoint, refererUrl, portal, token, cookies, profileParams)
            if (profileResp != null && profileResp.setCookies.isNotEmpty()) {
                cookies = cookies + profileResp.setCookies
            }

            val finalToken = runCatching {
                profileResp?.body?.let { JSONObject(it).optJSONObject("js")?.optString("token") }
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull() ?: token

            val session = StalkerSession(
                endpointUrl = endpoint,
                originUrl = originUrl,
                refererUrl = refererUrl,
                token = finalToken,
                random = random,
                serverCookies = cookies,
                createdAtMs = now
            )
            sessionCache.put(cacheKey, session)
            return session
        }
        return null
    }

    private fun getCachedSession(portal: StalkerPortalConfig): StalkerSession? =
        sessionCache.get(sessionCacheKey(portal))

    private fun sessionCacheKey(portal: StalkerPortalConfig): String =
        "${portal.portalUrl}|${portal.macAddress}|${portal.deviceId}|${portal.serialNumber}"

    private fun stalkerGet(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        params: Map<String, String>,
        allowReAuthRetry: Boolean = true
    ): String? {
        val merged = params.toMutableMap().apply {
            put("JsHttpRequest", "1-xml")
            appendDeviceIdentityParams(this, portal)
        }
        val activeSession = getCachedSession(portal) ?: session
        val resp = rawRequest(
            activeSession.endpointUrl,
            activeSession.refererUrl,
            portal,
            activeSession.token,
            activeSession.serverCookies,
            merged
        )

        val body = resp?.body?.trim()
        val looksUnauthorized = resp == null ||
            resp.code == 401 ||
            resp.code == 403 ||
            body.isNullOrBlank() ||
            body.contains("Authorization failed", ignoreCase = true) ||
            (!body.startsWith("{") && !body.startsWith("["))

        if (!looksUnauthorized) return body

        if (allowReAuthRetry) {
            val freshSession = authenticate(portal, forceRefresh = true) ?: return null
            val retryResp = rawRequest(
                freshSession.endpointUrl,
                freshSession.refererUrl,
                portal,
                freshSession.token,
                freshSession.serverCookies,
                merged
            )
            val retryBody = retryResp?.body?.trim()
            if (!retryBody.isNullOrBlank() && (retryBody.startsWith("{") || retryBody.startsWith("["))) {
                return retryBody
            }
        }
        return null
    }

    private fun appendDeviceIdentityParams(params: MutableMap<String, String>, portal: StalkerPortalConfig) {
        if (portal.deviceId.isNotBlank()) params.putIfAbsent("device_id", portal.deviceId)
        if (portal.deviceId2.isNotBlank()) params.putIfAbsent("device_id2", portal.deviceId2)
        if (portal.serialNumber.isNotBlank()) params.putIfAbsent("sn", portal.serialNumber)
    }

    private fun rawRequest(
        endpointUrl: String,
        refererUrl: String,
        portal: StalkerPortalConfig,
        token: String?,
        serverCookies: Map<String, String>,
        params: Map<String, String>
    ): RawHttpResult? = runCatching {
        val urlBuilder = endpointUrl.toHttpUrlOrNull()?.newBuilder() ?: return null
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val encodedMac = URLEncoder.encode(portal.macAddress, "UTF-8")

        val cookieParts = linkedMapOf(
            "mac" to encodedMac,
            "stb_lang" to "en",
            "timezone" to "GMT"
        )
        serverCookies.forEach { (k, v) ->
            if (!k.equals("mac", ignoreCase = true)) cookieParts[k] = v
        }
        val cookieHeader = cookieParts.entries.joinToString("; ") { "${it.key}=${it.value}" }

        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", STB_USER_AGENT)
            .header("X-User-Agent", "Model: MAG250; Link: WiFi")
            .header("Cookie", cookieHeader)
            .header("Referer", refererUrl)
            .header("Accept", "*/*")
        if (portal.deviceId.isNotBlank()) reqBuilder.header("X-Device-Id", portal.deviceId)
        if (!token.isNullOrBlank()) reqBuilder.header("Authorization", "Bearer $token")

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val setCookies = buildMap {
                resp.headers("Set-Cookie").forEach { rawCookie ->
                    val pair = rawCookie.substringBefore(";").trim()
                    val eqIdx = pair.indexOf('=')
                    if (eqIdx > 0) {
                        val name = pair.substring(0, eqIdx).trim()
                        val value = pair.substring(eqIdx + 1).trim()
                        if (name.isNotBlank() && value.isNotBlank()) put(name, value)
                    }
                }
            }
            RawHttpResult(
                code = resp.code,
                body = if (resp.isSuccessful) resp.body?.string() else null,
                setCookies = setCookies
            )
        }
    }.getOrNull()

    private fun buildMediaPlaybackHeaders(
        portal: StalkerPortalConfig,
        session: StalkerSession,
        streamUrl: String,
        useFullStbHeaders: Boolean
    ): Map<String, String> {
        if (!useFullStbHeaders) {
            return buildMap {
                put("User-Agent", MEDIA_PLAYER_USER_AGENT)
                put("Accept", "*/*")
                val sameHost = extractHost(streamUrl).equals(extractHost(session.originUrl), ignoreCase = true)
                if (sameHost) put("Referer", session.refererUrl)
            }
        }
        val encodedMac = runCatching { URLEncoder.encode(portal.macAddress, "UTF-8") }.getOrDefault(portal.macAddress)
        return buildMap {
            put("User-Agent", STB_USER_AGENT)
            put("X-User-Agent", "Model: MAG250; Link: WiFi")
            put("Cookie", "mac=$encodedMac; stb_lang=en; timezone=GMT")
            if (session.token.isNotBlank()) put("Authorization", "Bearer ${session.token}")
            put("Referer", session.refererUrl)
            put("Accept", "*/*")
            if (portal.deviceId.isNotBlank()) put("X-Device-Id", portal.deviceId)
        }
    }

    private fun buildEnhancedSearchQueries(title: String, originalTitle: String): List<String> {
        val base = StreamMatcher.buildPortalSearchQueries(title, originalTitle).toMutableList()
        val primary = base.firstOrNull().orEmpty()

        val withoutArticle = primary.replace(Regex("^(?:the|a|an)\\s+", RegexOption.IGNORE_CASE), "").trim()
        if (withoutArticle.length >= 3 && !base.any { it.equals(withoutArticle, ignoreCase = true) }) {
            base.add(withoutArticle)
        }

        val words = withoutArticle.split(" ").filter { it.length >= 2 }
        if (words.size >= 3) {
            val shortCore = words.take(2).joinToString(" ")
            if (shortCore.length >= 4 && !base.any { it.equals(shortCore, ignoreCase = true) }) {
                base.add(shortCore)
            }
        }
        return base.distinct().take(5)
    }

    private fun deriveSerialFromMac(mac: String): String {
        val hex = mac.replace(":", "").uppercase(Locale.US)
        return if (hex.length >= 6) "0000${hex.takeLast(6)}" else "0000000000"
    }

    private fun extractHost(url: String): String =
        url.toHttpUrlOrNull()?.host.orEmpty()

    companion object {
        private const val STB_USER_AGENT =
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"

        private const val MEDIA_PLAYER_USER_AGENT = "Lavf/58.76.100"

        private val embeddedHttpUrlRegex = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)

        fun normalizePortalUrl(raw: String): String {
            var trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed = "http://$trimmed"
            }
            trimmed = trimmed.removeSuffix("/index.html").removeSuffix("/index.php")
            return trimmed.trimEnd('/')
        }

        fun normalizeMacAddress(raw: String): String {
            val cleaned = raw.trim().uppercase(Locale.US).replace("-", ":")
            if (cleaned.length == 12 && cleaned.all { it in '0'..'9' || it in 'A'..'F' }) {
                return cleaned.chunked(2).joinToString(":")
            }
            return cleaned
        }

        fun normalizePortalConfig(portal: StalkerPortalConfig): StalkerPortalConfig =
            portal.copy(
                portalUrl = normalizePortalUrl(portal.portalUrl),
                macAddress = normalizeMacAddress(portal.macAddress),
                deviceId = portal.deviceId.trim(),
                deviceId2 = portal.deviceId2.trim(),
                serialNumber = portal.serialNumber.trim()
            )

        fun buildCandidateEndpoints(portalUrl: String): List<String> {
            val normalized = normalizePortalUrl(portalUrl)
            if (normalized.isBlank()) return emptyList()

            val origin = extractOriginUrl(normalized) ?: normalized
            val candidates = linkedSetOf<String>()

            if (normalized.endsWith(".php", ignoreCase = true)) {
                candidates.add(normalized)
                val parent = normalized.substringBeforeLast('/')
                if (parent.startsWith("http", ignoreCase = true)) {
                    candidates.add("$parent/portal.php")
                    candidates.add("$parent/load.php")
                    candidates.add("$parent/server/load.php")
                }
                candidates.add("$origin/portal.php")
                candidates.add("$origin/server/load.php")
                candidates.add("$origin/stalker_portal/server/load.php")
                return candidates.toList()
            }

            val parsed = normalized.toHttpUrlOrNull()
            val rawSegments = parsed?.pathSegments?.filter { it.isNotBlank() }.orEmpty()
            val subSegments = if (rawSegments.lastOrNull().equals("c", ignoreCase = true)) {
                rawSegments.dropLast(1)
            } else {
                rawSegments
            }

            if (subSegments.isNotEmpty()) {
                val subBase = "$origin/${subSegments.joinToString("/")}"
                candidates.add("$subBase/server/load.php")
                candidates.add("$subBase/portal.php")
                candidates.add("$subBase/c/portal.php")
                candidates.add("$origin/portal.php")
                candidates.add("$origin/server/load.php")
                candidates.add("$origin/stalker_portal/server/load.php")
            } else {
                candidates.add("$origin/portal.php")
                candidates.add("$origin/server/load.php")
                candidates.add("$origin/stalker_portal/server/load.php")
                candidates.add("$origin/c/portal.php")
                candidates.add("$origin/c/server/load.php")
                candidates.add("$origin/portal/server/load.php")
            }

            return candidates.toList()
        }

        fun buildRefererUrl(portalUrl: String): String {
            val normalized = normalizePortalUrl(portalUrl)
            if (normalized.isBlank()) return ""
            return when {
                normalized.endsWith("/c", ignoreCase = true) -> "$normalized/"
                normalized.endsWith(".php", ignoreCase = true) -> {
                    val origin = extractOriginUrl(normalized) ?: normalized.substringBeforeLast('/')
                    "$origin/c/"
                }
                else -> "$normalized/c/"
            }
        }

        fun extractOriginUrl(rawUrl: String): String? {
            val parsed = rawUrl.toHttpUrlOrNull() ?: return null
            val defaultPort = (parsed.scheme.equals("http", true) && parsed.port == 80) ||
                (parsed.scheme.equals("https", true) && parsed.port == 443)
            val portSuffix = if (defaultPort) "" else ":${parsed.port}"
            return "${parsed.scheme}://${parsed.host}$portSuffix"
        }

        fun extractPlayableUrl(rawCmd: String, originUrl: String): String? {
            val trimmed = rawCmd.trim()
            if (trimmed.isBlank()) return null

            val embedded = embeddedHttpUrlRegex.find(trimmed)?.value?.trim()
            if (!embedded.isNullOrBlank()) {
                val lower = embedded.lowercase(Locale.US)
                if (lower.contains("://localhost") || lower.contains("://127.0.0.1")) {
                    return null
                }
                return embedded
            }

            val withoutPrefix = trimmed.replace(
                Regex("^(?:ffmpeg|ffrt\\d*|auto|solution|mpegts)\\s+", RegexOption.IGNORE_CASE),
                ""
            ).trim()
            if (withoutPrefix.startsWith("/") &&
                !withoutPrefix.startsWith("/media/file_") &&
                originUrl.startsWith("http", ignoreCase = true)
            ) {
                return "${originUrl.trimEnd('/')}$withoutPrefix"
            }

            return null
        }
    }
}
