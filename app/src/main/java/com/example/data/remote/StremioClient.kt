package com.example.data.remote

import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import com.example.data.model.StremioAddonConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stremio Addon protocol client supporting manifest parsing, IMDb/TMDB stream resolution,
 * strict filtering of non-stream donate/info/externalUrl items and mismatched titles/episodes,
 * proxy header extraction, and catalog fallback browsing.
 */
class StremioClient(
    private val httpClient: OkHttpClient = NetworkClients.withTimeouts(connectSeconds = 8, readSeconds = 10)
) {
    private val blockedKeywords = listOf(
        "donate", "donation", "patreon", "ko-fi", "kofi", "buymeacoffee", "buy me a coffee",
        "paypal", "support us", "support the", "telegram", "discord", "subscribe",
        "subscription", "premium required", "invalid api", "api key", "unauthorized",
        "debrid expired", "account expired", "configure", "configuration", "setup addon",
        "install addon", "rate limit", "too many requests", "maintenance", "announcement",
        "sponsor", "advertisement", "promo", "trailer", "teaser", "sample video",
        "no streams", "not found", "error:", "warning:", "notice:", "buy premium",
        "upgrade to", "click here", "visit our"
    )

    private val blockedUrlPatterns = listOf(
        "patreon.com", "ko-fi.com", "buymeacoffee.com", "paypal.com", "paypal.me",
        "t.me/", "telegram.me", "discord.gg", "discord.com", "youtube.com", "youtu.be",
        "imdb.com", "themoviedb.org", "github.com", "reddit.com", "twitter.com", "x.com",
        "facebook.com", "instagram.com", "stremio.com", "/donate", "/configure",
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
    ): List<ResolvedStream> = withContext(Dispatchers.IO) {
        val lookupIds = buildList {
            imdbId?.trim()?.takeIf { it.startsWith("tt") }?.let { add(it) }
            tmdbId?.takeIf { it > 0 }?.let { add("tmdb:$it") }
        }
        if (lookupIds.isEmpty()) return@withContext emptyList()

        val baseUrl = normalizeAddonBaseUrl(addon.manifestUrl)
        for (contentId in lookupIds) {
            val endpoint = if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
                "$baseUrl/stream/series/$contentId:$seasonNumber:$episodeNumber.json"
            } else {
                "$baseUrl/stream/movie/$contentId.json"
            }

            val body = executeGet(endpoint) ?: continue
            val parsed = runCatching {
                val streamsArr = JSONObject(body).optJSONArray("streams") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until streamsArr.length()) {
                        val obj = streamsArr.optJSONObject(i) ?: continue

                        // ONLY accept direct playable `url`; never treat browser `externalUrl` (donate/store pages) as a stream
                        val streamUrl = obj.optString("url").trim()
                        if (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://")) continue

                        val namePart = obj.optString("name", "").trim()
                        val titlePart = obj.optString("title", "")
                            .ifBlank { obj.optString("description", "") }
                            .trim()
                        val behaviorHints = obj.optJSONObject("behaviorHints")
                        val fileName = behaviorHints?.optString("filename", "").orEmpty().trim()

                        // 1. Reject donate / info / promo / error / non-video entries
                        if (isDonateOrNonStreamItem(namePart, titlePart, fileName, streamUrl)) continue

                        // 2. Reject mismatched season/episode entries for series
                        if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
                            val epProbe = "$titlePart $fileName"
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

                        // 3. Reject unrelated / mismatched movie or series titles
                        if (targetTitle.isNotBlank()) {
                            val releaseLabel = fileName.ifBlank {
                                titlePart.lineSequence().firstOrNull()?.trim().orEmpty()
                            }
                            if (StreamMatcher.isLikelyTitleMismatch(
                                    candidateReleaseLabel = releaseLabel,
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
                            val subUrl = subArr.optJSONObject(s)?.optString("url").orEmpty()
                            if (subUrl.startsWith("http")) subtitles.add(subUrl)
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

            if (parsed.isNotEmpty()) return@withContext parsed
        }
        emptyList()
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

        if (blockedKeywords.any { textBlob.contains(it) }) return true
        if (blockedUrlPatterns.any { urlLower.contains(it) }) return true
        if (nonVideoExtensions.any { urlPathOnly.endsWith(it) }) return true
        return false
    }

    suspend fun fetchCatalogItems(
        addon: StremioAddonConfig,
        limit: Int = 20
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeAddonBaseUrl(addon.manifestUrl)
        val manifestBody = executeGet("$baseUrl/manifest.json") ?: return@withContext emptyList()
        val catalogs = runCatching {
            JSONObject(manifestBody).optJSONArray("catalogs")
        }.getOrNull() ?: return@withContext emptyList()

        val items = mutableListOf<MediaItem>()
        for (i in 0 until minOf(catalogs.length(), 2)) {
            val cat = catalogs.optJSONObject(i) ?: continue
            val type = cat.optString("type", "movie")
            val id = cat.optString("id")
            if (id.isBlank()) continue
            val catBody = executeGet("$baseUrl/catalog/$type/$id.json") ?: continue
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
                        imdbId = metaId.takeIf { it.startsWith("tt") },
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

    private fun normalizeAddonBaseUrl(manifestUrl: String): String {
        val trimmed = manifestUrl.trim().trimEnd('/')
        return if (trimmed.endsWith("/manifest.json", ignoreCase = true)) {
            trimmed.removeSuffix("/manifest.json").removeSuffix("/MANIFEST.JSON")
        } else {
            trimmed
        }
    }

    private fun executeGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "NetflixProMobile/1.0")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }.getOrNull()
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
