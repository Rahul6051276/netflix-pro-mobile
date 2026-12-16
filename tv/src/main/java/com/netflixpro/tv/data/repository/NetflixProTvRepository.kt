package com.netflixpro.tv.data.repository

import com.netflixpro.tv.data.local.AppDao
import com.netflixpro.tv.data.local.AppPreferences
import com.netflixpro.tv.data.local.ContinueWatchingEntity
import com.netflixpro.tv.data.local.SavedSourceEntity
import com.netflixpro.tv.data.local.SettingsDataStore
import com.netflixpro.tv.data.local.VideoDecoderMode
import com.netflixpro.tv.data.local.WatchlistEntity
import com.netflixpro.tv.data.model.CatalogRow
import com.netflixpro.tv.data.model.CatalogRowStyle
import com.netflixpro.tv.data.model.ContinueWatchingItem
import com.netflixpro.tv.data.model.EpisodeInfo
import com.netflixpro.tv.data.model.GenreCategory
import com.netflixpro.tv.data.model.GistProviderBundle
import com.netflixpro.tv.data.model.LiveTvCategory
import com.netflixpro.tv.data.model.LiveTvChannel
import com.netflixpro.tv.data.model.MediaDetails
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.data.model.OttPlatform
import com.netflixpro.tv.data.model.ResolvedStream
import com.netflixpro.tv.data.model.SortOption
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.data.model.StalkerPortalConfig
import com.netflixpro.tv.data.model.StremioAddonConfig
import com.netflixpro.tv.data.model.XtreamAccountConfig
import com.netflixpro.tv.data.remote.GistSourceClient
import com.netflixpro.tv.data.remote.StalkerClient
import com.netflixpro.tv.data.remote.StreamMatcher
import com.netflixpro.tv.data.remote.StremioClient
import com.netflixpro.tv.data.remote.TmdbClient
import com.netflixpro.tv.data.remote.TmdbConfig
import com.netflixpro.tv.data.remote.XtreamClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

data class HomeFeedData(
    val heroItems: List<MediaItem>,
    val rows: List<CatalogRow>,
    val tmdbConfigured: Boolean,
    val usingSourceFallback: Boolean,
    val activeSourceCount: Int
)

class NetflixProTvRepository(
    private val appDao: AppDao,
    private val settingsStore: SettingsDataStore,
    private val tmdbClient: TmdbClient,
    private val gistClient: GistSourceClient,
    private val xtreamClient: XtreamClient,
    private val stalkerClient: StalkerClient,
    private val stremioClient: StremioClient,
    private val streamResolver: StreamResolver
) {
    @Volatile
    private var cachedGistBundle: GistProviderBundle? = null

    val preferencesFlow: Flow<AppPreferences> = settingsStore.preferencesFlow
    val watchlistFlow: Flow<List<MediaItem>> = appDao.observeWatchlist().map { list -> list.map { it.toMediaItem() } }
    val continueWatchingFlow: Flow<List<ContinueWatchingItem>> = appDao.observeContinueWatching().map { list -> list.map { it.toContinueWatchingItem() } }
    val savedSourcesFlow: Flow<List<SavedSourceEntity>> = appDao.observeSavedSources()

    suspend fun syncGistBundle(forceRefresh: Boolean = false): GistProviderBundle {
        val prefs = settingsStore.currentPreferences()
        if (!prefs.gistEnabled) {
            return GistProviderBundle(gistUrl = prefs.gistUrl, error = "Gist source disabled")
        }
        val existing = cachedGistBundle
        if (!forceRefresh &&
            existing != null &&
            existing.gistUrl == prefs.gistUrl &&
            existing.error == null &&
            existing.totalCount > 0
        ) {
            return existing
        }
        val fetched = gistClient.fetchBundle(prefs.gistUrl)
        if ((fetched.error == null && fetched.totalCount > 0) || existing == null) {
            cachedGistBundle = fetched
        }
        return fetched
    }

    suspend fun loadHomeFeed(): HomeFeedData = coroutineScope {
        val prefs = settingsStore.currentPreferences()
        val savedSources = appDao.getEnabledSavedSources()
        val gistDeferred = async { if (prefs.gistEnabled) syncGistBundle(false) else null }

        val tmdbReady = TmdbConfig.isConfigured
        if (tmdbReady) {
            val bollywoodLatestJob = async { tmdbClient.fetchBollywoodLatestMovies() }
            val southLatestJob = async { tmdbClient.fetchSouthLatestMovies() }
            val hollywoodLatestJob = async { tmdbClient.fetchHollywoodLatestMovies() }
            val actionAdventureJob = async { tmdbClient.fetchActionAdventureMix() }
            val thrillerSuspenseJob = async { tmdbClient.fetchThrillerSuspenseMix() }
            val crimeMysteryJob = async { tmdbClient.fetchCrimeMysteryMix(prefs.filterDailySoaps) }
            val netflixJob = async { tmdbClient.discoverByOttPlatform(8, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val primeJob = async { tmdbClient.discoverByOttPlatform(119, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val hindiWebSeriesJob = async { tmdbClient.fetchTrendingHindiWebSeries(prefs.filterDailySoaps) }
            val hotstarJob = async { tmdbClient.discoverByOttPlatform(122, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val jioCinemaJob = async { tmdbClient.discoverByOttPlatform(220, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val sonyLivJob = async { tmdbClient.discoverByOttPlatform(237, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val zee5Job = async { tmdbClient.discoverByOttPlatform(232, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val mxPlayerJob = async { tmdbClient.discoverByOttPlatform(515, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val appleTvJob = async { tmdbClient.discoverByOttPlatform(350, "IN", SortOption.POPULAR, prefs.filterDailySoaps) }
            val maxHboJob = async { tmdbClient.discoverByOttPlatform(1899, "US", SortOption.POPULAR, prefs.filterDailySoaps) }

            val bollywoodLatest = bollywoodLatestJob.await()
            val southLatest = southLatestJob.await()
            val hollywoodLatest = hollywoodLatestJob.await()
            val actionAdventure = actionAdventureJob.await()
            val thrillerSuspense = thrillerSuspenseJob.await()
            val crimeMystery = crimeMysteryJob.await()
            val netflixHits = netflixJob.await()
            val primeHits = primeJob.await()
            val hindiWebSeries = hindiWebSeriesJob.await()
            val hotstarHits = hotstarJob.await()
            val jioCinemaHits = jioCinemaJob.await()
            val sonyLivHits = sonyLivJob.await()
            val zee5Hits = zee5Job.await()
            val mxPlayerHits = mxPlayerJob.await()
            val appleTvHits = appleTvJob.await()
            val maxHboHits = maxHboJob.await()
            val gist = gistDeferred.await()

            val rows = buildList {
                if (bollywoodLatest.isNotEmpty()) add(CatalogRow("bollywood_latest", "Bollywood Latest Movies", bollywoodLatest, showNewBadge = true))
                if (southLatest.isNotEmpty()) add(CatalogRow("south_latest", "South Latest Movies (Hindi Dubbed)", southLatest, showNewBadge = true))
                if (hollywoodLatest.isNotEmpty()) add(CatalogRow("hollywood_latest", "English / Hollywood Latest Movies", hollywoodLatest, showNewBadge = true))
                if (actionAdventure.isNotEmpty()) add(CatalogRow("action_adventure_mix", "Action & Adventure", actionAdventure, style = CatalogRowStyle.CINEMA_WIDE))
                if (thrillerSuspense.isNotEmpty()) add(CatalogRow("thriller_suspense_mix", "Thriller & Suspense", thrillerSuspense))
                if (crimeMystery.isNotEmpty()) add(CatalogRow("crime_mystery_mix", "Crime & Mystery Suspense", crimeMystery, style = CatalogRowStyle.CINEMA_WIDE))
                if (hindiWebSeries.isNotEmpty()) add(CatalogRow("trending_hindi_series", "Trending Hindi Web Series (Top 10)", hindiWebSeries, style = CatalogRowStyle.TOP_10_NUMBERED))
                if (netflixHits.isNotEmpty()) add(CatalogRow("ott_netflix", "Netflix • Hindi, South & English", netflixHits, showNewBadge = true))
                if (primeHits.isNotEmpty()) add(CatalogRow("ott_prime", "Amazon Prime Video • Hindi, South & English", primeHits, showNewBadge = true))
                if (hotstarHits.isNotEmpty()) add(CatalogRow("ott_hotstar", "Disney+ Hotstar • Hindi, South & English", hotstarHits))
                if (jioCinemaHits.isNotEmpty()) add(CatalogRow("ott_jiocinema", "JioCinema • Hindi, South & English", jioCinemaHits))
                if (sonyLivHits.isNotEmpty()) add(CatalogRow("ott_sonyliv", "SonyLIV • Hindi, South & English", sonyLivHits, showNewBadge = true))
                if (zee5Hits.isNotEmpty()) add(CatalogRow("ott_zee5", "ZEE5 • Hindi, South & English", zee5Hits, showNewBadge = true))
                if (mxPlayerHits.isNotEmpty()) add(CatalogRow("ott_mxplayer", "Amazon MX Player • Hindi, South & English", mxPlayerHits, showNewBadge = true))
                if (appleTvHits.isNotEmpty()) add(CatalogRow("ott_appletv", "Apple TV+ Originals", appleTvHits))
                if (maxHboHits.isNotEmpty()) add(CatalogRow("ott_max", "Max / HBO Originals", maxHboHits))
            }

            if (rows.isNotEmpty()) {
                val hero = (bollywoodLatest.take(3) + southLatest.take(2) + hollywoodLatest.take(2) + netflixHits.take(2))
                    .filter { it.backdropUrl != null && it.posterUrl != null }
                    .distinctBy { it.id }
                    .take(8)
                    .ifEmpty { rows.first().items.filter { it.posterUrl != null }.take(6) }

                return@coroutineScope HomeFeedData(
                    heroItems = hero,
                    rows = rows,
                    tmdbConfigured = true,
                    usingSourceFallback = false,
                    activeSourceCount = savedSources.size + (gist?.totalCount ?: 0)
                )
            }
        }

        // No dummy or source-fallback catalog rows when TMDB is unavailable
        val gist = gistDeferred.await()
        HomeFeedData(
            heroItems = emptyList(),
            rows = emptyList(),
            tmdbConfigured = tmdbReady,
            usingSourceFallback = false,
            activeSourceCount = savedSources.size + (gist?.totalCount ?: 0)
        )
    }

    /**
     * Loads Live TV channel categories from active Xtream IPTV accounts and Stalker Portals.
     */
    suspend fun loadLiveTvCategories(): List<LiveTvCategory> = coroutineScope {
        val prefs = settingsStore.currentPreferences()
        val savedSources = appDao.getEnabledSavedSources()
        val gist = if (prefs.gistEnabled) syncGistBundle(false) else null

        val xtreamList = buildList {
            savedSources.filter { it.engine == SourceEngine.XTREAM }.forEach {
                add(XtreamAccountConfig("s_${it.id}", it.label, it.url, it.username, it.password))
            }
            gist?.xtreamAccounts?.let { addAll(it) }
        }.distinctBy { "${it.baseUrl.lowercase()}|${it.username.lowercase()}" }.take(3)

        val stalkerList = buildList {
            savedSources.filter { it.engine == SourceEngine.STALKER }.forEach {
                add(StalkerPortalConfig("s_${it.id}", it.label, it.url, it.macAddress, it.deviceId, it.deviceId2, it.serialNumber))
            }
            gist?.stalkerPortals?.let { addAll(it) }
        }.distinctBy { "${it.portalUrl.lowercase()}|${it.macAddress}|${it.deviceId}" }.take(2)

        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<LiveTvCategory>>>()
        xtreamList.forEach { acc ->
            jobs.add(async {
                withTimeoutOrNull(14_000L) { xtreamClient.fetchLiveTvCategories(acc) }.orEmpty()
            })
        }
        stalkerList.forEach { portal ->
            jobs.add(async {
                withTimeoutOrNull(10_000L) { stalkerClient.fetchLiveTvCategories(portal) }.orEmpty()
            })
        }

        jobs.awaitAll().flatten().filter { it.channels.isNotEmpty() }
    }

    suspend fun resolveLiveChannelStreams(channel: LiveTvChannel): List<ResolvedStream> {
        if (channel.engine == SourceEngine.STALKER && channel.stalkerPortal != null && !channel.stalkerCmd.isNullOrBlank()) {
            val resolved = stalkerClient.resolveLiveChannel(channel.stalkerPortal, channel.stalkerCmd, channel.name)
            return listOfNotNull(resolved)
        }
        val list = mutableListOf<ResolvedStream>()
        if (channel.streamUrl.isNotBlank()) {
            list.add(
                ResolvedStream(
                    id = "${channel.id}_hls",
                    title = "${channel.name} (HLS)",
                    url = channel.streamUrl,
                    engine = channel.engine,
                    sourceName = "${channel.sourceName} • ${channel.categoryName}",
                    quality = "LIVE",
                    languageLabel = "Live TV",
                    categoryName = channel.categoryName,
                    isVerifiedReachable = true,
                    priorityScore = 1700,
                    headers = channel.headers
                )
            )
        }
        if (!channel.fallbackStreamUrl.isNullOrBlank() && channel.fallbackStreamUrl != channel.streamUrl) {
            list.add(
                ResolvedStream(
                    id = "${channel.id}_ts",
                    title = "${channel.name} (TS Backup)",
                    url = channel.fallbackStreamUrl,
                    engine = channel.engine,
                    sourceName = "${channel.sourceName} • ${channel.categoryName}",
                    quality = "LIVE",
                    languageLabel = "Live TV",
                    categoryName = channel.categoryName,
                    isVerifiedReachable = true,
                    priorityScore = 1600,
                    headers = channel.headers
                )
            )
        }
        return list
    }

    suspend fun searchCatalog(query: String, currentFeedItems: List<MediaItem>): List<MediaItem> = coroutineScope {
        val prefs = settingsStore.currentPreferences()
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@coroutineScope emptyList()
        val tmdbResults = if (TmdbConfig.isConfigured) tmdbClient.searchMulti(trimmed, prefs.filterDailySoaps) else emptyList()
        val localMatches = currentFeedItems.filter {
            it.title.contains(trimmed, true) || it.originalTitle.contains(trimmed, true)
        }
        (tmdbResults + localMatches).distinctBy { it.id }
    }

    suspend fun discoverByOtt(
        platform: OttPlatform,
        sortOption: SortOption,
        mediaTypeFilter: MediaType? = null
    ): List<MediaItem> {
        val prefs = settingsStore.currentPreferences()
        return tmdbClient.discoverByOttPlatform(
            providerId = platform.id,
            region = platform.region,
            sortOption = sortOption,
            filterSoaps = prefs.filterDailySoaps,
            mediaTypeFilter = mediaTypeFilter
        )
    }

    suspend fun discoverByGenre(genre: GenreCategory, sortOption: SortOption): List<MediaItem> {
        val prefs = settingsStore.currentPreferences()
        return tmdbClient.discoverByGenre(genre.id, genre.tvGenreId, sortOption, prefs.filterDailySoaps)
    }

    suspend fun fetchDetails(item: MediaItem): MediaDetails {
        if (item.mediaType == MediaType.SERIES && item.sourceTag == "XTREAM" &&
            !item.directXtreamUrl.isNullOrBlank() && !item.directXtreamUser.isNullOrBlank() &&
            !item.directXtreamPass.isNullOrBlank() && !item.directStreamId.isNullOrBlank()
        ) {
            val acc = XtreamAccountConfig(item.directSourceId ?: "direct_xtream", "Xtream IPTV", item.directXtreamUrl, item.directXtreamUser, item.directXtreamPass)
            val (seasons, episodesBySeason) = xtreamClient.fetchSeriesSeasonsAndEpisodes(acc, item.directStreamId)
            return MediaDetails(item = item, seasons = seasons, directEpisodesBySeason = episodesBySeason)
        }
        return tmdbClient.fetchDetails(item)
    }

    suspend fun fetchEpisodes(details: MediaDetails, seasonNumber: Int): List<EpisodeInfo> {
        details.directEpisodesBySeason[seasonNumber]?.let { return it }
        val tmdbId = details.item.tmdbId ?: return emptyList()
        return tmdbClient.fetchSeasonEpisodes(tmdbId, seasonNumber)
    }

    fun resolveStreamsProgressively(
        mediaItem: MediaItem,
        imdbId: String?,
        episode: EpisodeInfo?
    ): Flow<ProgressiveStreamEvent> = kotlinx.coroutines.flow.flow {
        val prefs = settingsStore.currentPreferences()
        val gist = if (prefs.gistEnabled) syncGistBundle(false) else null
        val savedSources = appDao.getEnabledSavedSources()

        var effectiveItem = mediaItem
        var resolvedImdb = imdbId?.takeIf { it.startsWith("tt") } ?: mediaItem.imdbId?.takeIf { it.startsWith("tt") }

        if (resolvedImdb == null && effectiveItem.tmdbId == null && TmdbConfig.isConfigured && effectiveItem.title.isNotBlank()) {
            val matchedTmdb = withTimeoutOrNull(2_500L) {
                runCatching {
                    val candidates = tmdbClient.searchMulti(effectiveItem.title, filterSoaps = false)
                    candidates
                        .filter { it.mediaType == effectiveItem.mediaType && it.tmdbId != null }
                        .map { cand ->
                            cand to StreamMatcher.scoreCandidate(
                                candidateRawName = cand.title,
                                candidateYear = cand.releaseYear,
                                targetTitle = effectiveItem.title,
                                targetOriginalTitle = effectiveItem.originalTitle,
                                targetYear = effectiveItem.releaseYear,
                                isSeries = effectiveItem.mediaType == MediaType.SERIES
                            )
                        }
                        .filter { it.second >= 85 }
                        .maxByOrNull { it.second }
                        ?.first
                }.getOrNull()
            }
            if (matchedTmdb != null) {
                effectiveItem = effectiveItem.copy(
                    tmdbId = matchedTmdb.tmdbId,
                    imdbId = matchedTmdb.imdbId ?: effectiveItem.imdbId,
                    originalTitle = effectiveItem.originalTitle.ifBlank { matchedTmdb.originalTitle },
                    originalLanguage = effectiveItem.originalLanguage.ifBlank { matchedTmdb.originalLanguage },
                    releaseYear = effectiveItem.releaseYear.ifBlank { matchedTmdb.releaseYear }
                )
                resolvedImdb = resolvedImdb ?: effectiveItem.imdbId?.takeIf { it.startsWith("tt") }
            }
        }

        val needsTmdbMetadata = (resolvedImdb == null || effectiveItem.originalLanguage.isBlank()) &&
            effectiveItem.tmdbId != null && TmdbConfig.isConfigured
        if (needsTmdbMetadata) {
            emit(ProgressiveStreamEvent(statusMessage = "Fetching TMDB / IMDb metadata…"))
            val details = tmdbClient.fetchDetails(effectiveItem)
            resolvedImdb = resolvedImdb ?: details.imdbId?.takeIf { it.startsWith("tt") }
            effectiveItem = effectiveItem.copy(
                imdbId = resolvedImdb ?: effectiveItem.imdbId,
                originalTitle = details.item.originalTitle.ifBlank { effectiveItem.originalTitle },
                originalLanguage = details.item.originalLanguage.ifBlank { effectiveItem.originalLanguage },
                releaseYear = effectiveItem.releaseYear.ifBlank { details.item.releaseYear }
            )
        }

        streamResolver.resolveStreamsProgressively(
            effectiveItem, resolvedImdb, episode, gist, savedSources, prefs.preferHindiAudio
        ).collect { emit(it) }
    }

    suspend fun toggleWatchlist(item: MediaItem): Boolean {
        return if (appDao.isInWatchlist(item.id)) {
            appDao.removeFromWatchlist(item.id)
            false
        } else {
            appDao.upsertWatchlist(WatchlistEntity.fromMediaItem(item))
            true
        }
    }

    suspend fun savePlaybackProgress(
        item: MediaItem,
        positionMs: Long,
        durationMs: Long,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String?
    ) {
        if (positionMs < 5_000L) return
        if (durationMs > 0 && positionMs >= durationMs - 20_000L) {
            appDao.removeContinueWatching(item.id)
            return
        }
        appDao.upsertContinueWatching(
            ContinueWatchingEntity(
                id = item.id, tmdbId = item.tmdbId, imdbId = item.imdbId, title = item.title,
                overview = item.overview, posterUrl = item.posterUrl, backdropUrl = item.backdropUrl,
                releaseYear = item.releaseYear, rating = item.rating, mediaType = item.mediaType.apiValue,
                sourceTag = item.sourceTag, directStreamUrl = item.directStreamUrl, directStreamId = item.directStreamId,
                directExtension = item.directExtension, directPortalUrl = item.directPortalUrl, directMac = item.directMac,
                directXtreamUrl = item.directXtreamUrl, directXtreamUser = item.directXtreamUser, directXtreamPass = item.directXtreamPass,
                positionMs = positionMs, durationMs = durationMs, seasonNumber = seasonNumber,
                episodeNumber = episodeNumber, episodeTitle = episodeTitle, updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun getSavedPositionMs(mediaId: String): Long = appDao.getContinueWatchingById(mediaId)?.positionMs ?: 0L
    suspend fun getContinueWatchingById(mediaId: String): ContinueWatchingItem? = appDao.getContinueWatchingById(mediaId)?.toContinueWatchingItem()
    suspend fun saveGistUrl(url: String): GistProviderBundle { settingsStore.saveGistUrl(url); cachedGistBundle = null; return syncGistBundle(true) }
    suspend fun resetGistUrl(): GistProviderBundle { settingsStore.resetGistUrl(); cachedGistBundle = null; return syncGistBundle(true) }
    suspend fun setGistEnabled(enabled: Boolean) { settingsStore.setGistEnabled(enabled); if (!enabled) cachedGistBundle = null }
    suspend fun setFilterDailySoaps(enabled: Boolean) { settingsStore.setFilterDailySoaps(enabled); tmdbClient.clearMemoryCache(); appDao.clearCatalogCache() }
    suspend fun setPreferHindiAudio(enabled: Boolean) { settingsStore.setPreferHindiAudio(enabled) }
    suspend fun setVideoDecoderMode(mode: VideoDecoderMode) { settingsStore.setVideoDecoderMode(mode) }
    suspend fun setHwTunnelingEnabled(enabled: Boolean) { settingsStore.setHwTunnelingEnabled(enabled) }
    suspend fun refreshStalkerStream(
        stream: ResolvedStream,
        forceReAuth: Boolean = false,
        useFullStbHeaders: Boolean = false
    ): ResolvedStream? {
        val meta = stream.stalkerMeta ?: return null
        val (freshUrl, freshHeaders) = stalkerClient.refreshPlayableStream(
            meta = meta,
            forceReAuth = forceReAuth,
            useFullStbHeaders = useFullStbHeaders
        ) ?: return null
        return stream.copy(
            url = freshUrl,
            headers = freshHeaders,
            isVerifiedReachable = true
        )
    }

    suspend fun saveIndividualSource(entity: SavedSourceEntity) {
        val normalized = when (entity.engine) {
            SourceEngine.XTREAM -> {
                val extracted = if (entity.username.isBlank() || entity.password.isBlank()) {
                    XtreamClient.extractCredentialsFromUrl(entity.url)
                } else null
                entity.copy(
                    url = extracted?.first ?: XtreamClient.normalizeBaseUrl(entity.url).ifBlank { entity.url.trim() },
                    username = entity.username.trim().ifBlank { extracted?.second.orEmpty() },
                    password = entity.password.trim().ifBlank { extracted?.third.orEmpty() }
                )
            }
            SourceEngine.STALKER -> entity.copy(
                url = StalkerClient.normalizePortalUrl(entity.url).ifBlank { entity.url.trim() },
                macAddress = StalkerClient.normalizeMacAddress(entity.macAddress),
                deviceId = entity.deviceId.trim(),
                deviceId2 = entity.deviceId2.trim(),
                serialNumber = entity.serialNumber.trim()
            )
            SourceEngine.STREMIO -> entity.copy(
                url = StremioClient.normalizeManifestUrl(entity.url).ifBlank { entity.url.trim() }
            )
            else -> entity
        }
        if (normalized.id == 0L) appDao.insertSavedSource(normalized) else appDao.updateSavedSource(normalized)
        xtreamClient.clearMemoryCache()
        stalkerClient.clearMemoryCache()
    }
    suspend fun setSourceEnabled(id: Long, enabled: Boolean) {
        appDao.setSourceEnabled(id, enabled)
        xtreamClient.clearMemoryCache()
        stalkerClient.clearMemoryCache()
    }
    suspend fun deleteSavedSource(id: Long) {
        appDao.deleteSavedSource(id)
        xtreamClient.clearMemoryCache()
        stalkerClient.clearMemoryCache()
    }
    fun trimTransientMemory() { tmdbClient.clearMemoryCache(); xtreamClient.clearMemoryCache(); stalkerClient.clearMemoryCache() }
    suspend fun clearCatalogCache() { cachedGistBundle = null; trimTransientMemory(); appDao.clearCatalogCache() }
}
