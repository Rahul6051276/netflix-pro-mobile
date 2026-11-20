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
import com.example.data.remote.NetworkClients
import com.example.data.remote.StalkerClient
import com.example.data.remote.StreamMatcher
import com.example.data.remote.StremioClient
import com.example.data.remote.XtreamClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.util.concurrent.atomic.AtomicInteger

data class ProgressiveStreamEvent(
    val newStreams: List<ResolvedStream> = emptyList(),
    val completedSources: Int = 0,
    val totalSources: Int = 0,
    val statusMessage: String = "",
    val isFinished: Boolean = false
)

/**
 * Parallel / Progressive Multi-Source Stream Resolver.
 * Queries ALL active Stalker Portals (MAC + Device ID), Xtream IPTV accounts (full VOD/Series scan),
 * and Stremio Addons (IMDb / TMDB) concurrently, emitting resolved streams progressively one source
 * at a time so Media Player can start playing immediately and populate its live "Sources" drawer.
 */
class StreamResolver(
    private val xtreamClient: XtreamClient,
    private val stalkerClient: StalkerClient,
    private val stremioClient: StremioClient
) {
    private val probeClient = NetworkClients.withTimeouts(connectSeconds = 3, readSeconds = 3)

    fun resolveStreamsProgressively(
        mediaItem: MediaItem,
        imdbId: String?,
        episode: EpisodeInfo?,
        gistBundle: GistProviderBundle?,
        savedSources: List<SavedSourceEntity>,
        preferHindi: Boolean
    ): Flow<ProgressiveStreamEvent> = channelFlow {
        val seasonNum = episode?.seasonNumber
        val episodeNum = episode?.episodeNumber
        val effectiveImdb = imdbId?.takeIf { it.startsWith("tt") } ?: mediaItem.imdbId
        val origLang = mediaItem.originalLanguage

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
        }.distinctBy { "${it.portalUrl.lowercase()}|${it.macAddress}|${it.deviceId}" }.take(8)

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
        }.distinctBy { "${it.baseUrl.lowercase()}|${it.username}" }.take(8)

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
        }.distinctBy { it.manifestUrl.lowercase().trimEnd('/') }.take(8)

        val directUrl = episode?.directStreamUrl ?: mediaItem.directStreamUrl
        val hasDirectStalkerCmd = directUrl.isNullOrBlank() &&
            mediaItem.sourceTag == "STALKER" &&
            !mediaItem.directPortalUrl.isNullOrBlank() &&
            !mediaItem.directMac.isNullOrBlank() &&
            !mediaItem.directStreamId.isNullOrBlank()
        val hasDirectSource = !directUrl.isNullOrBlank() || hasDirectStalkerCmd
        val stremioEligible = !effectiveImdb.isNullOrBlank() || (mediaItem.tmdbId != null && mediaItem.tmdbId > 0)

        val totalTasks = (if (hasDirectSource) 1 else 0) +
            stalkerPortals.size +
            xtreamAccounts.size +
            (if (stremioEligible) stremioAddons.size else 0)

        if (totalTasks == 0) {
            send(
                ProgressiveStreamEvent(
                    completedSources = 0,
                    totalSources = 0,
                    statusMessage = "No active sources configured. Add Gist URL or Xtream/Stalker/Stremio in Settings.",
                    isFinished = true
                )
            )
            return@channelFlow
        }

        val completedCounter = AtomicInteger(0)
        send(
            ProgressiveStreamEvent(
                completedSources = 0,
                totalSources = totalTasks,
                statusMessage = "Scanning $totalTasks active source(s) (Stalker • Xtream • Stremio)…"
            )
        )

        suspend fun verifyTopAndEmit(sourceLabel: String, rawStreams: List<ResolvedStream>) {
            val verified = if (rawStreams.isEmpty()) {
                emptyList()
            } else {
                val sorted = sortStreams(rawStreams.distinctBy { it.url }, preferHindi)
                val head = sorted.take(2)
                val tail = sorted.drop(2)
                val probedHead = head.map { stream ->
                    async {
                        val ok = withTimeoutOrNull(2500L) { probeStreamReachable(stream) } ?: false
                        stream.copy(isVerifiedReachable = ok)
                    }
                }.awaitAll()
                sortStreams(probedHead + tail, preferHindi)
            }
            val done = completedCounter.incrementAndGet()
            val msg = if (verified.isNotEmpty()) {
                "Found ${verified.size} stream(s) on $sourceLabel ($done/$totalTasks)"
            } else {
                "Checked $sourceLabel ($done/$totalTasks)…"
            }
            send(
                ProgressiveStreamEvent(
                    newStreams = verified,
                    completedSources = done,
                    totalSources = totalTasks,
                    statusMessage = msg
                )
            )
        }

        val jobs = mutableListOf<kotlinx.coroutines.Job>()

        // 1. Direct stream if the selected item/episode already carries one
        if (!directUrl.isNullOrBlank()) {
            jobs.add(launch {
                val engine = when (mediaItem.sourceTag.uppercase()) {
                    "XTREAM" -> SourceEngine.XTREAM
                    "STALKER" -> SourceEngine.STALKER
                    "STREMIO" -> SourceEngine.STREMIO
                    else -> SourceEngine.CLOUD
                }
                val direct = StreamMatcher.buildScoredStream(
                    id = "direct_${mediaItem.id}_${episode?.id ?: "m"}",
                    rawTitle = episode?.let { "${mediaItem.title} • S${it.seasonNumber}E${it.episodeNumber}" }
                        ?: mediaItem.title,
                    url = directUrl,
                    engine = engine,
                    sourceName = "${engine.displayName} Direct",
                    matchScore = 100,
                    headers = mediaItem.directHeaders,
                    preferHindi = preferHindi,
                    originalLanguage = origLang
                ).copy(priorityScore = 1700)
                verifyTopAndEmit("Direct Source", listOf(direct))
            })
        } else if (hasDirectStalkerCmd) {
            jobs.add(launch {
                val resolved = withTimeoutOrNull(9000L) {
                    val directPortal = StalkerPortalConfig(
                        id = mediaItem.directSourceId ?: "direct_stalker",
                        name = "Stalker Direct",
                        portalUrl = mediaItem.directPortalUrl!!,
                        macAddress = mediaItem.directMac!!,
                        deviceId = mediaItem.directDeviceId.orEmpty(),
                        deviceId2 = mediaItem.directDeviceId2.orEmpty(),
                        serialNumber = mediaItem.directSerialNumber.orEmpty()
                    )
                    stalkerClient.resolveDirectCmd(
                        portal = directPortal,
                        cmd = mediaItem.directStreamId!!,
                        title = mediaItem.title,
                        preferHindi = preferHindi,
                        originalLanguage = origLang
                    )?.let { listOf(it.copy(priorityScore = 1700)) } ?: emptyList()
                }.orEmpty()
                verifyTopAndEmit("Stalker Direct", resolved)
            })
        }

        // 2. Parallel Stalker Portals (MAC + Device ID)
        stalkerPortals.forEach { portal ->
            jobs.add(launch {
                val found = withTimeoutOrNull(12_000L) {
                    stalkerClient.resolveStreams(
                        portal = portal,
                        title = mediaItem.title,
                        originalTitle = mediaItem.originalTitle,
                        releaseYear = mediaItem.releaseYear,
                        tmdbId = mediaItem.tmdbId,
                        mediaType = mediaItem.mediaType,
                        seasonNumber = seasonNum,
                        episodeNumber = episodeNum,
                        preferHindi = preferHindi,
                        originalLanguage = origLang
                    )
                }.orEmpty()
                verifyTopAndEmit(portal.name, found)
            })
        }

        // 3. Parallel Xtream IPTV Servers (full VOD/Series streaming scan)
        xtreamAccounts.forEach { account ->
            jobs.add(launch {
                val found = withTimeoutOrNull(14_000L) {
                    if (mediaItem.mediaType == MediaType.SERIES && seasonNum != null && episodeNum != null) {
                        xtreamClient.resolveSeriesEpisodeStreams(
                            account = account,
                            title = mediaItem.title,
                            originalTitle = mediaItem.originalTitle,
                            year = mediaItem.releaseYear,
                            tmdbId = mediaItem.tmdbId,
                            seasonNumber = seasonNum,
                            episodeNumber = episodeNum,
                            preferHindi = preferHindi,
                            originalLanguage = origLang
                        )
                    } else {
                        xtreamClient.resolveMovieStreams(
                            account = account,
                            title = mediaItem.title,
                            originalTitle = mediaItem.originalTitle,
                            year = mediaItem.releaseYear,
                            tmdbId = mediaItem.tmdbId,
                            preferHindi = preferHindi,
                            originalLanguage = origLang
                        )
                    }
                }.orEmpty()
                verifyTopAndEmit(account.name, found)
            })
        }

        // 4. Parallel Stremio Addons (IMDb / TMDB)
        if (stremioEligible) {
            stremioAddons.forEach { addon ->
                jobs.add(launch {
                    val found = withTimeoutOrNull(9_000L) {
                        stremioClient.resolveStreams(
                            addon = addon,
                            imdbId = effectiveImdb,
                            tmdbId = mediaItem.tmdbId,
                            mediaType = mediaItem.mediaType,
                            seasonNumber = seasonNum,
                            episodeNumber = episodeNum,
                            preferHindi = preferHindi,
                            originalLanguage = origLang
                        )
                    }.orEmpty()
                    verifyTopAndEmit(addon.name, found)
                })
            }
        }

        jobs.joinAll()

        send(
            ProgressiveStreamEvent(
                completedSources = totalTasks,
                totalSources = totalTasks,
                statusMessage = "Completed scanning all $totalTasks source(s)",
                isFinished = true
            )
        )
    }

    suspend fun resolveAllStreams(
        mediaItem: MediaItem,
        imdbId: String?,
        episode: EpisodeInfo?,
        gistBundle: GistProviderBundle?,
        savedSources: List<SavedSourceEntity>,
        preferHindi: Boolean,
        onStatusUpdate: (String) -> Unit = {}
    ): List<ResolvedStream> {
        val collected = mutableListOf<ResolvedStream>()
        resolveStreamsProgressively(
            mediaItem = mediaItem,
            imdbId = imdbId,
            episode = episode,
            gistBundle = gistBundle,
            savedSources = savedSources,
            preferHindi = preferHindi
        ).collect { event ->
            if (event.statusMessage.isNotBlank()) onStatusUpdate(event.statusMessage)
            if (event.newStreams.isNotEmpty()) collected.addAll(event.newStreams)
        }
        return sortStreams(collected.distinctBy { it.url }, preferHindi)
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

    companion object {
        fun sortStreams(streams: List<ResolvedStream>, preferHindi: Boolean): List<ResolvedStream> {
            return streams.sortedWith(
                compareByDescending<ResolvedStream> { it.isVerifiedReachable }
                    .thenByDescending { if (preferHindi) it.isHindiPriority else false }
                    .thenByDescending { it.engine == SourceEngine.STALKER || it.engine == SourceEngine.XTREAM }
                    .thenByDescending { it.priorityScore }
            )
        }
    }
}
