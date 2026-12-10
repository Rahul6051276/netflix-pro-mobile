package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.Coil
import com.example.NetflixProApplication
import com.example.data.local.AppDatabase
import com.example.data.local.AppPreferences
import com.example.data.local.SavedSourceEntity
import com.example.data.local.SettingsDataStore
import com.example.data.local.VideoDecoderMode
import com.example.data.model.CatalogRow
import com.example.data.model.ContinueWatchingItem
import com.example.data.model.EpisodeInfo
import com.example.data.model.GenreCategory
import com.example.data.model.GistProviderBundle
import com.example.data.model.MediaDetails
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.OttPlatform
import com.example.data.model.PlaybackSession
import com.example.data.model.SortOption
import com.example.data.remote.GistSourceClient
import com.example.data.remote.StalkerClient
import com.example.data.remote.StremioClient
import com.example.data.remote.TmdbClient
import com.example.data.remote.TmdbConfig
import com.example.data.remote.XtreamClient
import com.example.data.repository.NetflixProRepository
import com.example.data.repository.StreamResolver
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MobileTab(val label: String) {
    HOME("Home"),
    SEARCH("Search"),
    WATCHLIST("Watchlist"),
    MORE("More")
}

data class HomeUiState(
    val isLoading: Boolean = true,
    val heroItems: List<MediaItem> = emptyList(),
    val previewItems: List<MediaItem> = emptyList(),
    val rows: List<CatalogRow> = emptyList(),
    val tmdbConfigured: Boolean = TmdbConfig.isConfigured,
    val usingSourceFallback: Boolean = false,
    val activeSourceCount: Int = 0
)

data class CategoryGridState(
    val isOpen: Boolean = false,
    val title: String = "",
    val items: List<MediaItem> = emptyList(),
    val sortOption: SortOption = SortOption.POPULAR,
    val isLoading: Boolean = false,
    val ottPlatform: OttPlatform? = null,
    val genreCategory: GenreCategory? = null
)

data class DetailSheetState(
    val item: MediaItem? = null,
    val details: MediaDetails? = null,
    val selectedSeason: Int = 1,
    val episodes: List<EpisodeInfo> = emptyList(),
    val isLoadingDetails: Boolean = false,
    val isLoadingEpisodes: Boolean = false,
    val isResolvingStream: Boolean = false,
    val resolutionStatus: String = "",
    val resolutionError: String? = null
)

data class SearchUiState(
    val query: String = "",
    val results: List<MediaItem> = emptyList(),
    val isSearching: Boolean = false,
    val selectedTypeFilter: MediaType? = null
)

data class SettingsUiState(
    val isOpen: Boolean = false,
    val gistBundle: GistProviderBundle? = null,
    val isSyncingGist: Boolean = false,
    val statusBanner: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val settingsStore = SettingsDataStore(application)
    private val tmdbClient = TmdbClient(database.appDao())
    private val gistClient = GistSourceClient()
    private val xtreamClient = XtreamClient()
    private val stalkerClient = StalkerClient()
    private val stremioClient = StremioClient()
    private val streamResolver = StreamResolver(xtreamClient, stalkerClient, stremioClient)

    private val repository = NetflixProRepository(
        appDao = database.appDao(),
        settingsStore = settingsStore,
        tmdbClient = tmdbClient,
        gistClient = gistClient,
        xtreamClient = xtreamClient,
        stalkerClient = stalkerClient,
        stremioClient = stremioClient,
        streamResolver = streamResolver
    )

    val preferences: StateFlow<AppPreferences> = repository.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppPreferences()
    )

    val watchlist: StateFlow<List<MediaItem>> = repository.watchlistFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val continueWatching: StateFlow<List<ContinueWatchingItem>> = repository.continueWatchingFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val savedSources: StateFlow<List<SavedSourceEntity>> = repository.savedSourcesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedTab = MutableStateFlow(MobileTab.HOME)
    val selectedTab: StateFlow<MobileTab> = _selectedTab.asStateFlow()

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _categoryState = MutableStateFlow(CategoryGridState())
    val categoryState: StateFlow<CategoryGridState> = _categoryState.asStateFlow()

    private val _detailState = MutableStateFlow(DetailSheetState())
    val detailState: StateFlow<DetailSheetState> = _detailState.asStateFlow()

    private val _settingsState = MutableStateFlow(SettingsUiState())
    val settingsState: StateFlow<SettingsUiState> = _settingsState.asStateFlow()

    private val _playbackSession = MutableStateFlow<PlaybackSession?>(null)
    val playbackSession: StateFlow<PlaybackSession?> = _playbackSession.asStateFlow()

    private val _globalResolvingMessage = MutableStateFlow<String?>(null)
    val globalResolvingMessage: StateFlow<String?> = _globalResolvingMessage.asStateFlow()

    private val _globalSnackbar = MutableStateFlow<String?>(null)
    val globalSnackbar: StateFlow<String?> = _globalSnackbar.asStateFlow()

    private var homeFeedJob: Job? = null
    private var gistJob: Job? = null
    private var detailsJob: Job? = null
    private var categoryJob: Job? = null
    private var resolveJob: Job? = null
    private var searchJob: Job? = null

    private val memoryTrimListener: () -> Unit = {
        repository.trimTransientMemory()
    }

    init {
        NetflixProApplication.registerMemoryTrimListener(memoryTrimListener)
        refreshHomeFeed()
        syncGistInBackground()
    }

    override fun onCleared() {
        NetflixProApplication.unregisterMemoryTrimListener(memoryTrimListener)
        homeFeedJob?.cancel()
        gistJob?.cancel()
        detailsJob?.cancel()
        categoryJob?.cancel()
        resolveJob?.cancel()
        searchJob?.cancel()
        repository.trimTransientMemory()
        super.onCleared()
    }

    fun selectTab(tab: MobileTab) {
        _selectedTab.value = tab
    }

    fun clearSnackbar() {
        _globalSnackbar.value = null
    }

    fun refreshHomeFeed() {
        homeFeedJob?.cancel()
        homeFeedJob = viewModelScope.launch {
            _homeState.update { it.copy(isLoading = true) }
            val feed = repository.loadHomeFeed()
            _homeState.value = HomeUiState(
                isLoading = false,
                heroItems = feed.heroItems,
                previewItems = feed.previewItems,
                rows = feed.rows,
                tmdbConfigured = feed.tmdbConfigured,
                usingSourceFallback = feed.usingSourceFallback,
                activeSourceCount = feed.activeSourceCount
            )
        }
    }

    private fun syncGistInBackground() {
        gistJob?.cancel()
        gistJob = viewModelScope.launch {
            _settingsState.update { it.copy(isSyncingGist = true) }
            val bundle = repository.syncGistBundle(forceRefresh = false)
            _settingsState.update {
                it.copy(
                    gistBundle = bundle,
                    isSyncingGist = false
                )
            }
        }
    }

    // Detail Sheet
    fun openDetails(item: MediaItem) {
        detailsJob?.cancel()
        _detailState.value = DetailSheetState(
            item = item,
            details = MediaDetails(item = item),
            isLoadingDetails = true
        )
        detailsJob = viewModelScope.launch {
            val details = repository.fetchDetails(item)
            val firstSeason = details.seasons.firstOrNull()?.seasonNumber ?: 1
            _detailState.update {
                it.copy(
                    item = details.item,
                    details = details,
                    selectedSeason = firstSeason,
                    isLoadingDetails = false
                )
            }
            if (details.item.mediaType == MediaType.SERIES && details.seasons.isNotEmpty()) {
                loadSeasonEpisodes(details, firstSeason)
            }
        }
    }

    fun selectSeason(seasonNumber: Int) {
        val details = _detailState.value.details ?: return
        detailsJob?.cancel()
        _detailState.update { it.copy(selectedSeason = seasonNumber, isLoadingEpisodes = true) }
        detailsJob = viewModelScope.launch {
            loadSeasonEpisodes(details, seasonNumber)
        }
    }

    private suspend fun loadSeasonEpisodes(details: MediaDetails, seasonNumber: Int) {
        _detailState.update { it.copy(isLoadingEpisodes = true) }
        val episodes = repository.fetchEpisodes(details, seasonNumber)
        _detailState.update {
            it.copy(
                episodes = episodes,
                isLoadingEpisodes = false
            )
        }
    }

    fun closeDetails() {
        detailsJob?.cancel()
        resolveJob?.cancel()
        _globalResolvingMessage.value = null
        _detailState.value = DetailSheetState()
    }

    fun cancelActiveResolution() {
        resolveJob?.cancel()
        _globalResolvingMessage.value = null
        _detailState.update {
            it.copy(
                isResolvingStream = false,
                resolutionStatus = ""
            )
        }
    }

    /**
     * Instant-open Media Player + Parallel Progressive Multi-Source Resolution:
     * Opens MobileVideoPlayerScreen immediately on "Watch Now" or episode click, then resolves
     * Stalker, Xtream, and Stremio sources concurrently in the background, streaming each resolved
     * link live into the player's "Sources" list while auto-playing the first working stream.
     */
    fun watchNow(
        item: MediaItem,
        episode: EpisodeInfo? = null,
        seasonEpisodes: List<EpisodeInfo> = emptyList(),
        fromDetailSheet: Boolean = false
    ) {
        resolveJob?.cancel()
        _globalResolvingMessage.value = null
        if (fromDetailSheet) {
            _detailState.update {
                it.copy(
                    isResolvingStream = false,
                    resolutionStatus = "",
                    resolutionError = null
                )
            }
        }

        val sessionId = java.util.UUID.randomUUID().toString()
        _playbackSession.value = PlaybackSession(
            sessionId = sessionId,
            mediaItem = item,
            streams = emptyList(),
            activeStreamIndex = 0,
            seasonNumber = episode?.seasonNumber,
            episodeNumber = episode?.episodeNumber,
            episodeTitle = episode?.title,
            seasonEpisodes = seasonEpisodes,
            startPositionMs = 0L,
            isResolvingMore = true,
            resolutionStatus = "Connecting to Stalker, Xtream & Stremio sources…",
            completedSources = 0,
            totalSources = 0,
            resolutionError = null
        )

        resolveJob = viewModelScope.launch {
            val savedPos = repository.getSavedPositionMs(item.id)
            _playbackSession.update { current ->
                if (current?.sessionId == sessionId) current.copy(startPositionMs = savedPos) else current
            }

            // If user taps Watch Now on a Series without selecting an episode, resolve S1E1 or resume episode.
            // Also fetch missing IMDb ID for direct-played movies so Stremio addons always match properly.
            var targetEpisode = episode
            var targetSeasonEpisodes = seasonEpisodes
            var imdbId = _detailState.value.details?.takeIf { it.item.id == item.id }?.imdbId ?: item.imdbId

            if (item.mediaType == MediaType.MOVIE && imdbId.isNullOrBlank() && item.tmdbId != null && item.tmdbId > 0) {
                val quickDetails = kotlinx.coroutines.withTimeoutOrNull(3_500L) {
                    runCatching { repository.fetchDetails(item) }.getOrNull()
                }
                imdbId = quickDetails?.imdbId ?: imdbId
            }

            if (item.mediaType == MediaType.SERIES && targetEpisode == null) {
                _playbackSession.update { current ->
                    if (current?.sessionId == sessionId) {
                        current.copy(resolutionStatus = "Loading series episode info…")
                    } else current
                }
                val details = _detailState.value.details?.takeIf { it.item.id == item.id }
                    ?: repository.fetchDetails(item)
                imdbId = details.imdbId ?: imdbId
                val cw = continueWatching.value.firstOrNull { it.mediaItem.id == item.id }
                val seasonNum = cw?.seasonNumber ?: details.seasons.firstOrNull()?.seasonNumber ?: 1
                val eps = if (_detailState.value.episodes.isNotEmpty() && _detailState.value.item?.id == item.id) {
                    _detailState.value.episodes
                } else {
                    repository.fetchEpisodes(details, seasonNum)
                }
                targetSeasonEpisodes = eps
                targetEpisode = cw?.episodeNumber?.let { epNum -> eps.firstOrNull { it.episodeNumber == epNum } }
                    ?: eps.firstOrNull()
                    ?: EpisodeInfo(
                        id = "${item.id}_s${seasonNum}_e1",
                        seasonNumber = seasonNum,
                        episodeNumber = 1,
                        title = "Episode 1"
                    )

                _playbackSession.update { current ->
                    if (current?.sessionId == sessionId) {
                        current.copy(
                            seasonNumber = targetEpisode.seasonNumber,
                            episodeNumber = targetEpisode.episodeNumber,
                            episodeTitle = targetEpisode.title,
                            seasonEpisodes = targetSeasonEpisodes
                        )
                    } else current
                }
            }

            val preferHindi = preferences.value.preferHindiAudio
            repository.resolveStreamsProgressively(
                mediaItem = item,
                imdbId = imdbId,
                episode = targetEpisode
            ).collect { event ->
                _playbackSession.update { current ->
                    if (current == null || current.sessionId != sessionId) return@update current

                    val mergedStreams = if (event.newStreams.isNotEmpty()) {
                        val byUrl = LinkedHashMap<String, com.example.data.model.ResolvedStream>()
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

                    val updatedChecked = if (event.scanEntry != null) {
                        current.checkedSources + event.scanEntry
                    } else {
                        current.checkedSources
                    }

                    val finishedEmptyError = if (event.isFinished && mergedStreams.isEmpty()) {
                        val scannedCount = updatedChecked.size.coerceAtLeast(event.totalSources)
                        if (scannedCount > 0) {
                            "No playable stream found for '${item.title}' across $scannedCount checked source(s). Tap Sources to inspect checked servers."
                        } else {
                            "No active sources configured. Open Settings → Sources to sync Gist or add Xtream/Stalker/Stremio."
                        }
                    } else {
                        null
                    }

                    current.copy(
                        streams = mergedStreams,
                        isResolvingMore = !event.isFinished,
                        resolutionStatus = event.statusMessage.ifBlank { current.resolutionStatus },
                        completedSources = event.completedSources,
                        totalSources = event.totalSources,
                        resolutionError = finishedEmptyError,
                        checkedSources = updatedChecked
                    )
                }
            }
        }
    }

    fun retryCurrentPlayback() {
        val current = _playbackSession.value ?: return
        val ep = if (current.seasonNumber != null && current.episodeNumber != null) {
            current.seasonEpisodes.firstOrNull {
                it.seasonNumber == current.seasonNumber && it.episodeNumber == current.episodeNumber
            } ?: EpisodeInfo(
                id = "${current.mediaItem.id}_s${current.seasonNumber}_e${current.episodeNumber}",
                seasonNumber = current.seasonNumber,
                episodeNumber = current.episodeNumber,
                title = current.episodeTitle ?: "Episode ${current.episodeNumber}"
            )
        } else {
            null
        }
        watchNow(
            item = current.mediaItem,
            episode = ep,
            seasonEpisodes = current.seasonEpisodes,
            fromDetailSheet = false
        )
    }

    suspend fun refreshStalkerStream(
        stream: com.example.data.model.ResolvedStream,
        forceReAuth: Boolean = false,
        useFullStbHeaders: Boolean = false
    ): com.example.data.model.ResolvedStream? {
        val refreshed = repository.refreshStalkerStream(
            stream = stream,
            forceReAuth = forceReAuth,
            useFullStbHeaders = useFullStbHeaders
        ) ?: return null

        _playbackSession.update { current ->
            if (current == null) return@update null
            val updatedStreams = current.streams.map { existing ->
                if (existing.id == stream.id) refreshed else existing
            }
            current.copy(streams = updatedStreams)
        }
        return refreshed
    }

    fun openSettingsFromPlayer() {
        closePlayer()
        openSettings()
    }

    fun playNextEpisode(currentSession: PlaybackSession) {
        val next = currentSession.nextEpisode ?: return
        watchNow(
            item = currentSession.mediaItem,
            episode = next,
            seasonEpisodes = currentSession.seasonEpisodes,
            fromDetailSheet = false
        )
    }

    fun saveProgress(session: PlaybackSession, positionMs: Long, durationMs: Long) {
        viewModelScope.launch {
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
        _playbackSession.value = null
    }

    // Watchlist
    fun toggleWatchlist(item: MediaItem) {
        viewModelScope.launch {
            val added = repository.toggleWatchlist(item)
            _globalSnackbar.value = if (added) "Added to My Watchlist" else "Removed from My Watchlist"
        }
    }

    fun removeContinueWatching(mediaId: String) {
        viewModelScope.launch {
            repository.removeContinueWatching(mediaId)
        }
    }

    // Search
    fun updateSearchQuery(query: String) {
        _searchState.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchState.update { it.copy(results = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            _searchState.update { it.copy(isSearching = true) }
            delay(350L)
            val allFeedItems = (_homeState.value.heroItems + _homeState.value.rows.flatMap { it.items })
                .distinctBy { it.id }
            val results = repository.searchCatalog(query, allFeedItems)
            _searchState.update { it.copy(results = results, isSearching = false) }
        }
    }

    fun setSearchTypeFilter(type: MediaType?) {
        _searchState.update { it.copy(selectedTypeFilter = type) }
    }

    // Category / See All / OTT / Genre Grid
    fun openCategoryRow(row: CatalogRow) {
        _categoryState.value = CategoryGridState(
            isOpen = true,
            title = row.title,
            items = row.items,
            sortOption = SortOption.POPULAR,
            isLoading = false
        )
    }

    fun openOttPlatform(platform: OttPlatform) {
        categoryJob?.cancel()
        _categoryState.value = CategoryGridState(
            isOpen = true,
            title = platform.name,
            items = emptyList(),
            sortOption = SortOption.POPULAR,
            isLoading = true,
            ottPlatform = platform
        )
        categoryJob = viewModelScope.launch {
            val items = repository.discoverByOtt(platform, SortOption.POPULAR)
            _categoryState.update { it.copy(items = items, isLoading = false) }
        }
    }

    fun openGenreCategory(genre: GenreCategory) {
        categoryJob?.cancel()
        _categoryState.value = CategoryGridState(
            isOpen = true,
            title = genre.name,
            items = emptyList(),
            sortOption = SortOption.POPULAR,
            isLoading = true,
            genreCategory = genre
        )
        categoryJob = viewModelScope.launch {
            val items = repository.discoverByGenre(genre, SortOption.POPULAR)
            _categoryState.update { it.copy(items = items, isLoading = false) }
        }
    }

    fun updateCategorySort(sortOption: SortOption) {
        val current = _categoryState.value
        if (current.ottPlatform != null) {
            categoryJob?.cancel()
            _categoryState.update { it.copy(sortOption = sortOption, isLoading = true) }
            categoryJob = viewModelScope.launch {
                val items = repository.discoverByOtt(current.ottPlatform, sortOption)
                _categoryState.update { it.copy(items = items, isLoading = false) }
            }
        } else if (current.genreCategory != null) {
            categoryJob?.cancel()
            _categoryState.update { it.copy(sortOption = sortOption, isLoading = true) }
            categoryJob = viewModelScope.launch {
                val items = repository.discoverByGenre(current.genreCategory, sortOption)
                _categoryState.update { it.copy(items = items, isLoading = false) }
            }
        } else {
            val sorted = when (sortOption) {
                SortOption.POPULAR -> current.items
                SortOption.LATEST -> current.items.sortedByDescending { it.releaseYear }
                SortOption.TOP_RATED -> current.items.sortedByDescending { it.rating }
            }
            _categoryState.update { it.copy(sortOption = sortOption, items = sorted) }
        }
    }

    fun closeCategoryGrid() {
        categoryJob?.cancel()
        _categoryState.value = CategoryGridState(isOpen = false)
    }

    // Settings & Sources Screen
    fun openSettings() {
        _settingsState.update { it.copy(isOpen = true, statusBanner = null) }
        if (_settingsState.value.gistBundle == null) {
            syncGistInBackground()
        }
    }

    fun closeSettings() {
        _settingsState.update { it.copy(isOpen = false, statusBanner = null) }
    }

    fun saveAndSyncGistUrl(url: String) {
        viewModelScope.launch {
            _settingsState.update { it.copy(isSyncingGist = true, statusBanner = null) }
            val bundle = repository.saveGistUrl(url)
            val msg = if (bundle.error != null) {
                "Saved URL, sync warning: ${bundle.error}"
            } else {
                "Gist synced: ${bundle.xtreamAccounts.size} Xtream • ${bundle.stalkerPortals.size} Stalker • ${bundle.stremioAddons.size} Stremio"
            }
            _settingsState.update {
                it.copy(
                    gistBundle = bundle,
                    isSyncingGist = false,
                    statusBanner = msg
                )
            }
            refreshHomeFeed()
        }
    }

    fun resetGistUrl() {
        viewModelScope.launch {
            _settingsState.update { it.copy(isSyncingGist = true, statusBanner = null) }
            val bundle = repository.resetGistUrl()
            _settingsState.update {
                it.copy(
                    gistBundle = bundle,
                    isSyncingGist = false,
                    statusBanner = "Reset to default Gist URL (${bundle.totalCount} active providers)"
                )
            }
            refreshHomeFeed()
        }
    }

    fun setGistEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setGistEnabled(enabled)
            if (enabled) syncGistInBackground()
            refreshHomeFeed()
        }
    }

    fun setFilterDailySoaps(enabled: Boolean) {
        viewModelScope.launch {
            repository.setFilterDailySoaps(enabled)
            refreshHomeFeed()
        }
    }

    fun setPreferHindiAudio(enabled: Boolean) {
        viewModelScope.launch {
            repository.setPreferHindiAudio(enabled)
        }
    }

    fun setVideoDecoderMode(mode: VideoDecoderMode) {
        viewModelScope.launch {
            repository.setVideoDecoderMode(mode)
        }
    }

    fun setHwTunnelingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setHwTunnelingEnabled(enabled)
        }
    }

    fun saveIndividualSource(entity: SavedSourceEntity) {
        viewModelScope.launch {
            repository.saveIndividualSource(entity)
            _settingsState.update { it.copy(statusBanner = "Saved ${entity.engine.displayName}: ${entity.label}") }
            refreshHomeFeed()
        }
    }

    fun toggleIndividualSource(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            repository.setSourceEnabled(id, enabled)
            refreshHomeFeed()
        }
    }

    fun deleteIndividualSource(id: Long) {
        viewModelScope.launch {
            repository.deleteSavedSource(id)
            _settingsState.update { it.copy(statusBanner = "Source removed") }
            refreshHomeFeed()
        }
    }

    fun clearCacheAndReload() {
        viewModelScope.launch {
            repository.clearCatalogCache()
            runCatching { Coil.imageLoader(getApplication()).memoryCache?.clear() }
            _settingsState.update { it.copy(statusBanner = "Memory & cache cleared — refreshing…") }
            refreshHomeFeed()
        }
    }
}
