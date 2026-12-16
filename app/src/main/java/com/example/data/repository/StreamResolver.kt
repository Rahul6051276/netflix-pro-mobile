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
import okhttp3.Protocol
import okhttp3.Request
import java.util.concurrent.TimeUnit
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
 * Starts Xtream IPTV & Stalker Portals first with a brief head-start, then launches Stremio
 * Addons concurrently (never waiting 28s behind a slow IPTV server) with HTTP/1.1 resilience
 * and safe probe validation.
 */
class StreamResolver(
    private val xtreamClient: XtreamClient,
    private val stalkerClient: StalkerClient,
    private val stremioClient: StremioClient
) {
    private val probeClient = NetworkClients.sharedHttpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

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
        val effectiveImdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }?.lowercase()
            ?: mediaItem.imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }?.lowercase()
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
                val normalizedManifest = StremioClient.normalizeManifestUrl(s.url)
                if (normalizedManifest.isNotBlank()) {
                    add(
                        StremioAddonConfig(
                            id = "saved_stremio_${s.id}",
                            name = s.label.ifBlank { "Stremio Addon" },
                            manifestUrl = normalizedManifest,
                            fromGist = false,
                            enabled = true
                        )
                    )
                }
            }
            gistBundle?.stremioAddons?.filter { it.enabled }?.forEach { g ->
                val normalizedManifest = StremioClient.normalizeManifestUrl(g.manifestUrl)
                if (normalizedManifest.isNotBlank()) {
                    add(g.copy(manifestUrl = normalizedManifest))
                }
            }
        }.distinctBy { it.manifestUrl.lowercase().trimEnd('/') }.take(8)

        val directUrl = episode?.directStreamUrl ?: mediaItem.directStreamUrl
        val hasDirectStalkerCmd = directUrl.isNullOrBlank() &&
            mediaItem.sourceTag == "STALKER" &&
            !mediaItem.directPortalUrl.isNullOrBlank() &&
            !mediaItem.directMac.isNullOrBlank() &&
            !mediaItem.directStreamId.isNullOrBlank()
        val hasDirectSource = !directUrl.isNullOrBlank() || hasDirectStalkerCmd
        val stremioEligible = !effectiveImdb.isNullOrBlank() || (mediaItem.tmdbId != null && mediaItem.tmdbId > 0)

        val iptvTaskCount = (if (hasDirectSource) 1 else 0) + xtreamAccounts.size + stalkerPortals.size
        val stremioTaskCount = if (stremioEligible) stremioAddons.size else 0
        val totalTasks = iptvTaskCount + stremioTaskCount

        if (totalTasks == 0 && stremioAddons.isEmpty()) {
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

        if (totalTasks == 0 && stremioAddons.isNotEmpty() && !stremioEligible) {
            stremioAddons.forEachIndexed { idx, addon ->
                send(
                    ProgressiveStreamEvent(
                        completedSources = idx + 1,
                        totalSources = stremioAddons.size,
                        statusMessage = "Skipped ${addon.name}: missing IMDb/TMDB ID for '${mediaItem.title}'",
                        scanEntry = SourceScanEntry(
                            sourceName = addon.name,
                            engine = SourceEngine.STREMIO,
                            foundCount = 0,
                            note = "Skipped: no IMDb or TMDB ID available for this title"
                        )
                    )
                )
            }
            send(
                ProgressiveStreamEvent(
                    completedSources = stremioAddons.size,
                    totalSources = stremioAddons.size,
                    statusMessage = "No IMDb/TMDB ID available to query Stremio addons.",
                    isFinished = true
                )
            )
            return@channelFlow
        }

        val completedCounter = AtomicInteger(0)
        val iptvFoundCounter = AtomicInteger(0)
        val stremioFoundCounter = AtomicInteger(0)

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
            rawStreams: List<ResolvedStream>,
            diagnosticNote: String? = null
        ) {
            val verified = if (rawStreams.isEmpty()) {
                emptyList()
            } else {
                val uniqueSorted = sortStreams(rawStreams.distinctBy { it.url }, preferHindi)
                when (engine) {
                    // Xtream & Stalker streams are validated via their portal APIs; NEVER open extra
                    // Range probe sockets that consume single-use Stalker play_tokens or trip max_connections = 1.
                    SourceEngine.XTREAM, SourceEngine.STALKER -> uniqueSorted

                    // Stremio streams: probe top candidates only to drop definitive HTML/404/410 dead links;
                    // preserve 401/403 CDN links so ExoPlayer can play them with full headers.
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
                                ProbeOutcome.REJECTED -> null
                                ProbeOutcome.UNKNOWN -> stream
                            }
                        }
                        sortStreams(probedHead + tail, preferHindi)
                    }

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

            if (engine == SourceEngine.XTREAM || engine == SourceEngine.STALKER || engine == SourceEngine.CLOUD) {
                iptvFoundCounter.addAndGet(verified.size)
            } else if (engine == SourceEngine.STREMIO) {
                stremioFoundCounter.addAndGet(verified.size)
            }

            val done = completedCounter.incrementAndGet()
            val msg = if (verified.isNotEmpty()) {
                "Found ${verified.size} ${engine.badge} link(s) on $sourceLabel ($done/$totalTasks)"
            } else {
                "Checked ${engine.badge} $sourceLabel ($done/$totalTasks)…"
            }
            val finalNote = when {
                verified.isNotEmpty() -> "${verified.size} link(s) found"
                !diagnosticNote.isNullOrBlank() -> diagnosticNote
                else -> "No matching title on this server"
            }
            val entry = SourceScanEntry(
                sourceName = sourceLabel,
                engine = engine,
                foundCount = verified.size,
                note = finalNote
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

        val iptvJobs = mutableListOf<kotlinx.coroutines.Job>()

        // 1. Direct stream if the selected item/episode already carries one
        if (!directUrl.isNullOrBlank()) {
            iptvJobs.add(launch {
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
            iptvJobs.add(launch {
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

        // 2. Parallel Xtream IPTV Servers
        xtreamAccounts.forEach { account ->
            iptvJobs.add(launch {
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

        // 3. Parallel Stalker Portals
        stalkerPortals.forEach { portal ->
            iptvJobs.add(launch {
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

        // Give IPTV a brief 3.5s head-start so fast Xtream answers first, WITHOUT blocking Stremio for 28s
        if (iptvJobs.isNotEmpty()) {
            withTimeoutOrNull(3_500L) {
                iptvJobs.joinAll()
            }
        }

        // 4. Parallel Stremio Addons (IMDb / TMDB)
        val stremioJobs = if (stremioTaskCount > 0) {
            stremioAddons.map { addon ->
                launch {
                    val result = withTimeoutOrNull(22_000L) {
                        stremioClient.resolveStreamsWithStatus(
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
                    }
                    verifyAndEmit(
                        sourceLabel = addon.name,
                        engine = SourceEngine.STREMIO,
                        rawStreams = result?.streams.orEmpty(),
                        diagnosticNote = result?.diagnosticNote ?: "Timed out after 22s"
                    )
                }
            }
        } else {
            emptyList()
        }

        iptvJobs.joinAll()
        stremioJobs.joinAll()

        val finalIptv = iptvFoundCounter.get()
        val finalStremio = stremioFoundCounter.get()
        val doneMsg = when {
            finalIptv > 0 && finalStremio > 0 -> "Ready • $finalIptv IPTV + $finalStremio Stremio source(s)"
            finalIptv > 0 -> "Ready • $finalIptv IPTV source(s)"
            finalStremio > 0 -> "Ready • $finalStremio Stremio source(s)"
            else -> "Completed scanning all $totalTasks source(s)"
        }
        send(
            ProgressiveStreamEvent(
                completedSources = totalTasks,
                totalSources = totalTasks,
                statusMessage = doneMsg,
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
                .header(
                    "User-Agent",
                    stream.headers["User-Agent"]
                        ?: "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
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
                    !stream.url.contains(".m3u8", true) &&
                    !stream.url.contains(".mpd", true)
                when {
                    isHtmlOrJson -> ProbeOutcome.REJECTED
                    code == 404 || code == 410 -> ProbeOutcome.REJECTED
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
