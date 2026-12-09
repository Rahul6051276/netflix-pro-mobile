package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.NetflixBottomNavBar
import com.example.ui.components.NetflixIntroScreen
import com.example.ui.screens.CategoryGridScreen
import com.example.ui.screens.DetailSheetScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MobileVideoPlayerScreen
import com.example.ui.screens.MoreHubScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsSourcesScreen
import com.example.ui.screens.WatchlistScreen
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixProTheme
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.MobileTab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            NetflixProTheme {
                NetflixProMobileApp()
            }
        }
    }
}

@Composable
private fun NetflixProMobileApp(
    viewModel: MainViewModel = viewModel()
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val watchlist by viewModel.watchlist.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val categoryState by viewModel.categoryState.collectAsStateWithLifecycle()
    val detailState by viewModel.detailState.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val savedSources by viewModel.savedSources.collectAsStateWithLifecycle()
    val playbackSession by viewModel.playbackSession.collectAsStateWithLifecycle()
    val globalResolvingMessage by viewModel.globalResolvingMessage.collectAsStateWithLifecycle()
    val globalSnackbar by viewModel.globalSnackbar.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showLaunchIntro by rememberSaveable { mutableStateOf(true) }
    val watchlistIds = remember(watchlist) { watchlist.map { it.id }.toSet() }
    val suggestedSearchItems = remember(homeState.rows) {
        homeState.rows.asSequence().flatMap { it.items.asSequence() }.distinctBy { it.id }.take(20).toList()
    }

    BackHandler(enabled = globalResolvingMessage != null) {
        viewModel.cancelActiveResolution()
    }

    LaunchedEffect(globalSnackbar) {
        globalSnackbar?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixBackground)
    ) {
        // Primary Mobile Scaffold (Home / Search / Watchlist / More)
        Scaffold(
            containerColor = NetflixBackground,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                NetflixBottomNavBar(
                    selectedTab = selectedTab,
                    onSelectTab = viewModel::selectTab
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = innerPadding.calculateBottomPadding())
            ) {
                when (selectedTab) {
                    MobileTab.HOME -> HomeScreen(
                        homeState = homeState,
                        continueWatching = continueWatching,
                        watchlistIds = watchlistIds,
                        onWatchNow = { item -> viewModel.watchNow(item, fromDetailSheet = false) },
                        onOpenDetails = viewModel::openDetails,
                        onToggleWatchlist = viewModel::toggleWatchlist,
                        onRemoveContinueWatching = viewModel::removeContinueWatching,
                        onSeeAllRow = viewModel::openCategoryRow,
                        onSelectOttPlatform = viewModel::openOttPlatform,
                        onSearchClick = { viewModel.selectTab(MobileTab.SEARCH) },
                        onSettingsClick = viewModel::openSettings,
                        onRefresh = viewModel::refreshHomeFeed
                    )

                    MobileTab.SEARCH -> SearchScreen(
                        searchState = searchState,
                        suggestedItems = suggestedSearchItems,
                        onQueryChange = viewModel::updateSearchQuery,
                        onTypeFilterChange = viewModel::setSearchTypeFilter,
                        onOpenDetails = viewModel::openDetails
                    )

                    MobileTab.WATCHLIST -> WatchlistScreen(
                        watchlist = watchlist,
                        onOpenDetails = viewModel::openDetails,
                        onRemoveFromWatchlist = viewModel::toggleWatchlist
                    )

                    MobileTab.MORE -> MoreHubScreen(
                        activeGistCount = settingsState.gistBundle?.totalCount ?: 0,
                        savedIndividualCount = savedSources.count { it.isEnabled },
                        onOpenSettings = viewModel::openSettings,
                        onSelectGenre = viewModel::openGenreCategory
                    )
                }
            }
        }

        // Category / See All / OTT / Genre Full Grid Overlay
        if (categoryState.isOpen) {
            CategoryGridScreen(
                state = categoryState,
                onBack = viewModel::closeCategoryGrid,
                onSortChange = viewModel::updateCategorySort,
                onOpenDetails = viewModel::openDetails
            )
        }

        // Media Detail Overlay (Direct "Watch Now" -> Auto Stream Resolver)
        if (detailState.item != null) {
            DetailSheetScreen(
                state = detailState,
                inWatchlist = detailState.item!!.id in watchlistIds,
                onClose = viewModel::closeDetails,
                onWatchNow = { item, ep, seasonEps ->
                    viewModel.watchNow(
                        item = item,
                        episode = ep,
                        seasonEpisodes = seasonEps,
                        fromDetailSheet = true
                    )
                },
                onToggleWatchlist = viewModel::toggleWatchlist,
                onSelectSeason = viewModel::selectSeason,
                onOpenSettings = {
                    viewModel.closeDetails()
                    viewModel.openSettings()
                }
            )
        }

        // Sources & Gist Settings Overlay
        if (settingsState.isOpen) {
            SettingsSourcesScreen(
                preferences = preferences,
                settingsState = settingsState,
                savedSources = savedSources,
                onBack = viewModel::closeSettings,
                onSaveGistUrl = viewModel::saveAndSyncGistUrl,
                onResetGistUrl = viewModel::resetGistUrl,
                onSetGistEnabled = viewModel::setGistEnabled,
                onSaveIndividualSource = viewModel::saveIndividualSource,
                onToggleIndividualSource = viewModel::toggleIndividualSource,
                onDeleteIndividualSource = viewModel::deleteIndividualSource,
                onSetFilterSoaps = viewModel::setFilterDailySoaps,
                onSetPreferHindi = viewModel::setPreferHindiAudio,
                onSetDecoderMode = viewModel::setVideoDecoderMode,
                onSetHwTunneling = viewModel::setHwTunnelingEnabled,
                onClearCache = viewModel::clearCacheAndReload
            )
        }

        // Global Direct-Play Stream Resolving HUD (when Watch Now is tapped from Hero/Continue Watching)
        AnimatedVisibility(
            visible = globalResolvingMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f))
            ) {
                Surface(
                    color = NetflixSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.65f))
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp)
                    ) {
                        CircularProgressIndicator(
                            color = NetflixRed,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = globalResolvingMessage.orEmpty(),
                            style = MaterialTheme.typography.titleSmall,
                            color = NetflixTextPrimary
                        )
                    }
                }
            }
        }

        // Full-Screen Landscape Mobile Video Player (ExoPlayer / Media3)
        playbackSession?.let { activeSession ->
            MobileVideoPlayerScreen(
                session = activeSession,
                decoderMode = preferences.videoDecoderMode,
                hwTunnelingEnabled = preferences.hwTunnelingEnabled,
                onSetDecoderMode = viewModel::setVideoDecoderMode,
                onSetHwTunneling = viewModel::setHwTunnelingEnabled,
                onClose = viewModel::closePlayer,
                onSaveProgress = { pos, dur -> viewModel.saveProgress(activeSession, pos, dur) },
                onNextEpisode = { viewModel.playNextEpisode(activeSession) },
                onRetry = viewModel::retryCurrentPlayback,
                onOpenSettings = viewModel::openSettingsFromPlayer,
                onRefreshStream = { stream, forceReAuth, useFullHeaders ->
                    viewModel.refreshStalkerStream(stream, forceReAuth, useFullHeaders)
                }
            )
        }

        // Netflix-style cinematic launch intro (plays once on app open while Home preloads)
        if (showLaunchIntro) {
            NetflixIntroScreen(
                onFinished = { showLaunchIntro = false }
            )
        }
    }
}
