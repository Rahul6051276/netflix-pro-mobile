package com.netflixpro.tv.data.remote

import android.util.LruCache
import com.netflixpro.tv.data.model.LiveTvCategory
import com.netflixpro.tv.data.model.LiveTvChannel
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.data.model.ResolvedStream
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.data.model.StalkerPortalConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class StalkerClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 8, readSeconds = 12)
) {
    private data class StalkerSession(
        val endpointUrl: String,
        val token: String,
        val createdAtMs: Long
    )

    private data class MatchedPortalItem(
        val json: JSONObject,
        val name: String,
        val categoryName: String,
        val matchScore: Int,
        val hindiBoost: Boolean,
        val isSeriesItem: Boolean
    )

    private val sessionCache = LruCache<String, StalkerSession>(6)
    private val categoryCache = LruCache<String, Pair<Long, Map<String, String>>>(6)
    private val sessionTtlMs = TimeUnit.MINUTES.toMillis(20)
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
        val session = authenticate(portal) ?: return@withContext emptyList()
        val genresRaw = stalkerGet(session, portal, mapOf("type" to "itv", "action" to "get_genres"))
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
            portal = portal,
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
                        if (rawLogo.startsWith("http")) rawLogo else "${portal.portalUrl.trimEnd('/')}/${rawLogo.trimStart('/')}"
                    }
                    add(
                        LiveTvChannel(
                            id = "stalker_itv_${portal.id.hashCode()}_$id",
                            name = name,
                            number = obj.optString("number").ifBlank { (i + 1).toString() },
                            categoryId = genreId,
                            categoryName = genreName,
                            logoUrl = logo,
                            engine = SourceEngine.STALKER,
                            sourceName = portal.name,
                            headers = buildPlaybackHeaders(portal, session.token),
                            stalkerPortal = portal,
                            stalkerCmd = cmd
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

        if (channels.isEmpty()) return@withContext emptyList()
        channels.groupBy { it.categoryName }.map { (catName, list) ->
            LiveTvCategory(
                id = "st_itv_${portal.id.hashCode()}_${catName.hashCode()}",
                name = "$catName • ${portal.name}",
                channels = list
            )
        }
    }

    suspend fun resolveLiveChannel(
        portal: StalkerPortalConfig,
        cmd: String,
        channelName: String
    ): ResolvedStream? = withContext(Dispatchers.IO) {
        val session = authenticate(portal) ?: return@withContext null
        val url = createLink(session, portal, cmd, episodeNum = null, mediaType = "itv") ?: return@withContext null
        ResolvedStream(
            id = "stalker_live_${cmd.hashCode()}",
            title = channelName,
            url = url,
            engine = SourceEngine.STALKER,
            sourceName = portal.name,
            quality = "LIVE",
            languageLabel = "Live TV",
            isVerifiedReachable = true,
            priorityScore = 1700,
            headers = buildPlaybackHeaders(portal, session.token)
        )
    }

    suspend fun fetchCatalogItems(portal: StalkerPortalConfig, limit: Int = 20): List<MediaItem> = withContext(Dispatchers.IO) {
        val session = authenticate(portal) ?: return@withContext emptyList()
        val raw = stalkerGet(
            session = session,
            portal = portal,
            params = mapOf("type" to "vod", "action" to "get_ordered_list", "category" to "*", "sortby" to "added", "p" to "1")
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
                        if (uri.startsWith("http")) uri else "${portal.portalUrl.trimEnd('/')}/${uri.trimStart('/')}"
                    }
                    val isSeries = obj.optInt("is_series", 0) == 1
                    add(
                        MediaItem(
                            id = "stalker_${portal.id.hashCode()}_$id",
                            title = name,
                            overview = obj.optString("description").ifBlank { "Available via ${portal.name} (Stalker Portal)." },
                            posterUrl = screenshot,
                            backdropUrl = screenshot,
                            releaseYear = obj.optString("year").take(4),
                            rating = obj.optString("rating_imdb").toDoubleOrNull() ?: 7.6,
                            mediaType = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                            sourceTag = "STALKER",
                            directSourceId = portal.id,
                            directStreamId = cmd.ifBlank { id },
                            directPortalUrl = portal.portalUrl,
                            directMac = portal.macAddress,
                            directDeviceId = portal.deviceId.takeIf { it.isNotBlank() },
                            directDeviceId2 = portal.deviceId2.takeIf { it.isNotBlank() },
                            directSerialNumber = portal.serialNumber.takeIf { it.isNotBlank() }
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
        val session = authenticate(portal) ?: return@withContext null
        val streamUrl = createLink(session, portal, cmd) ?: return@withContext null
        StreamMatcher.buildScoredStream(
            id = "stalker_direct_${cmd.hashCode()}",
            rawTitle = title,
            url = streamUrl,
            engine = SourceEngine.STALKER,
            sourceName = portal.name,
            matchScore = 100,
            headers = buildPlaybackHeaders(portal, session.token),
            preferHindi = preferHindi,
            originalLanguage = originalLanguage
        )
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
        val session = authenticate(portal) ?: return@withContext emptyList()
        val searchQueries = StreamMatcher.buildPortalSearchQueries(title, originalTitle)
        if (searchQueries.isEmpty()) return@withContext emptyList()

        val searchTypes = if (mediaType == MediaType.SERIES) listOf("series", "vod") else listOf("vod")
        val vodCategories = fetchCategoryMap(session, portal, "vod")
        val seriesCategories = if (mediaType == MediaType.SERIES) fetchCategoryMap(session, portal, "series") else emptyMap()
        val candidatesById = linkedMapOf<String, MatchedPortalItem>()

        for (query in searchQueries) {
            for (searchType in searchTypes) {
                val raw = stalkerGet(
                    session = session,
                    portal = portal,
                    params = mapOf("type" to searchType, "action" to "get_ordered_list", "search" to query, "p" to "1")
                ) ?: continue
                val dataArr = runCatching { JSONObject(raw).optJSONObject("js")?.optJSONArray("data") }.getOrNull() ?: continue
                val catMap = if (searchType == "series") seriesCategories else vodCategories

                for (i in 0 until dataArr.length()) {
                    val obj = dataArr.optJSONObject(i) ?: continue
                    val itemId = obj.optString("id").ifBlank { "${searchType}_$i" }
                    val itemName = obj.optString("name", "").trim()
                    if (itemName.isBlank()) continue
                    val itemYear = obj.optString("year", "")
                    val itemTmdb = obj.optString("tmdb_id").toIntOrNull() ?: obj.optString("tmdb").toIntOrNull()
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
                    if (matchScore < 72) continue

                    val isSeriesItem = obj.optInt("is_series", 0) == 1 || searchType == "series"
                    val metaProbe = "$itemName $catName".lowercase()
                    val hindiBoost = metaProbe.contains("hindi") || metaProbe.contains("dub") ||
                        metaProbe.contains("dual") || metaProbe.contains("multi") || metaProbe.contains("bollywood")

                    val key = "${searchType}_$itemId"
                    val existing = candidatesById[key]
                    if (existing == null || matchScore > existing.matchScore) {
                        candidatesById[key] = MatchedPortalItem(obj, itemName, catName, matchScore, hindiBoost, isSeriesItem)
                    }
                }
            }
            if (candidatesById.values.any { it.matchScore >= 90 && (!preferHindi || it.hindiBoost) }) break
        }

        if (candidatesById.isEmpty()) return@withContext emptyList()
        val rankedCandidates = candidatesById.values.sortedWith(
            compareByDescending<MatchedPortalItem> { if (preferHindi) it.hindiBoost else false }
                .thenByDescending { it.matchScore }
        ).take(5)

        val playbackHeaders = buildPlaybackHeaders(portal, session.token)
        val resolvedStreams = mutableListOf<ResolvedStream>()

        for ((idx, candidate) in rankedCandidates.withIndex()) {
            val itemObj = candidate.json
            val cmdToResolve = if (candidate.isSeriesItem && seasonNumber != null && episodeNumber != null) {
                findSeriesEpisodeCmd(session, portal, itemObj.optString("id"), seasonNumber, episodeNumber)
                    ?: itemObj.optString("cmd")
            } else {
                itemObj.optString("cmd")
            }
            if (cmdToResolve.isBlank()) continue
            val streamUrl = createLink(session, portal, cmdToResolve, if (candidate.isSeriesItem) episodeNumber else null) ?: continue

            resolvedStreams.add(
                StreamMatcher.buildScoredStream(
                    id = "stalker_${portal.id}_${itemObj.optString("id")}_$idx",
                    rawTitle = if (seasonNumber != null && episodeNumber != null) "${candidate.name} • S${seasonNumber}E${episodeNumber}" else candidate.name,
                    url = streamUrl,
                    engine = SourceEngine.STALKER,
                    sourceName = portal.name,
                    categoryName = candidate.categoryName,
                    matchScore = candidate.matchScore,
                    headers = playbackHeaders,
                    preferHindi = preferHindi,
                    originalLanguage = originalLanguage
                )
            )
        }
        resolvedStreams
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

    private fun findSeriesEpisodeCmd(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        movieId: String,
        seasonNumber: Int,
        episodeNumber: Int
    ): String? {
        if (movieId.isBlank()) return null
        val seasonsRaw = stalkerGet(
            session, portal,
            mapOf("type" to "series", "action" to "get_ordered_list", "movie_id" to movieId, "p" to "1")
        ) ?: return null
        val seasonObj = runCatching {
            val arr = JSONObject(seasonsRaw).optJSONObject("js")?.optJSONArray("data") ?: return null
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .firstOrNull { s ->
                    s.optInt("season_number", -1) == seasonNumber ||
                        s.optString("name").contains("Season $seasonNumber", true) ||
                        s.optString("id").endsWith(":$seasonNumber")
                } ?: arr.optJSONObject((seasonNumber - 1).coerceIn(0, (arr.length() - 1).coerceAtLeast(0)))
        }.getOrNull() ?: return null

        val episodesRaw = stalkerGet(
            session, portal,
            mapOf("type" to "series", "action" to "get_ordered_list", "movie_id" to movieId, "season_id" to seasonObj.optString("id"), "p" to "1")
        ) ?: return seasonObj.optString("cmd").takeIf { it.isNotBlank() }

        return runCatching {
            val arr = JSONObject(episodesRaw).optJSONObject("js")?.optJSONArray("data")
            if (arr != null && arr.length() > 0) {
                val epObj = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    .firstOrNull { e ->
                        e.optInt("episode_number", -1) == episodeNumber ||
                            e.optString("name").contains("Episode $episodeNumber", true) ||
                            e.optString("name").contains("E${episodeNumber.toString().padStart(2, '0')}", true)
                    } ?: arr.optJSONObject((episodeNumber - 1).coerceIn(0, arr.length() - 1))
                epObj?.optString("cmd")?.takeIf { it.isNotBlank() }
            } else {
                seasonObj.optString("cmd").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun createLink(
        session: StalkerSession,
        portal: StalkerPortalConfig,
        cmd: String,
        episodeNum: Int? = null,
        mediaType: String = "vod"
    ): String? {
        val directCandidate = cmd.removePrefix("ffmpeg ").trim()
        if ((directCandidate.startsWith("http://") || directCandidate.startsWith("https://")) &&
            !directCandidate.contains("localhost") &&
            episodeNum == null
        ) {
            return directCandidate
        }
        val params = mutableMapOf("type" to mediaType, "action" to "create_link", "cmd" to cmd)
        if (episodeNum != null) params["series"] = episodeNum.toString()
        appendDeviceIdentityParams(params, portal)

        val raw = stalkerGet(session, portal, params) ?: return null
        val resolvedCmd = runCatching { JSONObject(raw).optJSONObject("js")?.optString("cmd").orEmpty() }.getOrDefault("")
        val cleanUrl = resolvedCmd.removePrefix("ffmpeg ").trim()
        return cleanUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun authenticate(portal: StalkerPortalConfig): StalkerSession? {
        val cacheKey = "${portal.portalUrl}|${portal.macAddress}|${portal.deviceId}|${portal.serialNumber}"
        val now = System.currentTimeMillis()
        sessionCache.get(cacheKey)?.let { if (now - it.createdAtMs < sessionTtlMs) return it }

        for (endpoint in buildCandidateEndpoints(portal.portalUrl)) {
            val handshakeParams = mutableMapOf("type" to "stb", "action" to "handshake", "prehash" to "0", "JsHttpRequest" to "1-xml")
            appendDeviceIdentityParams(handshakeParams, portal)
            val handshakeBody = rawRequest(endpoint, portal, null, handshakeParams) ?: continue
            val token = runCatching { JSONObject(handshakeBody).optJSONObject("js")?.optString("token").orEmpty() }.getOrDefault("")
            if (token.isNotBlank()) {
                val session = StalkerSession(endpoint, token, now)
                val metricsJson = JSONObject().apply {
                    put("mac", portal.macAddress)
                    put("sn", portal.serialNumber.ifBlank { deriveSerialFromMac(portal.macAddress) })
                    put("model", "MAG254")
                    put("type", "STB")
                    if (portal.deviceId.isNotBlank()) put("uid", portal.deviceId)
                }.toString()
                val profileParams = mutableMapOf(
                    "type" to "stb",
                    "action" to "get_profile",
                    "hd" to "1",
                    "stb_type" to "MAG254",
                    "ver" to "ImageDescription: 0.2.18-r14-pub-250; ImageDate: Fri Jan 15 15:20:44 EET 2016; PORTAL version: 5.1.0;",
                    "auth_second_step" to "1",
                    "metrics" to metricsJson
                )
                appendDeviceIdentityParams(profileParams, portal)
                stalkerGet(session, portal, profileParams)
                sessionCache.put(cacheKey, session)
                return session
            }
        }
        return null
    }

    private fun stalkerGet(session: StalkerSession, portal: StalkerPortalConfig, params: Map<String, String>): String? {
        val merged = params.toMutableMap().apply {
            put("JsHttpRequest", "1-xml")
            appendDeviceIdentityParams(this, portal)
        }
        return rawRequest(session.endpointUrl, portal, session.token, merged)
    }

    private fun appendDeviceIdentityParams(params: MutableMap<String, String>, portal: StalkerPortalConfig) {
        if (portal.deviceId.isNotBlank()) params.putIfAbsent("device_id", portal.deviceId)
        if (portal.deviceId2.isNotBlank()) params.putIfAbsent("device_id2", portal.deviceId2)
        if (portal.serialNumber.isNotBlank()) params.putIfAbsent("sn", portal.serialNumber)
    }

    private fun rawRequest(
        endpointUrl: String,
        portal: StalkerPortalConfig,
        token: String?,
        params: Map<String, String>
    ): String? = runCatching {
        val urlBuilder = endpointUrl.toHttpUrlOrNull()?.newBuilder() ?: return null
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val encodedMac = URLEncoder.encode(portal.macAddress.trim().uppercase(), "UTF-8")
        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", STB_USER_AGENT)
            .header("X-User-Agent", "Model: MAG254; Link: Ethernet")
            .header("Cookie", "mac=$encodedMac; stb_lang=en; timezone=UTC")
            .header("Referer", "${portal.portalUrl.trimEnd('/')}/")
            .header("Accept", "*/*")
        if (portal.deviceId.isNotBlank()) reqBuilder.header("X-Device-Id", portal.deviceId)
        if (!token.isNullOrBlank()) reqBuilder.header("Authorization", "Bearer $token")
        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }.getOrNull()

    private fun buildCandidateEndpoints(portalUrl: String): List<String> {
        val trimmed = portalUrl.trim().trimEnd('/')
        if (trimmed.endsWith(".php")) return listOf(trimmed)
        return listOf("$trimmed/portal.php", "$trimmed/server/load.php", "$trimmed/stalker_portal/server/load.php", "$trimmed/c/portal.php")
    }

    private fun buildPlaybackHeaders(portal: StalkerPortalConfig, token: String): Map<String, String> {
        val encodedMac = runCatching { URLEncoder.encode(portal.macAddress, "UTF-8") }.getOrDefault(portal.macAddress)
        return buildMap {
            put("User-Agent", STB_USER_AGENT)
            put("X-User-Agent", "Model: MAG254; Link: Ethernet")
            put("Cookie", "mac=$encodedMac; stb_lang=en; timezone=UTC")
            put("Authorization", "Bearer $token")
            put("Referer", "${portal.portalUrl.trimEnd('/')}/")
            if (portal.deviceId.isNotBlank()) put("X-Device-Id", portal.deviceId)
        }
    }

    private fun deriveSerialFromMac(mac: String): String {
        val hex = mac.replace(":", "").uppercase()
        return if (hex.length >= 6) "0000${hex.takeLast(6)}" else "0000000000"
    }

    companion object {
        private const val STB_USER_AGENT =
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
    }
}
