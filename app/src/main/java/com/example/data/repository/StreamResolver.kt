package com.example.data.repository

import com.example.data.local.SavedSourceEntity
import com.example.data.model.EpisodeInfo
import com.example.data.model.GistProviderBundle
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import com.example.data.model.StalkerPortalConfig
import com.example.data.model.StremioAddonConfig
import com.example.data.model.XtreamAccountConfig
import com.example.data.remote.StalkerClient
import com.example.data.remote.StreamMatcher
import com.example.data.remote.StremioClient
import com.example.data.remote.XtreamClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Direct "Watch Now" Auto Stream Resolver.
 * Queries active Stalker Portals (VOD & Series with MAC + Device ID) and Xtream IPTV servers first,
 * plus Stremio Addons if configured. Prioritizes Hindi & Hindi Dubbed / Dual / Multi streams,
 * verifies link reachability in parallel on top candidates, and returns a fallback-ready queue.
 */
class StreamResolver(
    private val xtreamClient: XtreamClient,
    private val stalkerClient: StalkerClient,
    private val stremioClient: StremioClient
) {
    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun resolveAllStreams(
        mediaItem: MediaItem,
        imdbId: String?,
        episode: EpisodeInfo?,
        gistBundle: GistProviderBundle?,
        savedSources: List<SavedSourceEntity>,
        preferHindi: Boolean,
        onStatusUpdate: (String) -> Unit = {}
    ): List<ResolvedStream> = coroutineScope {
        val seasonNum = episode?.seasonNumber
        val episodeNum = episode?.episodeNumber
        val effectiveImdb = imdbId?.takeIf { it.startsWith("tt") } ?: mediaItem.imdbId

        val stalkerPortals = buildList {
            savedSources.filter { it.isEnabled && it.engine == SourceEngine.STALKER }.forEach { s ->
                add(
                    StalkerPortalConfig(
                        id = "saved_stalker_${s.id}",
                        name = s.label.ifBlank { "Stalker Portal" },
                        portalUrl = s.url.trim().trimEnd('/'),
                        macAddress = s.macAddress.trim().uppercase(),
                        deviceId = s.deviceId.trim(),
                        deviceId2 = s.deviceId2.trim(),
                        serialNumber = s.serialNumber.trim(),
                        fromGist = false,
                        enabled = true
                    )
                )
            }
            gistBundle?.stalkerPortals?.filter { it.enabled }?.let { addAll(it) }
        }.distinctBy { "${it.portalUrl}|${it.macAddress}|${it.deviceId}" }

        val xtreamAccounts = buildList {
            savedSources.filter { it.isEnabled && it.engine == SourceEngine.XTREAM }.forEach { s ->
                add(
                    XtreamAccountConfig(
                        id = "saved_xtream_${s.id}",
                        name = s.label.ifBlank { "Xtream IPTV" },
                        baseUrl = s.url.trim().trimEnd('/'),
                        username = s.username.trim(),
                        password = s.password.trim(),
                        fromGist = false,
                        enabled = true
                    )
                )
            }
            gistBundle?.xtreamAccounts?.filter { it.enabled }?.let { addAll(it) }
        }.distinctBy { "${it.baseUrl}|${it.username}" }

        val stremioAddons = buildList {
            savedSources.filter { it.isEnabled && it.engine == SourceEngine.STREMIO }.forEach { s ->
                add(
                    StremioAddonConfig(
                        id = "saved_stremio_${s.id}",
                        name = s.label.ifBlank { "Stremio Addon" },
                        manifestUrl = s.url.trim(),
                        fromGist = false,
                        enabled = true
                    )
                )
            }
            gistBundle?.stremioAddons?.filter { it.enabled }?.let { addAll(it) }
        }.distinctBy { it.manifestUrl }

        val totalEngines = stalkerPortals.size + xtreamAccounts.size + stremioAddons.size
        onStatusUpdate(
            if (totalEngines > 0) "Matching on $totalEngines source(s) (Stalker • Xtream • Stremio)…"
            else "Checking direct stream link…"
        )

        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<ResolvedStream>>>()

        // 1. Direct stream if the selected item/episode already carries one (from fallback catalog)
        val directUrl = episode?.directStreamUrl ?: mediaItem.directStreamUrl
        if (!directUrl.isNullOrBlank()) {
            jobs.add(async {
                val engine = when (mediaItem.sourceTag.uppercase()) {
                    "XTREAM" -> SourceEngine.XTREAM
                    "STALKER" -> SourceEngine.STALKER
                    "STREMIO" -> SourceEngine.STREMIO
                    else -> SourceEngine.CLOUD
                }
                listOf(
                    StreamMatcher.buildScoredStream(
                        id = "direct_${mediaItem.id}_${episode?.id ?: "m"}",
                        rawTitle = episode?.let { "${mediaItem.title} • S${it.seasonNumber}E${it.episodeNumber}" }
                            ?: mediaItem.title,
                        url = directUrl,
                        engine = engine,
                        sourceName = "${engine.displayName} Direct",
                        matchScore = 100,
                        headers = mediaItem.directHeaders,
                        preferHindi = preferHindi
                    ).copy(priorityScore = 1600)
                )
            })
        } else if (mediaItem.sourceTag == "STALKER" &&
            !mediaItem.directPortalUrl.isNullOrBlank() &&
            !mediaItem.directMac.isNullOrBlank() &&
            !mediaItem.directStreamId.isNullOrBlank()
        ) {
            jobs.add(async {
                withTimeoutOrNull(9500L) {
                    val directPortal = StalkerPortalConfig(
                        id = mediaItem.directSourceId ?: "direct_stalker",
                        name = "Stalker Direct",
                        portalUrl = mediaItem.directPortalUrl,
                        macAddress = mediaItem.directMac,
                        deviceId = mediaItem.directDeviceId.orEmpty(),
                        deviceId2 = mediaItem.directDeviceId2.orEmpty(),
                        serialNumber = mediaItem.directSerialNumber.orEmpty()
                    )
                    stalkerClient.resolveDirectCmd(
                        portal = directPortal,
                        cmd = mediaItem.directStreamId,
                        title = mediaItem.title,
                        preferHindi = preferHindi
                    )?.let { listOf(it.copy(priorityScore = 1600)) } ?: emptyList()
                }.orEmpty()
            })
        }

        // 2. Parallel Stalker Portal VOD & Series resolution (Priority #1)
        stalkerPortals.take(6).forEach { portal ->
            jobs.add(async {
                withTimeoutOrNull(10_000L) {
                    stalkerClient.resolveStreams(
                        portal = portal,
                        title = mediaItem.title,
                        originalTitle = mediaItem.originalTitle,
                        releaseYear = mediaItem.releaseYear,
                        tmdbId = mediaItem.tmdbId,
                        mediaType = mediaItem.mediaType,
                        seasonNumber = seasonNum,
                        episodeNumber = episodeNum,
                        preferHindi = preferHindi
                    )
                }.orEmpty()
            })
        }

        // 3. Parallel Xtream IPTV VOD & Series resolution (Priority #1)
        xtreamAccounts.take(6).forEach { account ->
            jobs.add(async {
                withTimeoutOrNull(10_000L) {
                    if (mediaItem.mediaType == MediaType.SERIES && seasonNum != null && episodeNum != null) {
                        xtreamClient.resolveSeriesEpisodeStreams(
                            account = account,
                            title = mediaItem.title,
                            originalTitle = mediaItem.originalTitle,
                            year = mediaItem.releaseYear,
                            tmdbId = mediaItem.tmdbId,
                            seasonNumber = seasonNum,
                            episodeNumber = episodeNum,
                            preferHindi = preferHindi
                        )
                    } else {
                        xtreamClient.resolveMovieStreams(
                            account = account,
                            title = mediaItem.title,
                            originalTitle = mediaItem.originalTitle,
                            year = mediaItem.releaseYear,
                            tmdbId = mediaItem.tmdbId,
                            preferHindi = preferHindi
                        )
                    }
                }.orEmpty()
            })
        }

        // 4. Parallel Stremio Addon resolution via IMDb ID (secondary fallback / supplement)
        if (!effectiveImdb.isNullOrBlank()) {
            stremioAddons.take(6).forEach { addon ->
                jobs.add(async {
                    withTimeoutOrNull(8500L) {
                        stremioClient.resolveStreams(
                            addon = addon,
                            imdbId = effectiveImdb,
                            mediaType = mediaItem.mediaType,
                            seasonNumber = seasonNum,
                            episodeNumber = episodeNum
                        )
                    }.orEmpty()
                })
            }
        }

        val candidateList = jobs.awaitAll()
            .flatten()
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<ResolvedStream> { if (preferHindi) it.isHindiPriority else false }
                    .thenByDescending { it.engine == SourceEngine.STALKER || it.engine == SourceEngine.XTREAM }
                    .thenByDescending { it.priorityScore }
            )

        if (candidateList.isEmpty()) return@coroutineScope emptyList()

        // 5. Fast parallel link verification on top 6 streams so dead links never block start of playback
        onStatusUpdate("Verifying best working stream…")
        val topToProbe = candidateList.take(6)
        val remaining = candidateList.drop(6)

        val verifiedTop = topToProbe.map { stream ->
            async {
                val ok = withTimeoutOrNull(3200L) { probeStreamReachable(stream) } ?: false
                stream.copy(isVerifiedReachable = ok)
            }
        }.awaitAll()

        // Put verified working streams at the very top while keeping Hindi & Stalker/Xtream priority intact,
        // and keep unverified candidates right behind as automatic fallbacks!
        (verifiedTop + remaining).sortedWith(
            compareByDescending<ResolvedStream> { it.isVerifiedReachable }
                .thenByDescending { if (preferHindi) it.isHindiPriority else false }
                .thenByDescending { it.engine == SourceEngine.STALKER || it.engine == SourceEngine.XTREAM }
                .thenByDescending { it.priorityScore }
        )
    }

    private suspend fun probeStreamReachable(stream: ResolvedStream): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val reqBuilder = Request.Builder()
                .url(stream.url)
                .header("Range", "bytes=0-1024")
                .header("User-Agent", stream.headers["User-Agent"] ?: "NetflixProPlayer/1.0")
                .get()
            stream.headers.forEach { (k, v) ->
                if (!k.equals("User-Agent", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val isHtmlErrorPage = contentType.contains("text/html") && !stream.url.contains(".m3u8", true)
                (code in 200..299 || code == 206) && !isHtmlErrorPage
            }
        }.getOrDefault(false)
    }
}
