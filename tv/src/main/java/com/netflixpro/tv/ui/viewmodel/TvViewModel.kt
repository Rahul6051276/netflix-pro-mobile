package com.netflixpro.tv.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.netflixpro.tv.NetflixProTvApplication
import com.netflixpro.tv.data.local.AppDatabase
import com.netflixpro.tv.data.local.AppPreferences
import com.netflixpro.tv.data.local.SavedSourceEntity
import com.netflixpro.tv.data.local.SettingsDataStore
import com.netflixpro.tv.data.local.VideoDecoderMode
import com.netflixpro.tv.data.model.CatalogRow
import com.netflixpro.tv.data.model.CatalogTaxonomy
import com.netflixpro.tv.data.model.ContinueWatchingItem
import com.netflixpro.tv.data.model.EpisodeInfo
import com.netflixpro.tv.data.model.GistProviderBundle
import com.netflixpro.tv.data.model.LiveTvCategory
import com.netflixpro.tv.data.model.LiveTvChannel
import com.netflixpro.tv.data.model.MediaDetails
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.data.model.PlaybackSession
import com.netflixpro.tv.data.model.SortOption
import com.netflixpro.tv.data.remote.GistSourceClient
import com.netflixpro.tv.data.remote.StalkerClient
import com.netflixpro.tv.data.remote.StremioClient
import com.netflixpro.tv.data.remote.TmdbClient
import com.netflixpro.tv.data.remote.XtreamClient
import com.netflixpro.tv.data.repository.NetflixProTvRepository
import com.netflixpro.tv.data.repository.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TvNavSection(val label: String) {
    HOME("Home"),
    MOVIES("Movies"),
    SERIES("Series"),
    LIVE_TV("Live TV"),
    SEARCH("Search"),
    SETTINGS("Settings")
}

data class TvCatalogFilter(
    val id: String,
    val label: String,
    val ottPlatformId: Int? = null,
    val genreId: Int? = null
)

data class TvUiState(
    val activeSection: TvNavSection = TvNavSection.HOME,
    val isLoadingHome: Boolean = true,
    val heroItems: List<MediaItem> = emptyList(),
    val spotlightItem: MediaItem? = null,
    val homeRows: List<CatalogRow> = emptyList(),
    val continueWatching: List<ContinueWatchingItem> = emptyList(),
    val watchlist: List<MediaItem> = emptyList(),
    val tmdbConfigured: Boolean = true,
    val usingSourceFallback: Boolean = false,
    val activeSourceCount: Int = 0,

    // Movies & Series browse
    val selectedMovieFilterId: String = "bollywood",
    val movieGridItems: List<MediaItem> = emptyList(),
    val isLoadingMovies: Boolean = false,
    val selectedSeriesFilterId: String = "hindi_series",
    val seriesGridItems: List<MediaItem> = emptyList(),
    val isLoadingSeries: Boolean = false,

    // Live TV
    val liveCategories: List<LiveTvCategory> = emptyList(),
    val selectedLiveCategoryId: String = "all",
    val isLoadingLiveTv: Boolean = false,
    val liveTvMessage: String? = null,

    // Search
    val searchQuery: String = "",
    val searchResults: List<MediaItem> = emptyList(),
    val isSearching: Boolean = false,

    // Details
    val selectedDetails: MediaDetails? = null,
    val isLoadingDetails: Boolean = false,
    val selectedSeasonNumber: Int = 1,
    val seasonEpisodes: List<EpisodeInfo> = emptyList(),
    val isLoadingEpisodes: Boolean = false,

    // Playback
    val playbackSession: PlaybackSession? = null,

    // Settings & Sources
    val preferences: AppPreferences = AppPreferences(),
    val gistBundle: GistProviderBundle? = null,
    val isSyncingGist: Boolean = false,
    val savedSources: List<SavedSourceEntity> = emptyList(),
    val storageSummary: String = "",
    val toastMessage: String? = null
)

class TvViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val settingsStore = SettingsDataStore(application)
    private val tmdbClient = TmdbClient(database.appDao())
    private val gistClient = GistSourceClient()
    private val xtreamClient = XtreamClient()
    private val stalkerClient = StalkerClient()
    private val stremioClient = StremioClient()
    private val streamResolver = StreamResolver(xtreamClient, stalkerClient, stremioClient)

    private val repository = NetflixProTvRepository(
        appDao = database.appDao(),
        settingsStore = settingsStore,
        tmdbClient = tmdbClient,
        gistClient = gistClient,
        xtreamClient = xtreamClient,
        stalkerClient = stalkerClient,
        stremioClient = stremioClient,
        streamResolver = streamResolver
    )

    private val _uiState = MutableStateFlow(TvUiState())
    val uiState: StateFlow<TvUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var detailsJob: Job? = null
    private var resolveJob: Job? = null
    private var liveTvJob: Job? = null

    private val memoryTrimListener: () -> Unit = {
        repository.trimTransientMemory()
    }

    val movieFilters = listOf(
        TvCatalogFilter("bollywood", "Bollywood Latest"),
        TvCatalogFilter("south", "South Hindi Dubbed"),
        TvCatalogFilter("hollywood", "Hollywood Latest"),
        TvCatalogFilter("netflix", "Netflix", ottPlatformId = 8),
        TvCatalogFilter("prime", "Prime Video", ottPlatformId = 119),
        TvCatalogFilter("hotstar", "Hotstar", ottPlatformId = 122),
        TvCatalogFilter("jiocinema", "JioCinema", ottPlatformId = 220),
        TvCatalogFilter("sonyliv", "SonyLIV", ottPlatformId = 237),
        TvCatalogFilter("zee5", "ZEE5", ottPlatformId = 232),
        TvCatalogFilter("mxplayer", "MX Player", ottPlatformId = 515),
        TvCatalogFilter("action", "Action", genreId = 28),
        TvCatalogFilter("thriller", "Thriller", genreId = 53),
        TvCatalogFilter("crime", "Crime", genreId = 80),
        TvCatalogFilter("comedy", "Comedy", genreId = 35),
        TvCatalogFilter("scifi", "Sci-Fi", genreId = 878)
    )

    val seriesFilters = listOf(
        TvCatalogFilter("hindi_series", "Hindi Web Series"),
        TvCatalogFilter("netflix", "Netflix", ottPlatformId = 8),
        TvCatalogFilter("prime", "Prime Video", ottPlatformId = 119),
        TvCatalogFilter("hotstar", "Disney+ Hotstar", ottPlatformId = 122),
        TvCatalogFilter("jiocinema", "JioCinema", ottPlatformId = 220),
        TvCatalogFilter("sonyliv", "SonyLIV", ottPlatformId = 237),
        TvCatalogFilter("zee5", "ZEE5", ottPlatformId = 232),
        TvCatalogFilter("mxplayer", "MX Player", ottPlatformId = 515),
        TvCatalogFilter("appletv", "Apple TV+", ottPlatformId = 350),
        TvCatalogFilter("max", "Max / HBO", ottPlatformId = 1899),
        TvCatalogFilter("crime", "Crime & Mystery", genreId = 80),
        TvCatalogFilter("thriller", "Thriller", genreId = 53)
    )

    init {
        NetflixProTvApplication.registerMemoryTrimListener(memoryTrimListener)
        observeLocalFlows()
        loadHomeFeed()
        syncGist(forceRefresh = false)
    }

    override fun onCleared() {
        resolveJob?.cancel()
        detailsJob?.cancel()
        searchJob?.cancel()
        liveTvJob?.cancel()
        NetflixProTvApplication.unregisterMemoryTrimListener(memoryTrimListener)
        repository.trimTransientMemory()
        super.onCleared()
    }

    private fun observeLocalFlows() {
        viewModelScope.launch {
            repository.preferencesFlow.collect { prefs ->
                _uiState.update { it.copy(preferences = prefs) }
            }
        }
        viewModelScope.launch {
            repository.watchlistFlow.collect { list ->
                _uiState.update { it.copy(watchlist = list) }
            }
        }
        viewModelScope.launch {
            repository.continueWatchingFlow.collect { list ->
                _uiState.update { it.copy(continueWatching = list) }
            }
        }
        viewModelScope.launch {
            repository.savedSourcesFlow.collect { sources ->
                _uiState.update { state ->
                    val gistCount = state.gistBundle?.totalCount ?: 0
                    state.copy(
                        savedSources = sources,
                        activeSourceCount = sources.count { it.isEnabled } + gistCount
                    )
                }
            }
        }
    }

    fun selectSection(section: TvNavSection) {
        _uiState.update { it.copy(activeSection = section) }
        when (section) {
            TvNavSection.MOVIES -> if (_uiState.value.movieGridItems.isEmpty()) selectMovieFilter(_uiState.value.selectedMovieFilterId)
            TvNavSection.SERIES -> if (_uiState.value.seriesGridItems.isEmpty()) selectSeriesFilter(_uiState.value.selectedSeriesFilterId)
            TvNavSection.LIVE_TV -> if (_uiState.value.liveCategories.isEmpty() && !_uiState.value.isLoadingLiveTv) loadLiveTv(false)
            TvNavSection.SETTINGS -> refreshStorageSummary()
            else -> Unit
        }
    }

    fun refreshStorageSummary() {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = (getApplication<Application>() as? NetflixProTvApplication)
                ?.measureInternalStorageSummary()
                .orEmpty()
            _uiState.update { it.copy(storageSummary = summary) }
        }
    }

    fun updateSpotlight(item: MediaItem) {
        if (_uiState.value.spotlightItem?.id != item.id) {
            _uiState.update { it.copy(spotlightItem = item) }
        }
    }

    fun loadHomeFeed() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingHome = true) }
            val feed = runCatching { repository.loadHomeFeed() }.getOrNull()
            if (feed != null) {
                _uiState.update { state ->
                    state.copy(
                        isLoadingHome = false,
                        heroItems = feed.heroItems,
                        spotlightItem = state.spotlightItem ?: feed.heroItems.firstOrNull() ?: feed.rows.firstOrNull()?.items?.firstOrNull(),
                        homeRows = feed.rows,
                        tmdbConfigured = feed.tmdbConfigured,
                        usingSourceFallback = feed.usingSourceFallback,
                        activeSourceCount = feed.activeSourceCount
                    )
                }
            } else {
                _uiState.update { it.copy(isLoadingHome = false) }
            }
        }
    }

    fun selectMovieFilter(filterId: String) {
        _uiState.update { it.copy(selectedMovieFilterId = filterId, isLoadingMovies = true) }
        val filter = movieFilters.firstOrNull { it.id == filterId } ?: movieFilters.first()
        viewModelScope.launch(Dispatchers.IO) {
            val items = when {
                filter.id == "bollywood" -> _uiState.value.homeRows.firstOrNull { it.id == "bollywood_latest" }?.items
                    ?: tmdbClient.fetchBollywoodLatestMovies()
                filter.id == "south" -> _uiState.value.homeRows.firstOrNull { it.id == "south_latest" }?.items
                    ?: tmdbClient.fetchSouthLatestMovies()
                filter.id == "hollywood" -> _uiState.value.homeRows.firstOrNull { it.id == "hollywood_latest" }?.items
                    ?: tmdbClient.fetchHollywoodLatestMovies()
                filter.ottPlatformId != null -> {
                    val platform = CatalogTaxonomy.ottPlatforms.firstOrNull { it.id == filter.ottPlatformId }
                    if (platform != null) repository.discoverByOtt(platform, SortOption.POPULAR, MediaType.MOVIE)
                        .filter { it.mediaType == MediaType.MOVIE }
                    else emptyList()
                }
                filter.genreId != null -> {
                    val genre = CatalogTaxonomy.genres.firstOrNull { it.id == filter.genreId }
                    if (genre != null) repository.discoverByGenre(genre, SortOption.POPULAR)
                        .filter { it.mediaType == MediaType.MOVIE }
                    else emptyList()
                }
                else -> emptyList()
            }
            _uiState.update { it.copy(movieGridItems = items.distinctBy { m -> m.id }, isLoadingMovies = false) }
        }
    }

    fun selectSeriesFilter(filterId: String) {
        _uiState.update { it.copy(selectedSeriesFilterId = filterId, isLoadingSeries = true) }
        val filter = seriesFilters.firstOrNull { it.id == filterId } ?: seriesFilters.first()
        viewModelScope.launch(Dispatchers.IO) {
            val items = when {
                filter.id == "hindi_series" -> _uiState.value.homeRows.firstOrNull { it.id == "trending_hindi_series" }?.items
                    ?: tmdbClient.fetchTrendingHindiWebSeries(_uiState.value.preferences.filterDailySoaps)
                filter.ottPlatformId != null -> {
                    val platform = CatalogTaxonomy.ottPlatforms.firstOrNull { it.id == filter.ottPlatformId }
                    if (platform != null) repository.discoverByOtt(platform, SortOption.POPULAR, MediaType.SERIES)
                        .filter { it.mediaType == MediaType.SERIES }
                    else emptyList()
                }
                filter.genreId != null -> {
                    val genre = CatalogTaxonomy.genres.firstOrNull { it.id == filter.genreId }
                    if (genre != null) repository.discoverByGenre(genre, SortOption.POPULAR)
                        .filter { it.mediaType == MediaType.SERIES }
                    else emptyList()
                }
                else -> emptyList()
            }
            _uiState.update { it.copy(seriesGridItems = items.distinctBy { s -> s.id }, isLoadingSeries = false) }
        }
    }

    fun loadLiveTv(forceRefresh: Boolean = false) {
        liveTvJob?.cancel()
        liveTvJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingLiveTv = true, liveTvMessage = "Loading Live TV channels from active Xtream & Stalker sources…") }
            if (forceRefresh) {
                repository.syncGistBundle(forceRefresh = true)
            }
            val categories = runCatching { repository.loadLiveTvCategories() }.getOrDefault(emptyList())
            val msg = if (categories.isEmpty()) {
                "No Live TV channels found. Add an active Xtream IPTV or Stalker Portal in Settings or Sync Gist."
            } else null
            _uiState.update { state ->
                state.copy(
                    liveCategories = categories,
                    selectedLiveCategoryId = "all",
                    isLoadingLiveTv = false,
                    liveTvMessage = msg
                )
            }
        }
    }

    fun selectLiveCategory(categoryId: String) {
        _uiState.update { it.copy(selectedLiveCategoryId = categoryId) }
    }

    fun playLiveChannel(channel: LiveTvChannel) {
        resolveJob?.cancel()
        val liveMediaItem = MediaItem(
            id = channel.id,
            title = channel.name,
            overview = "${channel.categoryName} • ${channel.sourceName}",
            posterUrl = channel.logoUrl,
            backdropUrl = channel.logoUrl,
            mediaType = MediaType.MOVIE,
            sourceTag = channel.engine.badge
        )
        _uiState.update {
            it.copy(
                playbackSession = PlaybackSession(
                    mediaItem = liveMediaItem,
                    isResolvingMore = true,
                    resolutionStatus = "Connecting to ${channel.name} (${channel.engine.badge})…",
                    isLiveStream = true
                )
            )
        }
        resolveJob = viewModelScope.launch(Dispatchers.IO) {
            val streams = runCatching { repository.resolveLiveChannelStreams(channel) }.getOrDefault(emptyList())
            _uiState.update { state ->
                val current = state.playbackSession ?: return@update state
                if (streams.isEmpty()) {
                    state.copy(
                        playbackSession = current.copy(
                            isResolvingMore = false,
                            resolutionError = "Unable to resolve live stream URL for ${channel.name}."
                        )
                    )
                } else {
                    state.copy(
                        playbackSession = current.copy(
                            streams = streams,
                            activeStreamIndex = 0,
                            isResolvingMore = false,
                            resolutionStatus = "Live • ${streams.first().sourceName}",
                            resolutionError = null
                        )
                    )
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(300)
            _uiState.update { it.copy(isSearching = true) }
            val currentItems = _uiState.value.homeRows.flatMap { it.items }
            val results = runCatching { repository.searchCatalog(query, currentItems) }.getOrDefault(emptyList())
            _uiState.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    fun openDetails(item: MediaItem) {
        detailsJob?.cancel()
        _uiState.update {
            it.copy(
                selectedDetails = MediaDetails(item = item),
                isLoadingDetails = true,
                selectedSeasonNumber = 1,
                seasonEpisodes = emptyList(),
                isLoadingEpisodes = item.mediaType == MediaType.SERIES
            )
        }
        detailsJob = viewModelScope.launch(Dispatchers.IO) {
            val details = runCatching { repository.fetchDetails(item) }.getOrDefault(MediaDetails(item = item))
            val firstSeason = details.seasons.firstOrNull()?.seasonNumber ?: 1
            _uiState.update {
                it.copy(
                    selectedDetails = details,
                    isLoadingDetails = false,
                    selectedSeasonNumber = firstSeason
                )
            }
            if (details.item.mediaType == MediaType.SERIES) {
                loadSeasonEpisodes(details, firstSeason)
            }
        }
    }

    fun selectSeason(seasonNumber: Int) {
        val details = _uiState.value.selectedDetails ?: return
        _uiState.update { it.copy(selectedSeasonNumber = seasonNumber, isLoadingEpisodes = true) }
        viewModelScope.launch(Dispatchers.IO) {
            loadSeasonEpisodes(details, seasonNumber)
        }
    }

    private suspend fun loadSeasonEpisodes(details: MediaDetails, seasonNumber: Int) {
        val eps = runCatching { repository.fetchEpisodes(details, seasonNumber) }.getOrDefault(emptyList())
        _uiState.update { it.copy(seasonEpisodes = eps, isLoadingEpisodes = false) }
    }

    fun closeDetails() {
        detailsJob?.cancel()
        _uiState.update { it.copy(selectedDetails = null, seasonEpisodes = emptyList()) }
    }

    fun toggleWatchlist(item: MediaItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val added = repository.toggleWatchlist(item)
            showToast(if (added) "Added '${item.title}' to My List" else "Removed '${item.title}' from My List")
        }
    }

    fun startPlayback(
        item: MediaItem,
        episode: EpisodeInfo? = null,
        seasonEpisodes: List<EpisodeInfo> = _uiState.value.seasonEpisodes,
        imdbIdOverride: String? = _uiState.value.selectedDetails?.takeIf { it.item.id == item.id }?.imdbId ?: item.imdbId
    ) {
        resolveJob?.cancel()
        val sessionId = java.util.UUID.randomUUID().toString()
        val initialSeason = episode?.seasonNumber ?: if (item.mediaType == MediaType.SERIES) 1 else null
        val initialEpisode = episode?.episodeNumber ?: if (item.mediaType == MediaType.SERIES) 1 else null
        val initialSession = PlaybackSession(
            sessionId = sessionId,
            mediaItem = item,
            streams = emptyList(),
            activeStreamIndex = 0,
            seasonNumber = initialSeason,
            episodeNumber = initialEpisode,
            episodeTitle = episode?.title,
            seasonEpisodes = seasonEpisodes,
            startPositionMs = 0L,
            isResolvingMore = true,
            resolutionStatus = if (item.mediaType == MediaType.SERIES && episode == null) {
                "Loading Season & Episode info…"
            } else {
                "Scanning Xtream, Stalker & Stremio sources…"
            },
            isLiveStream = false
        )
        _uiState.update { it.copy(playbackSession = initialSession) }

        resolveJob = viewModelScope.launch(Dispatchers.IO) {
            val savedCw = repository.getContinueWatchingById(item.id)
            var effectiveEpisode = episode
            var effectiveSeasonEpisodes = seasonEpisodes
            var effectiveImdb = imdbIdOverride

            if (item.mediaType == MediaType.MOVIE && effectiveImdb.isNullOrBlank() && item.tmdbId != null && item.tmdbId > 0) {
                val quickDetails = kotlinx.coroutines.withTimeoutOrNull(3_500L) {
                    runCatching { repository.fetchDetails(item) }.getOrNull()
                }
                effectiveImdb = quickDetails?.imdbId ?: effectiveImdb
            }

            if (item.mediaType == MediaType.SERIES && effectiveEpisode == null) {
                val cachedDetails = _uiState.value.selectedDetails?.takeIf { it.item.id == item.id }
                val details = cachedDetails ?: runCatching { repository.fetchDetails(item) }.getOrNull()
                if (effectiveImdb.isNullOrBlank()) {
                    effectiveImdb = details?.imdbId ?: item.imdbId
                }
                val targetSeason = savedCw?.seasonNumber
                    ?: details?.seasons?.firstOrNull()?.seasonNumber
                    ?: 1
                val loadedEps = effectiveSeasonEpisodes
                    .takeIf { it.isNotEmpty() && it.first().seasonNumber == targetSeason }
                    ?: details?.let { runCatching { repository.fetchEpisodes(it, targetSeason) }.getOrDefault(emptyList()) }
                    ?: emptyList()
                effectiveSeasonEpisodes = loadedEps

                val targetEpNum = savedCw?.episodeNumber?.takeIf { savedCw.seasonNumber == targetSeason } ?: 1
                effectiveEpisode = loadedEps.firstOrNull { it.episodeNumber == targetEpNum }
                    ?: loadedEps.firstOrNull()
                    ?: EpisodeInfo(
                        id = "${item.id}_s${targetSeason}_e$targetEpNum",
                        seasonNumber = targetSeason,
                        episodeNumber = targetEpNum,
                        title = savedCw?.episodeTitle?.takeIf { savedCw.seasonNumber == targetSeason && savedCw.episodeNumber == targetEpNum }
                            ?: "Episode $targetEpNum"
                    )
            }

            val savedPos = when {
                item.mediaType != MediaType.SERIES -> savedCw?.positionMs ?: 0L
                savedCw != null &&
                    effectiveEpisode != null &&
                    savedCw.seasonNumber == effectiveEpisode.seasonNumber &&
                    savedCw.episodeNumber == effectiveEpisode.episodeNumber -> savedCw.positionMs
                else -> 0L
            }

            _uiState.update { state ->
                val cur = state.playbackSession
                if (cur != null && cur.sessionId == sessionId) {
                    state.copy(
                        playbackSession = cur.copy(
                            seasonNumber = effectiveEpisode?.seasonNumber ?: cur.seasonNumber,
                            episodeNumber = effectiveEpisode?.episodeNumber ?: cur.episodeNumber,
                            episodeTitle = effectiveEpisode?.title ?: cur.episodeTitle,
                            seasonEpisodes = effectiveSeasonEpisodes.ifEmpty { cur.seasonEpisodes },
                            startPositionMs = savedPos,
                            resolutionStatus = "Phase 1/2: Scanning IPTV sources (Xtream • Stalker) first…"
                        )
                    )
                } else state
            }

            val preferHindi = _uiState.value.preferences.preferHindiAudio
            repository.resolveStreamsProgressively(item, effectiveImdb, effectiveEpisode).collect { event ->
                _uiState.update { state ->
                    val current = state.playbackSession
                    if (current == null || current.sessionId != sessionId) return@update state

                    val merged = if (event.newStreams.isNotEmpty()) {
                        val byUrl = LinkedHashMap<String, com.netflixpro.tv.data.model.ResolvedStream>()
                        current.streams.forEach { byUrl[it.url] = it }
                        event.newStreams.forEach { incoming ->
                            val existing = byUrl[incoming.url]
                            if (existing == null || incoming.priorityScore > existing.priorityScore || incoming.isVerifiedReachable) {
                                byUrl[incoming.url] = incoming
                            }
                        }
                        StreamResolver.sortStreams(byUrl.values.toList(), preferHindi)
                    } else {
                        current.streams
                    }

                    val currentActiveUrl = current.streams.getOrNull(current.activeStreamIndex)?.url
                    val updatedIndex = if (currentActiveUrl != null) {
                        merged.indexOfFirst { it.url == currentActiveUrl }.takeIf { it >= 0 } ?: 0
                    } else 0

                    val updatedChecked = if (event.scanEntry != null) {
                        current.checkedSources + event.scanEntry
                    } else {
                        current.checkedSources
                    }

                    val errorMsg = if (event.isFinished && merged.isEmpty()) {
                        val scannedCount = updatedChecked.size.coerceAtLeast(event.totalSources)
                        if (scannedCount > 0) {
                            "No playable stream matched '${item.title}' across $scannedCount checked source(s). Open Sources to see scan details."
                        } else {
                            "No active sources configured. Check Xtream, Stalker, or Stremio in Settings."
                        }
                    } else null

                    state.copy(
                        playbackSession = current.copy(
                            streams = merged,
                            activeStreamIndex = updatedIndex,
                            isResolvingMore = !event.isFinished,
                            resolutionStatus = event.statusMessage.ifBlank { current.resolutionStatus },
                            completedSources = event.completedSources,
                            totalSources = event.totalSources,
                            resolutionError = errorMsg,
                            checkedSources = updatedChecked
                        )
                    )
                }
            }
        }
    }

    fun retryCurrentPlayback() {
        val current = _uiState.value.playbackSession ?: return
        if (current.isLiveStream) return
        val ep = if (current.seasonNumber != null && current.episodeNumber != null) {
            current.seasonEpisodes.firstOrNull {
                it.seasonNumber == current.seasonNumber && it.episodeNumber == current.episodeNumber
            } ?: EpisodeInfo(
                id = "${current.mediaItem.id}_s${current.seasonNumber}_e${current.episodeNumber}",
                seasonNumber = current.seasonNumber,
                episodeNumber = current.episodeNumber,
                title = current.episodeTitle ?: "Episode ${current.episodeNumber}"
            )
        } else null
        startPlayback(
            item = current.mediaItem,
            episode = ep,
            seasonEpisodes = current.seasonEpisodes,
            imdbIdOverride = current.mediaItem.imdbId
        )
    }

    suspend fun refreshStalkerStream(
        stream: com.netflixpro.tv.data.model.ResolvedStream,
        forceReAuth: Boolean = false,
        useFullStbHeaders: Boolean = false
    ): com.netflixpro.tv.data.model.ResolvedStream? {
        val refreshed = repository.refreshStalkerStream(
            stream = stream,
            forceReAuth = forceReAuth,
            useFullStbHeaders = useFullStbHeaders
        ) ?: return null

        _uiState.update { state ->
            val session = state.playbackSession ?: return@update state
            val updatedStreams = session.streams.map { existing ->
                if (existing.id == stream.id) refreshed else existing
            }
            state.copy(playbackSession = session.copy(streams = updatedStreams))
        }
        return refreshed
    }

    fun switchActiveStream(index: Int) {
        _uiState.update { state ->
            val session = state.playbackSession ?: return@update state
            if (index !in session.streams.indices) return@update state
            state.copy(
                playbackSession = session.copy(
                    activeStreamIndex = index,
                    resolutionError = null
                )
            )
        }
    }

    fun playNextEpisode() {
        val session = _uiState.value.playbackSession ?: return
        val nextEp = session.nextEpisode ?: return
        startPlayback(
            item = session.mediaItem,
            episode = nextEp,
            seasonEpisodes = session.seasonEpisodes,
            imdbIdOverride = session.mediaItem.imdbId
        )
    }

    fun savePlaybackProgress(positionMs: Long, durationMs: Long) {
        val session = _uiState.value.playbackSession ?: return
        if (session.isLiveStream) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.savePlaybackProgress(
                item = session.mediaItem,
                positionMs = positionMs,
                durationMs = durationMs,
                seasonNumber = session.seasonNumber,
                episodeNumber = session.episodeNumber,
                episodeTitle = session.episodeTitle
            )
        }
    }

    fun closePlayer() {
        resolveJob?.cancel()
        resolveJob = null
        _uiState.update { it.copy(playbackSession = null) }
    }

    // Settings & Sources
    fun syncGist(forceRefresh: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isSyncingGist = true) }
            val bundle = runCatching { repository.syncGistBundle(forceRefresh) }.getOrNull()
            _uiState.update { state ->
                state.copy(
                    gistBundle = bundle,
                    isSyncingGist = false,
                    activeSourceCount = state.savedSources.count { it.isEnabled } + (bundle?.totalCount ?: 0)
                )
            }
            if (forceRefresh && bundle != null) {
                if (bundle.error != null) {
                    showToast("Gist sync failed: ${bundle.error}")
                } else {
                    showToast("Synced ${bundle.xtreamAccounts.size} Xtream, ${bundle.stalkerPortals.size} Stalker, ${bundle.stremioAddons.size} Stremio")
                }
            }
        }
    }

    fun saveGistUrl(url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isSyncingGist = true) }
            val bundle = repository.saveGistUrl(url)
            _uiState.update { state ->
                state.copy(
                    gistBundle = bundle,
                    isSyncingGist = false,
                    activeSourceCount = state.savedSources.count { it.isEnabled } + bundle.totalCount
                )
            }
            showToast(if (bundle.error == null) "Saved & synced ${bundle.totalCount} Gist sources" else "Saved URL (${bundle.error})")
        }
    }

    fun resetGistUrl() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isSyncingGist = true) }
            val bundle = repository.resetGistUrl()
            _uiState.update { state ->
                state.copy(
                    gistBundle = bundle,
                    isSyncingGist = false,
                    activeSourceCount = state.savedSources.count { it.isEnabled } + bundle.totalCount
                )
            }
            showToast("Reset to default Gist URL (${bundle.totalCount} sources)")
        }
    }

    fun setGistEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setGistEnabled(enabled)
            if (enabled) syncGist(true)
        }
    }

    fun setPreferHindiAudio(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { repository.setPreferHindiAudio(enabled) }
    }

    fun setFilterDailySoaps(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setFilterDailySoaps(enabled)
            loadHomeFeed()
        }
    }

    fun setVideoDecoderMode(mode: VideoDecoderMode) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setVideoDecoderMode(mode)
        }
    }

    fun setHwTunnelingEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setHwTunnelingEnabled(enabled)
        }
    }

    fun saveSource(entity: SavedSourceEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveIndividualSource(entity)
            showToast("Saved ${entity.engine.displayName}: ${entity.label}")
        }
    }

    fun toggleSourceEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { repository.setSourceEnabled(id, enabled) }
    }

    fun deleteSource(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteSavedSource(id)
            showToast("Source removed")
        }
    }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearCatalogCache()
            database.compactDatabase()
            (getApplication<Application>() as? NetflixProTvApplication)?.trimAllCaches()
            refreshStorageSummary()
            showToast("Memory & internal storage cache cleared")
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
        viewModelScope.launch {
            delay(3200)
            _uiState.update { if (it.toastMessage == message) it.copy(toastMessage = null) else it }
        }
    }
}