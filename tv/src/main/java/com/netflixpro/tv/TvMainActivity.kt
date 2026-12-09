package com.netflixpro.tv

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.netflixpro.tv.data.model.EpisodeInfo
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.ui.components.TvLaunchIntro
import com.netflixpro.tv.ui.screens.TvCatalogGridScreen
import com.netflixpro.tv.ui.screens.TvDetailsScreen
import com.netflixpro.tv.ui.screens.TvHomeScreen
import com.netflixpro.tv.ui.screens.TvLiveTvScreen
import com.netflixpro.tv.ui.screens.TvNavigationRail
import com.netflixpro.tv.ui.screens.TvSearchScreen
import com.netflixpro.tv.ui.screens.TvSettingsScreen
import com.netflixpro.tv.ui.screens.TvVideoPlayerScreen
import com.netflixpro.tv.ui.theme.NetflixProTvTheme
import com.netflixpro.tv.ui.theme.TvColors
import com.netflixpro.tv.ui.viewmodel.TvNavSection
import com.netflixpro.tv.ui.viewmodel.TvViewModel

class TvMainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureFullscreenTvMode()

        setContent {
            NetflixProTvTheme {
                NetflixProTvAppRoot()
            }
        }
    }

    private fun configureFullscreenTvMode() {
        window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val targetColorMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && display?.isHdr == true) {
                ActivityInfo.COLOR_MODE_HDR
            } else {
                ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
            }
            window.colorMode = targetColorMode
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

@Composable
private fun NetflixProTvAppRoot(
    viewModel: TvViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showLaunchIntro by rememberSaveable { mutableStateOf(true) }

    // Pressing Back from non-Home sections returns to Home cleanly
    BackHandler(
        enabled = !showLaunchIntro &&
            uiState.playbackSession == null &&
            uiState.selectedDetails == null &&
            uiState.activeSection != TvNavSection.HOME
    ) {
        viewModel.selectSection(TvNavSection.HOME)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
    ) {
        // Primary 10-foot Shell: Persistent Left Navigation Rail + Active TV Screen
        Row(modifier = Modifier.fillMaxSize()) {
            TvNavigationRail(
                activeSection = uiState.activeSection,
                activeSourceCount = uiState.activeSourceCount,
                onSelectSection = { viewModel.selectSection(it) }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .focusGroup()
            ) {
                when (uiState.activeSection) {
                    TvNavSection.HOME -> {
                        TvHomeScreen(
                            uiState = uiState,
                            onSpotlightChanged = { viewModel.updateSpotlight(it) },
                            onPlayNow = { item ->
                                if (item.mediaType == MediaType.SERIES) {
                                    viewModel.openDetails(item)
                                } else {
                                    viewModel.startPlayback(item)
                                }
                            },
                            onResumeContinueWatching = { cw ->
                                val resumeEp = if (
                                    cw.mediaItem.mediaType == MediaType.SERIES &&
                                    cw.seasonNumber != null &&
                                    cw.episodeNumber != null
                                ) {
                                    EpisodeInfo(
                                        id = "${cw.mediaItem.id}_s${cw.seasonNumber}_e${cw.episodeNumber}",
                                        seasonNumber = cw.seasonNumber,
                                        episodeNumber = cw.episodeNumber,
                                        title = cw.episodeTitle ?: "Episode ${cw.episodeNumber}"
                                    )
                                } else null
                                viewModel.startPlayback(cw.mediaItem, episode = resumeEp)
                            },
                            onOpenDetails = { viewModel.openDetails(it) },
                            onToggleWatchlist = { viewModel.toggleWatchlist(it) },
                            onRetryHome = { viewModel.loadHomeFeed() }
                        )
                    }

                    TvNavSection.MOVIES -> {
                        TvCatalogGridScreen(
                            screenTitle = "MOVIES",
                            subtitle = "Bollywood Latest, South Hindi Dubbed, Hollywood & OTT Cinema",
                            filters = viewModel.movieFilters,
                            selectedFilterId = uiState.selectedMovieFilterId,
                            items = uiState.movieGridItems,
                            isLoading = uiState.isLoadingMovies,
                            onSelectFilter = { viewModel.selectMovieFilter(it) },
                            onOpenDetails = { viewModel.openDetails(it) }
                        )
                    }

                    TvNavSection.SERIES -> {
                        TvCatalogGridScreen(
                            screenTitle = "WEB SERIES",
                            subtitle = "Trending Hindi Web Series & OTT Originals",
                            filters = viewModel.seriesFilters,
                            selectedFilterId = uiState.selectedSeriesFilterId,
                            items = uiState.seriesGridItems,
                            isLoading = uiState.isLoadingSeries,
                            onSelectFilter = { viewModel.selectSeriesFilter(it) },
                            onOpenDetails = { viewModel.openDetails(it) }
                        )
                    }

                    TvNavSection.LIVE_TV -> {
                        TvLiveTvScreen(
                            categories = uiState.liveCategories,
                            selectedCategoryId = uiState.selectedLiveCategoryId,
                            isLoading = uiState.isLoadingLiveTv,
                            message = uiState.liveTvMessage,
                            onSelectCategory = { viewModel.selectLiveCategory(it) },
                            onRefresh = { viewModel.loadLiveTv(forceRefresh = true) },
                            onPlayChannel = { viewModel.playLiveChannel(it) }
                        )
                    }

                    TvNavSection.SEARCH -> {
                        TvSearchScreen(
                            query = uiState.searchQuery,
                            results = uiState.searchResults,
                            isSearching = uiState.isSearching,
                            onQueryChanged = { viewModel.updateSearchQuery(it) },
                            onOpenDetails = { viewModel.openDetails(it) }
                        )
                    }

                    TvNavSection.SETTINGS -> {
                        TvSettingsScreen(
                            preferences = uiState.preferences,
                            gistBundle = uiState.gistBundle,
                            isSyncingGist = uiState.isSyncingGist,
                            savedSources = uiState.savedSources,
                            storageSummary = uiState.storageSummary,
                            onSaveGistUrl = { viewModel.saveGistUrl(it) },
                            onResetGistUrl = { viewModel.resetGistUrl() },
                            onSyncGist = { viewModel.syncGist(true) },
                            onToggleGistEnabled = { viewModel.setGistEnabled(it) },
                            onTogglePreferHindi = { viewModel.setPreferHindiAudio(it) },
                            onToggleFilterSoaps = { viewModel.setFilterDailySoaps(it) },
                            onSetDecoderMode = { viewModel.setVideoDecoderMode(it) },
                            onToggleHwTunneling = { viewModel.setHwTunnelingEnabled(it) },
                            onSaveSource = { viewModel.saveSource(it) },
                            onToggleSourceEnabled = { id, enabled -> viewModel.toggleSourceEnabled(id, enabled) },
                            onDeleteSource = { viewModel.deleteSource(it) },
                            onClearCache = { viewModel.clearCache() }
                        )
                    }
                }
            }
        }

        // Fullscreen Details Overlay
        val details = uiState.selectedDetails
        if (details != null && uiState.playbackSession == null) {
            val inWatchlist = uiState.watchlist.any { it.id == details.item.id }
            TvDetailsScreen(
                details = details,
                inWatchlist = inWatchlist,
                selectedSeasonNumber = uiState.selectedSeasonNumber,
                seasonEpisodes = uiState.seasonEpisodes,
                isLoadingEpisodes = uiState.isLoadingEpisodes,
                onPlayMovieOrFirstEpisode = {
                    val firstEp = if (details.item.mediaType == MediaType.SERIES) {
                        uiState.seasonEpisodes.firstOrNull()
                    } else null
                    viewModel.startPlayback(
                        item = details.item,
                        episode = firstEp,
                        seasonEpisodes = uiState.seasonEpisodes,
                        imdbIdOverride = details.imdbId
                    )
                },
                onPlayEpisode = { episode ->
                    viewModel.startPlayback(
                        item = details.item,
                        episode = episode,
                        seasonEpisodes = uiState.seasonEpisodes,
                        imdbIdOverride = details.imdbId
                    )
                },
                onSelectSeason = { viewModel.selectSeason(it) },
                onToggleWatchlist = { viewModel.toggleWatchlist(details.item) },
                onBack = { viewModel.closeDetails() }
            )
        }

        // Fullscreen Media3 TV Video Player Overlay
        val playbackSession = uiState.playbackSession
        if (playbackSession != null) {
            TvVideoPlayerScreen(
                session = playbackSession,
                decoderMode = uiState.preferences.videoDecoderMode,
                hwTunnelingEnabled = uiState.preferences.hwTunnelingEnabled,
                onSetDecoderMode = { viewModel.setVideoDecoderMode(it) },
                onSetHwTunneling = { viewModel.setHwTunnelingEnabled(it) },
                onSelectStream = { viewModel.switchActiveStream(it) },
                onPlayNextEpisode = { viewModel.playNextEpisode() },
                onSaveProgress = { pos, dur -> viewModel.savePlaybackProgress(pos, dur) },
                onRetry = { viewModel.retryCurrentPlayback() },
                onRefreshStream = { stream, forceReAuth, useFullHeaders ->
                    viewModel.refreshStalkerStream(stream, forceReAuth, useFullHeaders)
                },
                onClose = { viewModel.closePlayer() }
            )
        }

        // Non-intrusive TV Toast Notification Banner
        AnimatedVisibility(
            visible = uiState.toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xEE18181D),
                border = BorderStroke(1.5.dp, TvColors.NetflixRed)
            ) {
                Text(
                    text = uiState.toastMessage.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp)
                )
            }
        }

        // Widescreen Netflix-Style Animated Launch Intro
        if (showLaunchIntro) {
            TvLaunchIntro(onFinished = { showLaunchIntro = false })
        }
    }
}
