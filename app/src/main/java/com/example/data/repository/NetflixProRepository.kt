package com.example.data.repository

import com.example.data.local.AppDao
import com.example.data.local.AppPreferences
import com.example.data.local.ContinueWatchingEntity
import com.example.data.local.SavedSourceEntity
import com.example.data.local.SettingsDataStore
import com.example.data.local.VideoDecoderMode
import com.example.data.local.WatchlistEntity
import com.example.data.model.CatalogRow
import com.example.data.model.ContinueWatchingItem
import com.example.data.model.EpisodeInfo
import com.example.data.model.GenreCategory
import com.example.data.model.GistProviderBundle
import com.example.data.model.MediaDetails
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.OttPlatform
import com.example.data.model.ResolvedStream
import com.example.data.model.SortOption
import com.example.data.model.SourceEngine
import com.example.data.model.StalkerPortalConfig
import com.example.data.model.StremioAddonConfig
import com.example.data.model.XtreamAccountConfig
import com.example.data.remote.GistSourceClient
import com.example.data.remote.StalkerClient
import com.example.data.remote.StreamMatcher
import com.example.data.remote.StremioClient
import com.example.data.remote.TmdbClient
import com.example.data.remote.TmdbConfig
import com.example.data.remote.XtreamClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

data class HomeFeedData(
    val heroItems: List<MediaItem>,
    val previewItems: List<MediaItem>,
    val rows: List<CatalogRow>,
    val tmdbConfigured: Boolean,
    val usingSourceFallback: Boolean,
    val activeSourceCount: Int
)

class NetflixProRepository(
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

    val watchlistFlow: Flow<List<MediaItem>> = appDao.observeWatchlist().map { list ->
        list.map { it.toMediaItem() }
    }

    val continueWatchingFlow: Flow<List<ContinueWatchingItem>> = appDao.observeContinueWatching().map { list ->
        list.map { it.toContinueWatchingItem() }
    }

    val savedSourcesFlow: Flow<List<SavedSourceEntity>> = appDao.observeSavedSources()

    suspend fun syncGistBundle(forceRefresh: Boolean = false): GistProviderBundle {
        val prefs = settingsStore.currentPreferences()
        if (!prefs.gistEnabled) {
            return GistProviderBundle(gistUrl = prefs.gistUrl, error = "Gist source disabled")
        }
        val existing = cachedGistBundle
        if (!forceRefresh && existing != null && existing.gistUrl == prefs.gistUrl && existing.error == null) {
            return existing
        }
        val fetched = gistClient.fetchBundle(prefs.gistUrl)
        if (fetched.error == null || existing == null) {
            cachedGistBundle = fetched
        }
        return fetched
    }

    suspend fun loadHomeFeed(): HomeFeedData = coroutineScope {
        val prefs = settingsStore.currentPreferences()
        val savedSources = appDao.getEnabledSavedSources()
        val gistDeferred = async {
            if (prefs.gistEnabled) syncGistBundle(forceRefresh = false) else null
        }

        val tmdbReady = TmdbConfig.isConfigured
        if (tmdbReady) {
            val bollywoodLatestJob = async { tmdbClient.fetchBollywoodLatestMovies() }
            val southLatestJob = async { tmdbClient.fetchSouthLatestMovies() }
            val hollywoodLatestJob = async { tmdbClient.fetchHollywoodLatestMovies() }
            val actionAdventureJob = async { tmdbClient.fetchActionAdventureMix() }
            val thrillerSuspenseJob = async { tmdbClient.fetchThrillerSuspenseMix() }
            val crimeMysteryJob = async { tmdbClient.fetchCrimeMysteryMix(prefs.filterDailySoaps) }
            val netflixJob = async {
                tmdbClient.discoverByOttPlatform(8, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val primeJob = async {
                tmdbClient.discoverByOttPlatform(119, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val hindiWebSeriesJob = async { tmdbClient.fetchTrendingHindiWebSeries(prefs.filterDailySoaps) }
            val hotstarJob = async {
                tmdbClient.discoverByOttPlatform(122, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val jioCinemaJob = async {
                tmdbClient.discoverByOttPlatform(220, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val sonyLivJob = async {
                tmdbClient.discoverByOttPlatform(237, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val zee5Job = async {
                tmdbClient.discoverByOttPlatform(232, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val mxPlayerJob = async {
                tmdbClient.discoverByOttPlatform(515, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val appleTvJob = async {
                tmdbClient.discoverByOttPlatform(350, "IN", SortOption.POPULAR, prefs.filterDailySoaps)
            }
            val maxHboJob = async {
                tmdbClient.discoverByOttPlatform(1899, "US", SortOption.POPULAR, prefs.filterDailySoaps)
            }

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
                if (bollywoodLatest.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "bollywood_latest",
                            title = "Bollywood Latest Movies",
                            items = bollywoodLatest,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "FRESH IN CINEMAS & OTT",
                            showNewBadge = true
                        )
                    )
                }
                if (southLatest.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "south_latest",
                            title = "South Latest Movies (Hindi Dubbed)",
                            items = southLatest,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "PAN-INDIA BLOCKBUSTERS",
                            showNewBadge = true
                        )
                    )
                }
                if (hollywoodLatest.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "hollywood_latest",
                            title = "English / Hollywood Latest Movies",
                            items = hollywoodLatest,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "GLOBAL PREMIERES",
                            showNewBadge = true
                        )
                    )
                }
                if (actionAdventure.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "action_adventure_mix",
                            title = "Action & Adventure (Bollywood • South • English)",
                            items = actionAdventure,
                            style = com.example.data.model.CatalogRowStyle.CINEMA_WIDE,
                            eyebrow = "HIGH-OCTANE COLLECTION"
                        )
                    )
                }
                if (thrillerSuspense.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "thriller_suspense_mix",
                            title = "Thriller & Suspense (Bollywood • South • English)",
                            items = thrillerSuspense,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "EDGE OF YOUR SEAT"
                        )
                    )
                }
                if (crimeMystery.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "crime_mystery_mix",
                            title = "Crime & Mystery Suspense (Latest Mix)",
                            items = crimeMystery,
                            style = com.example.data.model.CatalogRowStyle.CINEMA_WIDE,
                            eyebrow = "DARK & GRIPPING"
                        )
                    )
                }
                if (netflixHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_netflix",
                            title = "Netflix • Hindi, South & English",
                            items = netflixHits,
                            style = com.example.data.model.CatalogRowStyle.SPOTLIGHT_TALL,
                            eyebrow = "NETFLIX ORIGINALS & HITS",
                            showNewBadge = true
                        )
                    )
                }
                if (primeHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_prime",
                            title = "Amazon Prime Video • Hindi, South & English",
                            items = primeHits,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "PRIME ORIGINALS & MOVIES",
                            showNewBadge = true
                        )
                    )
                }
                if (hindiWebSeries.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "trending_hindi_series",
                            title = "Trending Hindi Web Series (Top 10)",
                            items = hindiWebSeries,
                            style = com.example.data.model.CatalogRowStyle.TOP_10_NUMBERED,
                            eyebrow = "TOP 10 OTT WEB SERIES IN INDIA"
                        )
                    )
                }
                if (hotstarHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_hotstar",
                            title = "Disney+ Hotstar • Hindi, South & English",
                            items = hotstarHits,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "HOTSTAR SPECIALS & MOVIES"
                        )
                    )
                }
                if (jioCinemaHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_jiocinema",
                            title = "JioCinema • Hindi, South & English",
                            items = jioCinemaHits,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "JIOCINEMA EXCLUSIVE"
                        )
                    )
                }
                if (sonyLivHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_sonyliv",
                            title = "SonyLIV • Hindi, South & English",
                            items = sonyLivHits,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "SONYLIV ORIGINALS & MOVIES",
                            showNewBadge = true
                        )
                    )
                }
                if (zee5Hits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_zee5",
                            title = "ZEE5 • Hindi, South & English",
                            items = zee5Hits,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "ZEE5 ORIGINALS & MOVIES",
                            showNewBadge = true
                        )
                    )
                }
                if (mxPlayerHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_mxplayer",
                            title = "Amazon MX Player • Hindi, South & English",
                            items = mxPlayerHits,
                            style = com.example.data.model.CatalogRowStyle.STANDARD_POSTER,
                            eyebrow = "MX PLAYER ORIGINALS & MOVIES",
                            showNewBadge = true
                        )
                    )
                }
                if (appleTvHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_appletv",
                            title = "Apple TV+ Originals",
                            items = appleTvHits,
                            style = com.example.data.model.CatalogRowStyle.CINEMA_WIDE,
                            eyebrow = "PRESTIGE CINEMA"
                        )
                    )
                }
                if (maxHboHits.isNotEmpty()) {
                    add(
                        CatalogRow(
                            id = "ott_max",
                            title = "Max / HBO Originals",
                            items = maxHboHits,
                            style = com.example.data.model.CatalogRowStyle.SPOTLIGHT_TALL,
                            eyebrow = "HBO SIGNATURE SERIES"
                        )
                    )
                }
            }

            if (rows.isNotEmpty()) {
                val hero = (bollywoodLatest.take(3) + southLatest.take(2) + hollywoodLatest.take(2) + netflixHits.take(2))
                    .filter { it.backdropUrl != null && it.posterUrl != null }
                    .distinctBy { it.id }
                    .take(7)
                    .ifEmpty { rows.first().items.filter { it.posterUrl != null }.take(6) }

                val previews = (bollywoodLatest.take(4) + southLatest.take(4) + hindiWebSeries.take(4) + hollywoodLatest.take(4))
                    .filter { it.posterUrl != null }
                    .distinctBy { it.id }
                    .take(12)

                return@coroutineScope HomeFeedData(
                    heroItems = hero,
                    previewItems = previews,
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
            previewItems = emptyList(),
            rows = emptyList(),
            tmdbConfigured = tmdbReady,
            usingSourceFallback = false,
            activeSourceCount = savedSources.size + (gist?.totalCount ?: 0)
        )
    }

    suspend fun searchCatalog(query: String, currentFeedItems: List<MediaItem>): List<MediaItem> = coroutineScope {
        val prefs = settingsStore.currentPreferences()
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@coroutineScope emptyList()

        val tmdbResults = if (TmdbConfig.isConfigured) {
            tmdbClient.searchMulti(trimmed, prefs.filterDailySoaps)
        } else {
            emptyList()
        }

        val localMatches = currentFeedItems.filter {
            it.title.contains(trimmed, ignoreCase = true) ||
                it.originalTitle.contains(trimmed, ignoreCase = true)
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
        return tmdbClient.discoverByGenre(
            movieGenreId = genre.id,
            tvGenreId = genre.tvGenreId,
            sortOption = sortOption,
            filterSoaps = prefs.filterDailySoaps
        )
    }

    suspend fun fetchDetails(item: MediaItem): MediaDetails {
        // Handle direct Xtream series cleanly even without TMDB
        if (item.mediaType == MediaType.SERIES &&
            item.sourceTag == "XTREAM" &&
            !item.directXtreamUrl.isNullOrBlank() &&
            !item.directXtreamUser.isNullOrBlank() &&
            !item.directXtreamPass.isNullOrBlank() &&
            !item.directStreamId.isNullOrBlank()
        ) {
            val acc = XtreamAccountConfig(
                id = item.directSourceId ?: "direct_xtream",
                name = "Xtream IPTV",
                baseUrl = item.directXtreamUrl,
                username = item.directXtreamUser,
                password = item.directXtreamPass
            )
            val (seasons, episodesBySeason) = xtreamClient.fetchSeriesSeasonsAndEpisodes(acc, item.directStreamId)
            return MediaDetails(
                item = item,
                seasons = seasons,
                directEpisodesBySeason = episodesBySeason
            )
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
        val gist = if (prefs.gistEnabled) syncGistBundle(forceRefresh = false) else null
        val savedSources = appDao.getEnabledSavedSources()

        var effectiveItem = mediaItem
        var resolvedImdb = imdbId?.takeIf { it.startsWith("tt") }
            ?: mediaItem.imdbId?.takeIf { it.startsWith("tt") }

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
                                targetYear = effectiveItem.releaseYear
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
            effectiveItem.tmdbId != null &&
            TmdbConfig.isConfigured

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
            mediaItem = effectiveItem,
            imdbId = resolvedImdb,
            episode = episode,
            gistBundle = gist,
            savedSources = savedSources,
            preferHindi = prefs.preferHindiAudio
        ).collect { event ->
            emit(event)
        }
    }

    suspend fun resolveStreamsForPlayback(
        mediaItem: MediaItem,
        imdbId: String?,
        episode: EpisodeInfo?,
        onStatusUpdate: (String) -> Unit
    ): List<ResolvedStream> {
        val prefs = settingsStore.currentPreferences()
        val gist = if (prefs.gistEnabled) syncGistBundle(forceRefresh = false) else null
        val savedSources = appDao.getEnabledSavedSources()

        val resolvedImdb = imdbId?.takeIf { it.startsWith("tt") }
            ?: mediaItem.imdbId?.takeIf { it.startsWith("tt") }
            ?: if (mediaItem.tmdbId != null && TmdbConfig.isConfigured) {
                onStatusUpdate("Fetching metadata & IMDb ID…")
                tmdbClient.fetchDetails(mediaItem).imdbId
            } else {
                null
            }

        return streamResolver.resolveAllStreams(
            mediaItem = mediaItem,
            imdbId = resolvedImdb,
            episode = episode,
            gistBundle = gist,
            savedSources = savedSources,
            preferHindi = prefs.preferHindiAudio,
            onStatusUpdate = onStatusUpdate
        )
    }

    // Watchlist operations
    suspend fun toggleWatchlist(item: MediaItem): Boolean {
        val exists = appDao.isInWatchlist(item.id)
        if (exists) {
            appDao.removeFromWatchlist(item.id)
            return false
        } else {
            appDao.upsertWatchlist(WatchlistEntity.fromMediaItem(item))
            return true
        }
    }

    // Continue Watching operations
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
                id = item.id,
                tmdbId = item.tmdbId,
                imdbId = item.imdbId,
                title = item.title,
                overview = item.overview,
                posterUrl = item.posterUrl,
                backdropUrl = item.backdropUrl,
                releaseYear = item.releaseYear,
                rating = item.rating,
                mediaType = item.mediaType.apiValue,
                sourceTag = item.sourceTag,
                directStreamUrl = item.directStreamUrl,
                directStreamId = item.directStreamId,
                directExtension = item.directExtension,
                directPortalUrl = item.directPortalUrl,
                directMac = item.directMac,
                directXtreamUrl = item.directXtreamUrl,
                directXtreamUser = item.directXtreamUser,
                directXtreamPass = item.directXtreamPass,
                positionMs = positionMs,
                durationMs = durationMs,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                episodeTitle = episodeTitle,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun getSavedPositionMs(mediaId: String): Long =
        appDao.getContinueWatchingById(mediaId)?.positionMs ?: 0L

    suspend fun removeContinueWatching(mediaId: String) =
        appDao.removeContinueWatching(mediaId)

    // Settings & Individual Sources operations
    suspend fun saveGistUrl(url: String): GistProviderBundle {
        settingsStore.saveGistUrl(url)
        cachedGistBundle = null
        return syncGistBundle(forceRefresh = true)
    }

    suspend fun resetGistUrl(): GistProviderBundle {
        settingsStore.resetGistUrl()
        cachedGistBundle = null
        return syncGistBundle(forceRefresh = true)
    }

    suspend fun setGistEnabled(enabled: Boolean) {
        settingsStore.setGistEnabled(enabled)
        if (!enabled) cachedGistBundle = null
    }

    suspend fun setFilterDailySoaps(enabled: Boolean) {
        settingsStore.setFilterDailySoaps(enabled)
        tmdbClient.clearMemoryCache()
        appDao.clearCatalogCache()
    }

    suspend fun setPreferHindiAudio(enabled: Boolean) {
        settingsStore.setPreferHindiAudio(enabled)
    }

    suspend fun setVideoDecoderMode(mode: VideoDecoderMode) {
        settingsStore.setVideoDecoderMode(mode)
    }

    suspend fun setHwTunnelingEnabled(enabled: Boolean) {
        settingsStore.setHwTunnelingEnabled(enabled)
    }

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
            SourceEngine.STALKER -> entity.copy(
                url = StalkerClient.normalizePortalUrl(entity.url).ifBlank { entity.url.trim() },
                macAddress = StalkerClient.normalizeMacAddress(entity.macAddress),
                deviceId = entity.deviceId.trim(),
                deviceId2 = entity.deviceId2.trim(),
                serialNumber = entity.serialNumber.trim()
            )
            SourceEngine.XTREAM -> entity.copy(
                url = XtreamClient.normalizeBaseUrl(entity.url).ifBlank { entity.url.trim() },
                username = entity.username.trim(),
                password = entity.password.trim()
            )
            SourceEngine.STREMIO -> entity.copy(
                url = StremioClient.normalizeManifestUrl(entity.url).ifBlank { entity.url.trim() }
            )
            else -> entity
        }
        if (normalized.id == 0L) {
            appDao.insertSavedSource(normalized)
        } else {
            appDao.updateSavedSource(normalized)
        }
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

    fun trimTransientMemory() {
        tmdbClient.clearMemoryCache()
        xtreamClient.clearMemoryCache()
        stalkerClient.clearMemoryCache()
    }

    suspend fun clearCatalogCache() {
        cachedGistBundle = null
        trimTransientMemory()
        appDao.clearCatalogCache()
    }
}
