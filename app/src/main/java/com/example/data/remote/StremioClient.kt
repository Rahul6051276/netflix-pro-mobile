package com.example.data.remote

import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import com.example.data.model.StremioAddonConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class StremioResolveResult(
    val streams: List<ResolvedStream>,
    val diagnosticNote: String
)

/**
 * Stremio Addon protocol client supporting manifest parsing, IMDb/TMDB stream resolution,
 * HTTP/1.1 + Cloudflare resilience, smart filtering of non-stream donate/info/externalUrl items,
 * proxy header extraction, and catalog fallback browsing.
 */
class StremioClient(
    private val httpClient: OkHttpClient = defaultStremioHttpClient()
) {
    private val hardBlockKeywords = listOf(
        "debrid expired", "account expired", "invalid api", "api key", "unauthorized",
        "premium required", "setup addon", "install addon", "rate limit", "too many requests",
        "no streams", "buy premium", "upgrade to", "donate at", "support the project",
        "support us", "configuration required", "not configured"
    )

    private val softBlockKeywords = listOf(
        "donate", "donation", "patreon", "ko-fi", "kofi", "buymeacoffee", "buy me a coffee",
        "paypal", "telegram", "discord", "subscribe", "subscription", "configure",
        "maintenance", "announcement", "sponsor", "advertisement", "promo",
        "trailer", "teaser", "sample video", "not found", "error:", "warning:",
        "notice:", "click here", "visit our"
    )

    private val videoMetadataHintRegex = Regex(
        "(?:\\b(?:2160p|4k|uhd|1080p|fhd|720p|480p|360p|hevc|h\\.?26[45]|x26[45]|web[-.\\s]?dl|webdl|webrip|bluray|bdrip|hdrip)\\b|" +
            "\\b\\d+(?:\\.\\d+)?\\s*(?:gb|mb|gib|mib)\\b|" +
            "\\.(?:mkv|mp4|m3u8|mpd|avi|mov|ts)\\b)",
        RegexOption.IGNORE_CASE
    )

    private val genericFilenameRegex = Regex(
        "^(?:video|stream|movie|film|episode|index|master|playlist|play|direct|proxy|server|hls|dash|media|file|default|1080p|720p|480p|4k|hindi|dubbed|dual|multi)(?:[_\\-.\\s]*\\d*)?\\.(?:mkv|mp4|m3u8|mpd|avi|mov|ts|webm)$",
        RegexOption.IGNORE_CASE
    )

    private val blockedUrlPatterns = listOf(
        "patreon.com", "ko-fi.com", "buymeacoffee.com", "paypal.com", "paypal.me",
        "t.me/", "telegram.me", "discord.gg", "discord.com", "youtube.com", "youtu.be",
        "imdb.com", "themoviedb.org", "github.com", "reddit.com", "twitter.com", "x.com",
        "facebook.com", "instagram.com", "stremio.com", "/donate",
        "/manifest.json", ".html", ".htm"
    )

    private val nonVideoExtensions = listOf(
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".pdf", ".txt", ".zip", ".rar", ".apk"
    )

    private val seasonEpisodeRegex = Regex("\\bS(\\d{1,2})\\s*E(\\d{1,2})\\b", RegexOption.IGNORE_CASE)

    suspend fun resolveStreams(
        addon: StremioAddonConfig,
        imdbId: String?,
        tmdbId: Int? = null,
        mediaType: MediaType,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        preferHindi: Boolean = true,
        originalLanguage: String = "",
        targetTitle: String = "",
        targetOriginalTitle: String = targetTitle,
        targetYear: String = ""
    ): List<ResolvedStream> = resolveStreamsWithStatus(
        addon = addon,
        imdbId = imdbId,
        tmdbId = tmdbId,
        mediaType = mediaType,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        preferHindi = preferHindi,
        originalLanguage = originalLanguage,
        targetTitle = targetTitle,
        targetOriginalTitle = targetOriginalTitle,
        targetYear = targetYear
    ).streams

    suspend fun resolveStreamsWithStatus(
        addon: StremioAddonConfig,
        imdbId: String?,
        tmdbId: Int? = null,
        mediaType: MediaType,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        preferHindi: Boolean = true,
        originalLanguage: String = "",
        targetTitle: String = "",
        targetOriginalTitle: String = targetTitle,
        targetYear: String = ""
    ): StremioResolveResult = withContext(Dispatchers.IO) {
        val lookupIds = buildList {
            imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }?.lowercase()?.let { add(it) }
            tmdbId?.takeIf { it > 0 }?.let { add("tmdb:$it") }
        }
        if (lookupIds.isEmpty()) {
            return@withContext StremioResolveResult(emptyList(), "Skipped: missing IMDb/TMDB ID")
        }

        val baseAndQuery = extractBaseAndQuery(addon.manifestUrl)
        if (baseAndQuery.first.isBlank()) {
            return@withContext StremioResolveResult(emptyList(), "Invalid Stremio manifest URL")
        }

        var torrentOnlyCount = 0
        var externalOnlyCount = 0
        var lastRawCount = 0
        var lastHttpError: String? = null

        for (contentId in lookupIds) {
            val streamPath = if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
                "/stream/series/$contentId:$seasonNumber:$episodeNumber.json"
            } else {
                "/stream/movie/$contentId.json"
            }
            val endpoint = resolveEndpointUrl(baseAndQuery, streamPath)

            val response = executeGetDetailed(endpoint)
            val body = response.body
            if (body == null) {
                lastHttpError = response.errorNote ?: lastHttpError
                continue
            }

            var rawArrCount = 0
            val parsed = runCatching {
                val streamsArr = JSONObject(body).optJSONArray("streams") ?: return@runCatching emptyList()
                rawArrCount = streamsArr.length()
                buildList {
                    for (i in 0 until streamsArr.length()) {
                        val obj = streamsArr.optJSONObject(i) ?: continue

                        val rawUrl = obj.optString("url").trim()
                        if (rawUrl.isBlank()) {
                            if (obj.optString("infoHash").isNotBlank()) torrentOnlyCount++
                            else if (obj.optString("externalUrl").isNotBlank()) externalOnlyCount++
                            continue
                        }

                        val streamUrl = resolveMediaUrl(rawUrl, baseAndQuery.first)
                        if (!streamUrl.startsWith("http://", ignoreCase = true) &&
                            !streamUrl.startsWith("https://", ignoreCase = true)
                        ) {
                            continue
                        }

                        val namePart = obj.optString("name", "").trim()
                        val titlePart = obj.optString("title", "")
                            .ifBlank { obj.optString("description", "") }
                            .trim()
                        val behaviorHints = obj.optJSONObject("behaviorHints")
                        val fileName = behaviorHints?.optString("filename", "").orEmpty().trim()

                        // 1. Reject donate / info / promo / error / non-video entries without breaking real streams
                        if (isDonateOrNonStreamItem(namePart, titlePart, fileName, streamUrl)) continue

                        // 2. Reject mismatched season/episode entries for series
                        if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
                            val epProbe = "$namePart $titlePart $fileName"
                            val seMatch = seasonEpisodeRegex.find(epProbe)
                            if (seMatch != null) {
                                val parsedS = seMatch.groupValues[1].toIntOrNull()
                                val parsedE = seMatch.groupValues[2].toIntOrNull()
                                if (parsedS != null && parsedE != null &&
                                    (parsedS != seasonNumber || parsedE != episodeNumber)
                                ) {
                                    continue
                                }
                            }
                        }

                        // 3. Only check title mismatch when the addon supplies an explicit non-generic release filename
                        if (targetTitle.isNotBlank() && fileName.isNotBlank() && !genericFilenameRegex.matches(fileName)) {
                            if (StreamMatcher.isLikelyTitleMismatch(
                                    candidateReleaseLabel = fileName,
                                    targetTitle = targetTitle,
                                    targetOriginalTitle = targetOriginalTitle,
                                    targetYear = targetYear
                                )
                            ) {
                                continue
                            }
                        }

                        val combinedLabel = listOf(namePart, titlePart)
                            .filter { it.isNotBlank() }
                            .joinToString(" • ")

                        val headers = mutableMapOf<String, String>()
                        val proxyHeaders = behaviorHints
                            ?.optJSONObject("proxyHeaders")
                            ?.optJSONObject("request")
                        if (proxyHeaders != null) {
                            val keys = proxyHeaders.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val v = proxyHeaders.optString(k)
                                if (v.isNotBlank()) headers[k] = v
                            }
                        }

                        val subtitles = mutableListOf<String>()
                        val subArr = obj.optJSONArray("subtitles") ?: JSONArray()
                        for (s in 0 until subArr.length()) {
                            val rawSub = subArr.optJSONObject(s)?.optString("url").orEmpty().trim()
                            val subUrl = resolveMediaUrl(rawSub, baseAndQuery.first)
                            if (subUrl.startsWith("http://", ignoreCase = true) ||
                                subUrl.startsWith("https://", ignoreCase = true)
                            ) {
                                subtitles.add(subUrl)
                            }
                        }

                        add(
                            StreamMatcher.buildScoredStream(
                                id = "stremio_${addon.id}_${i}_${streamUrl.hashCode()}",
                                rawTitle = combinedLabel.ifBlank { addon.name },
                                url = streamUrl,
                                engine = SourceEngine.STREMIO,
                                sourceName = addon.name,
                                matchScore = 88,
                                headers = headers,
                                subtitleUrls = subtitles,
                                preferHindi = preferHindi,
                                originalLanguage = originalLanguage,
                                extraMeta = fileName
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())

            lastRawCount = rawArrCount
            if (parsed.isNotEmpty()) {
                return@withContext StremioResolveResult(parsed, "${parsed.size} link(s) found")
            }
        }

        val note = when {
            torrentOnlyCount > 0 ->
                "Returned $torrentOnlyCount P2P torrent link(s) (needs Debrid/HTTP addon)"
            externalOnlyCount > 0 && lastRawCount == externalOnlyCount ->
                "Returned $externalOnlyCount browser-only link(s) (no playable video)"
            lastHttpError != null -> lastHttpError
            else -> "0 playable streams returned by addon"
        }
        StremioResolveResult(emptyList(), note)
    }

    private fun isDonateOrNonStreamItem(
        name: String,
        title: String,
        fileName: String,
        url: String
    ): Boolean {
        val textBlob = "$name $title $fileName".lowercase()
        val urlLower = url.lowercase()
        val urlPathOnly = urlLower.substringBefore("?").substringBefore("#")

        if (blockedUrlPatterns.any { urlLower.contains(it) }) return true
        if (urlPathOnly.endsWith("/configure") || urlPathOnly.endsWith("/configure/")) return true
        if (nonVideoExtensions.any { urlPathOnly.endsWith(it) }) return true

        if (hardBlockKeywords.any { textBlob.contains(it) }) return true

        val nameLower = name.lowercase()
        val hasVideoMeta = videoMetadataHintRegex.containsMatchIn(textBlob) ||
            fileName.isNotBlank() ||
            videoMetadataHintRegex.containsMatchIn(urlPathOnly)

        if (!hasVideoMeta && softBlockKeywords.any { textBlob.contains(it) }) return true
        if (softBlockKeywords.any { nameLower.contains(it) } && !videoMetadataHintRegex.containsMatchIn(nameLower)) {
            return true
        }
        return false
    }

    suspend fun fetchCatalogItems(
        addon: StremioAddonConfig,
        limit: Int = 20
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val baseAndQuery = extractBaseAndQuery(addon.manifestUrl)
        if (baseAndQuery.first.isBlank()) return@withContext emptyList()
        val manifestBody = executeGetDetailed(resolveEndpointUrl(baseAndQuery, "/manifest.json")).body
            ?: return@withContext emptyList()
        val catalogs = runCatching {
            JSONObject(manifestBody).optJSONArray("catalogs")
        }.getOrNull() ?: return@withContext emptyList()

        val items = mutableListOf<MediaItem>()
        for (i in 0 until minOf(catalogs.length(), 2)) {
            val cat = catalogs.optJSONObject(i) ?: continue
            val type = cat.optString("type", "movie")
            val id = cat.optString("id")
            if (id.isBlank()) continue
            val catBody = executeGetDetailed(resolveEndpointUrl(baseAndQuery, "/catalog/$type/$id.json")).body
                ?: continue
            val metas = runCatching { JSONObject(catBody).optJSONArray("metas") }.getOrNull() ?: continue
            for (m in 0 until minOf(metas.length(), limit)) {
                val meta = metas.optJSONObject(m) ?: continue
                val metaId = meta.optString("id")
                val name = meta.optString("name")
                if (metaId.isBlank() || name.isBlank()) continue
                val poster = meta.optString("poster").takeIf { it.startsWith("http") }
                val backdrop = meta.optString("background").takeIf { it.startsWith("http") } ?: poster
                items.add(
                    MediaItem(
                        id = "stremio_${type}_$metaId",
                        imdbId = metaId.takeIf { it.startsWith("tt", ignoreCase = true) },
                        title = name,
                        overview = meta.optString("description", ""),
                        posterUrl = poster,
                        backdropUrl = backdrop,
                        releaseYear = meta.optString("releaseInfo").take(4),
                        rating = meta.optString("imdbRating").toDoubleOrNull() ?: 7.5,
                        mediaType = if (type.equals("series", ignoreCase = true)) MediaType.SERIES else MediaType.MOVIE,
                        sourceTag = "STREMIO"
                    )
                )
            }
        }
        items
    }

    private data class HttpFetchOutcome(
        val body: String? = null,
        val errorNote: String? = null
    )

    private suspend fun executeGetDetailed(url: String): HttpFetchOutcome {
        val userAgents = listOf(STREMIO_USER_AGENT, BROWSER_USER_AGENT)
        var lastErr = "Connection/timeout error"
        for ((attempt, ua) in userAgents.withIndex()) {
            if (attempt > 0) delay(350L)
            val result = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("User-Agent", ua)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val code = resp.code
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        return@runCatching HttpFetchOutcome(body = body) to false
                    }
                    val retryable = code == 403 || code == 429 || code in 500..599
                    HttpFetchOutcome(errorNote = "Addon returned HTTP $code") to retryable
                }
            }.getOrElse { err ->
                val isTimeout = err is java.net.SocketTimeoutException
                val note = if (isTimeout) "Addon timed out" else "Network error: ${err.javaClass.simpleName}"
                HttpFetchOutcome(errorNote = note) to true
            }
            val (outcome, shouldRetry) = result
            if (outcome.body != null) return outcome
            if (outcome.errorNote != null) lastErr = outcome.errorNote
            if (!shouldRetry) break
        }
        return HttpFetchOutcome(errorNote = lastErr)
    }

    companion object {
        private const val STREMIO_USER_AGENT = "Stremio/4.4.168 (Linux; Android)"
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun defaultStremioHttpClient(): OkHttpClient = NetworkClients.sharedHttpClient.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .build()

        fun normalizeManifestUrl(raw: String): String {
            val cleaned = raw.replace("\r", "").replace("\n", "").trim()
            if (cleaned.isBlank()) return ""
            val withScheme = when {
                cleaned.startsWith("stremio://", ignoreCase = true) ->
                    "https://" + cleaned.substringAfter("://")
                cleaned.startsWith("http://", ignoreCase = true) ||
                    cleaned.startsWith("https://", ignoreCase = true) -> cleaned
                else -> "https://$cleaned"
            }
            return withScheme.trimEnd('/')
        }

        fun extractBaseAndQuery(manifestUrl: String): Pair<String, String> {
            val normalized = normalizeManifestUrl(manifestUrl)
            if (normalized.isBlank()) return "" to ""
            val queryIdx = normalized.indexOf('?')
            val pathPart = (if (queryIdx >= 0) normalized.substring(0, queryIdx) else normalized)
                .substringBefore('#')
                .trimEnd('/')
            val queryPart = if (queryIdx >= 0) normalized.substring(queryIdx + 1).substringBefore('#') else ""
            val base = when {
                pathPart.endsWith("/manifest.json", ignoreCase = true) ->
                    pathPart.dropLast("/manifest.json".length)
                pathPart.endsWith("/configure", ignoreCase = true) ->
                    pathPart.dropLast("/configure".length)
                else -> pathPart
            }.trimEnd('/')
            return base to queryPart
        }

        fun resolveEndpointUrl(baseAndQuery: Pair<String, String>, path: String): String {
            val (base, query) = baseAndQuery
            val suffix = if (query.isNotBlank()) "?$query" else ""
            return "$base$path$suffix"
        }

        fun resolveMediaUrl(rawStreamUrl: String, addonBaseUrl: String): String {
            val trimmed = rawStreamUrl.trim()
            if (trimmed.isBlank()) return ""
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return trimmed
            }
            if (trimmed.startsWith("//")) {
                return "https:$trimmed"
            }
            if (trimmed.startsWith("/")) {
                val parsed = addonBaseUrl.toHttpUrlOrNull() ?: return trimmed
                val portPart = if ((parsed.scheme == "http" && parsed.port == 80) ||
                    (parsed.scheme == "https" && parsed.port == 443)
                ) "" else ":${parsed.port}"
                return "${parsed.scheme}://${parsed.host}$portPart$trimmed"
            }
            return trimmed
        }
    }
}

/**
 * Shared quality / language / Hindi-Dual priority metadata parser for all stream engines.
 */
object StreamMetaParser {
    fun buildResolvedStream(
        id: String,
        rawTitle: String,
        url: String,
        engine: SourceEngine,
        sourceName: String,
        categoryName: String = "",
        matchScore: Int = 90,
        headers: Map<String, String> = emptyMap(),
        subtitleUrls: List<String> = emptyList(),
        preferHindi: Boolean = true
    ): ResolvedStream = StreamMatcher.buildScoredStream(
        id = id,
        rawTitle = rawTitle,
        url = url,
        engine = engine,
        sourceName = sourceName,
        categoryName = categoryName,
        matchScore = matchScore,
        headers = headers,
        subtitleUrls = subtitleUrls,
        preferHindi = preferHindi
    )
}
