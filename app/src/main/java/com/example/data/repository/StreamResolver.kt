package com.example.data.repository

import com.example.data.local.SavedSourceEntity
import com.example.data.model.EpisodeInfo
import com.example.data.model.GistProviderBundle
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import com.example.data.model.SourceScanEntry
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
    val isFinished: Boolean = false,
    val scanEntry: SourceScanEntry? = null
)

/**
 * Parallel / Progressive Multi-Source Stream Resolver.
 * Prioritizes active Xtream IPTV accounts first (with full VOD/Series streaming scan + get_vod_info /
 * get_series_info verification without tripping single-connection IPTV limits), keeps Stalker Portals
 * running independently in parallel with bounded timeouts so they never block Xtream, and filters
 * Stremio streams strictly against donate/info/HTML/mismatched items.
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

        val xtreamAccounts = buildList {
            savedSources.filter { it.isEnabled && it.engine == SourceEngine.XTREAM }.forEach { s ->
                val extracted = if (s.username.isBlank() || s.password.isBlank()) {
                    XtreamClient.extractCredentialsFromUrl(s.url)
                } else null
                val cleanUrl = extracted?.first ?: XtreamClient.normalizeBaseUrl(s.url)
                val finalUser = s.username.trim().ifBlank { extracted?.second.orEmpty() }
                val finalPass = s.password.trim().ifBlank { extracted?.third.orEmpty() }
                if (cleanUrl.isNotBlank() && finalUser.isNotBlank() && finalPass.isNotBlank()) {
                    add(
                        XtreamAccountConfig(
                            id = "saved_xtream_${s.id}",
                            name = s.label.ifBlank { "Xtream IPTV" },
                            baseUrl = cleanUrl,
                            username = finalUser,
                            password = finalPass,
                            fromGist = false,
                            enabled = true
                        )
                    )
                }
            }
            gistBundle?.xtreamAccounts?.filter { it.enabled }?.forEach { g ->
                val cleanUrl = XtreamClient.normalizeBaseUrl(g.baseUrl)
                if (cleanUrl.isNotBlank() && g.username.isNotBlank() && g.password.isNotBlank()) {
                    add(g.copy(baseUrl = cleanUrl))
                }
            }
        }.distinctBy { "${it.baseUrl.lowercase()}|${it.username.lowercase()}" }.take(8)

        val stalkerPortals = buildList {
            savedSources.filter { it.isEnabled && it.engine == SourceEngine.STALKER }.forEach { s ->
                val cleanUrl = StalkerClient.normalizePortalUrl(s.url)
                val cleanMac = StalkerClient.normalizeMacAddress(s.macAddress)
                if (cleanUrl.isNotBlank() && cleanMac.isNotBlank()) {
                    add(
                        StalkerPortalConfig(
                            id = "saved_stalker_${s.id}",
                            name = s.label.ifBlank { "Stalker Portal" },
                            portalUrl = cleanUrl,
                            macAddress = cleanMac,
                            deviceId = s.deviceId.trim(),
                            deviceId2 = s.deviceId2.trim(),
                            serialNumber = s.serialNumber.trim(),
                            fromGist = false,
                            enabled = true
                        )
                    )
                }
            }
            gistBundle?.stalkerPortals?.filter { it.enabled }?.forEach { g ->
                val normalized = StalkerClient.normalizePortalConfig(g)
                if (normalized.portalUrl.isNotBlank() && normalized.macAddress.isNotBlank()) {
                    add(normalized)
                }
            }
        }.distinctBy { "${it.portalUrl.lowercase()}|${it.macAddress}|${it.deviceId}" }.take(8)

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
            xtreamAccounts.size +
            stalkerPortals.size +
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
                statusMessage = "Scanning $totalTasks active source(s) (Xtream • Stalker • Stremio)…"
            )
        )

        suspend fun verifyAndEmit(
            sourceLabel: String,
            engine: SourceEngine,
            rawStreams: List<ResolvedStream>
        ) {
            val verified = if (rawStreams.isEmpty()) {
                emptyList()
            } else {
                val uniqueSorted = sortStreams(rawStreams.distinctBy { it.url }, preferHindi)
                when (engine) {
                    // Xtream & Stalker streams are validated via their portal APIs; NEVER open extra
                    // Range probe sockets that consume single-use Stalker play_tokens or trip max_connections = 1.
                    SourceEngine.XTREAM, SourceEngine.STALKER -> uniqueSorted

                    // Stremio streams: probe top candidates and DROP dead/HTML/donate/error endpoints
                    SourceEngine.STREMIO -> {
                        val head = uniqueSorted.take(3)
                        val tail = uniqueSorted.drop(3)
                        val probedHead = head.map { stream ->
                            async {
                                val probeResult = withTimeoutOrNull(2500L) { probeStreamStatus(stream) }
                                    ?: ProbeOutcome.UNKNOWN
                                stream to probeResult
                            }
                        }.awaitAll().mapNotNull { (stream, outcome) ->
                            when (outcome) {
                                ProbeOutcome.PLAYABLE -> stream.copy(isVerifiedReachable = true)
                                ProbeOutcome.REJECTED -> null // Drop HTML error/donate pages & 404/403/410
                                ProbeOutcome.UNKNOWN -> stream
                            }
                        }
                        sortStreams(probedHead + tail, preferHindi)
                    }

                    // Stalker & Cloud direct links: lightweight top-1 probe
                    else -> {
                        val head = uniqueSorted.take(1)
                        val tail = uniqueSorted.drop(1)
                        val probedHead = head.map { stream ->
                            async {
                                val outcome = withTimeoutOrNull(2500L) { probeStreamStatus(stream) }
                                    ?: ProbeOutcome.UNKNOWN
                                stream.copy(isVerifiedReachable = outcome == ProbeOutcome.PLAYABLE)
                            }
                        }.awaitAll()
                        sortStreams(probedHead + tail, preferHindi)
                    }
                }
            }

            val done = completedCounter.incrementAndGet()
            val msg = if (verified.isNotEmpty()) {
                "Found ${verified.size} ${engine.badge} link(s) on $sourceLabel ($done/$totalTasks)"
            } else {
                "Checked ${engine.badge} $sourceLabel ($done/$totalTasks)…"
            }
            val entry = SourceScanEntry(
                sourceName = sourceLabel,
                engine = engine,
                foundCount = verified.size,
                note = if (verified.isNotEmpty()) "${verified.size} link(s) found" else "No matching title on this server"
            )
            send(
                ProgressiveStreamEvent(
                    newStreams = verified,
                    completedSources = done,
                    totalSources = totalTasks,
                    statusMessage = msg,
                    scanEntry = entry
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
                ).copy(priorityScore = 1700, isVerifiedReachable = true)
                verifyAndEmit("Direct Source", engine, listOf(direct))
            })
        } else if (hasDirectStalkerCmd) {
            jobs.add(launch {
                val resolved = withTimeoutOrNull(9000L) {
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
                        preferHindi = preferHindi,
                        originalLanguage = origLang
                    )?.let { listOf(it.copy(priorityScore = 1700)) } ?: emptyList()
                }.orEmpty()
                verifyAndEmit("Stalker Direct", SourceEngine.STALKER, resolved)
            })
        }

        // 2. Parallel Xtream IPTV Servers FIRST (generous 28s timeout for large VOD/Series catalogs like livebox.pro)
        xtreamAccounts.forEach { account ->
            jobs.add(launch {
                val found = withTimeoutOrNull(28_000L) {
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
                verifyAndEmit(account.name, SourceEngine.XTREAM, found)
            })
        }

        // 3. Parallel Stalker Portals (MAC + Device ID) — generous 22s timeout for multi-page VOD & Series discovery
        stalkerPortals.forEach { portal ->
            jobs.add(launch {
                val found = withTimeoutOrNull(22_000L) {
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
                verifyAndEmit(portal.name, SourceEngine.STALKER, found)
            })
        }

        // Phase 1: Complete IPTV (Direct + Xtream + Stalker) first, then run Stremio Phase 2
        jobs.joinAll()

        // 4. Parallel Stremio Addons (IMDb / TMDB) with strict donate/info/title mismatch filtering
        if (stremioEligible && stremioAddons.isNotEmpty()) {
            val stremioJobs = stremioAddons.map { addon ->
                launch {
                    val found = withTimeoutOrNull(9_000L) {
                        stremioClient.resolveStreams(
                            addon = addon,
                            imdbId = effectiveImdb,
                            tmdbId = mediaItem.tmdbId,
                            mediaType = mediaItem.mediaType,
                            seasonNumber = seasonNum,
                            episodeNumber = episodeNum,
                            preferHindi = preferHindi,
                            originalLanguage = origLang,
                            targetTitle = mediaItem.title,
                            targetOriginalTitle = mediaItem.originalTitle,
                            targetYear = mediaItem.releaseYear
                        )
                    }.orEmpty()
                    verifyAndEmit(addon.name, SourceEngine.STREMIO, found)
                }
            }
            stremioJobs.joinAll()
        }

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

    private enum class ProbeOutcome { PLAYABLE, REJECTED, UNKNOWN }

    private suspend fun probeStreamStatus(stream: ResolvedStream): ProbeOutcome = withContext(Dispatchers.IO) {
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
                val isHtmlOrJson = (contentType.contains("text/html") || contentType.contains("application/json")) &&
                    !stream.url.contains(".m3u8", true)
                when {
                    isHtmlOrJson -> ProbeOutcome.REJECTED
                    code in setOf(401, 403, 404, 410, 451) -> ProbeOutcome.REJECTED
                    code in 200..299 || code == 206 -> ProbeOutcome.PLAYABLE
                    else -> ProbeOutcome.UNKNOWN
                }
            }
        }.getOrDefault(ProbeOutcome.UNKNOWN)
    }

    companion object {
        fun sortStreams(streams: List<ResolvedStream>, preferHindi: Boolean): List<ResolvedStream> {
            return streams.sortedWith(
                compareByDescending<ResolvedStream> { if (preferHindi) it.isHindiPriority else false }
                    .thenByDescending { it.engine == SourceEngine.XTREAM || it.engine == SourceEngine.STALKER }
                    .thenByDescending { it.isVerifiedReachable }
                    .thenByDescending { it.priorityScore }
            )
        }
    }
}
