package com.netflixpro.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netflixpro.tv.R
import com.netflixpro.tv.data.model.CatalogRow
import com.netflixpro.tv.data.model.CatalogRowStyle
import com.netflixpro.tv.data.model.CatalogTaxonomy
import com.netflixpro.tv.data.model.ContinueWatchingItem
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.ui.components.TvActionButton
import com.netflixpro.tv.ui.components.TvAsyncImage
import com.netflixpro.tv.ui.components.TvContinueWatchingCard
import com.netflixpro.tv.ui.components.TvPosterCard
import com.netflixpro.tv.ui.components.TvTop10Card
import com.netflixpro.tv.ui.components.TvWideCard
import com.netflixpro.tv.ui.theme.TvColors
import com.netflixpro.tv.ui.viewmodel.TvUiState

@Composable
fun TvHomeScreen(
    uiState: TvUiState,
    onSpotlightChanged: (MediaItem) -> Unit,
    onPlayNow: (MediaItem) -> Unit,
    onResumeContinueWatching: (ContinueWatchingItem) -> Unit,
    onOpenDetails: (MediaItem) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onRetryHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spotlight = uiState.spotlightItem ?: uiState.heroItems.firstOrNull() ?: uiState.homeRows.firstOrNull()?.items?.firstOrNull()
    val inWatchlist = spotlight != null && uiState.watchlist.any { it.id == spotlight.id }
    val playButtonFocusRequester = remember { FocusRequester() }

    LaunchedEffect(spotlight != null && !uiState.isLoadingHome) {
        if (spotlight != null && !uiState.isLoadingHome) {
            runCatching { playButtonFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .testTag("tv_home_screen")
    ) {
        if (uiState.isLoadingHome && uiState.homeRows.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                CircularProgressIndicator(
                    color = TvColors.NetflixRed,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Loading Bollywood, South, Hollywood & OTT Catalog…",
                    style = MaterialTheme.typography.titleMedium,
                    color = TvColors.TextSecondary
                )
            }
            return@Box
        }

        if (uiState.homeRows.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
            ) {
                Text(
                    text = "No catalog items loaded yet",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Check your internet connection or sync Gist / Xtream / Stalker sources in Settings.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TvColors.TextSecondary
                )
                Spacer(Modifier.height(20.dp))
                TvActionButton(
                    text = "Retry Feed",
                    icon = Icons.Rounded.Refresh,
                    isPrimary = true,
                    onClick = onRetryHome
                )
            }
            return@Box
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 44.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (spotlight != null) {
                item(key = "hero_stage") {
                    TvHeroStage(
                        item = spotlight,
                        inWatchlist = inWatchlist,
                        activeSourceCount = uiState.activeSourceCount,
                        playButtonFocusRequester = playButtonFocusRequester,
                        onPlayNow = { onPlayNow(spotlight) },
                        onOpenDetails = { onOpenDetails(spotlight) },
                        onToggleWatchlist = { onToggleWatchlist(spotlight) }
                    )
                }
            }

            if (uiState.continueWatching.isNotEmpty()) {
                item(key = "row_continue_watching") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvRowHeader(title = "Continue Watching")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(uiState.continueWatching, key = { "cw_${it.mediaItem.id}" }) { cw ->
                                TvContinueWatchingCard(
                                    item = cw,
                                    onClick = { onResumeContinueWatching(cw) },
                                    onFocused = { onSpotlightChanged(cw.mediaItem) }
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.watchlist.isNotEmpty()) {
                item(key = "row_my_list") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvRowHeader(title = "My List")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(uiState.watchlist, key = { "wl_${it.id}" }) { item ->
                                TvPosterCard(
                                    item = item,
                                    onClick = { onOpenDetails(item) },
                                    onFocused = { onSpotlightChanged(item) }
                                )
                            }
                        }
                    }
                }
            }

            items(uiState.homeRows, key = { it.id }) { row ->
                TvCatalogCarouselRow(
                    row = row,
                    onItemClick = onOpenDetails,
                    onItemFocused = onSpotlightChanged
                )
            }
        }
    }
}

@Composable
private fun TvHeroStage(
    item: MediaItem,
    inWatchlist: Boolean,
    activeSourceCount: Int,
    playButtonFocusRequester: FocusRequester,
    onPlayNow: () -> Unit,
    onOpenDetails: () -> Unit,
    onToggleWatchlist: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(352.dp)
            .testTag("tv_hero_stage")
    ) {
        TvAsyncImage(
            url = item.backdropUrl ?: item.posterUrl,
            contentDescription = item.title,
            widthPx = 1280,
            heightPx = 720,
            fallbackResId = R.drawable.img_hero_fallback,
            modifier = Modifier.fillMaxSize()
        )

        // Left cinematic gradient for crisp title legibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xF5141414),
                            0.42f to Color(0xD8141414),
                            0.74f to Color(0x55141414),
                            1.0f to Color.Transparent
                        )
                    )
                )
        )

        // Bottom blend into dark obsidian feed
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0x44141414),
                            0.55f to Color.Transparent,
                            0.85f to Color(0xCC141414),
                            1.0f to TvColors.Background
                        )
                    )
                )
        )

        // Top right source status pill
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 20.dp, end = 32.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xB8141414))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(
                text = "NETFLIX PRO TV  •  $activeSourceCount SOURCES READY",
                style = MaterialTheme.typography.labelSmall,
                color = TvColors.MatchGreen
            )
        }

        Column(
            verticalArrangement = Arrangement.Bottom,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.62f)
                .padding(start = 32.dp, bottom = 22.dp, top = 24.dp)
        ) {
            val genres = CatalogTaxonomy.namesFor(item.genreIds)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${item.matchPercent}% Match",
                    style = MaterialTheme.typography.labelLarge,
                    color = TvColors.MatchGreen
                )
                if (item.releaseYear.isNotBlank()) {
                    Text(
                        text = item.releaseYear,
                        style = MaterialTheme.typography.labelLarge,
                        color = TvColors.TextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(TvColors.SurfaceElevated)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.mediaType.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
                if (genres.isNotEmpty()) {
                    Text(
                        text = genres.joinToString(" • "),
                        style = MaterialTheme.typography.labelMedium,
                        color = TvColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = item.title,
                style = MaterialTheme.typography.displayMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (item.overview.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.overview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvActionButton(
                    text = "Play Now",
                    icon = Icons.Rounded.PlayArrow,
                    isPrimary = true,
                    focusRequester = playButtonFocusRequester,
                    onClick = onPlayNow,
                    testTagName = "tv_hero_play_button"
                )
                TvActionButton(
                    text = "More Info",
                    icon = Icons.Rounded.Info,
                    isPrimary = false,
                    onClick = onOpenDetails,
                    testTagName = "tv_hero_details_button"
                )
                TvActionButton(
                    text = if (inWatchlist) "In My List" else "My List",
                    icon = if (inWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                    isPrimary = false,
                    onClick = onToggleWatchlist,
                    testTagName = "tv_hero_watchlist_button"
                )
            }
        }
    }
}

@Composable
private fun TvRowHeader(title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 32.dp)
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(TvColors.NetflixRed)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}

@Composable
private fun TvCatalogCarouselRow(
    row: CatalogRow,
    onItemClick: (MediaItem) -> Unit,
    onItemFocused: (MediaItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TvRowHeader(title = row.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (row.style) {
                CatalogRowStyle.CINEMA_WIDE -> {
                    items(row.items, key = { "${row.id}_${it.id}" }) { item ->
                        TvWideCard(
                            item = item,
                            onClick = { onItemClick(item) },
                            onFocused = { onItemFocused(item) }
                        )
                    }
                }
                CatalogRowStyle.TOP_10_NUMBERED -> {
                    itemsIndexed(row.items.take(10), key = { idx, item -> "${row.id}_${idx}_${item.id}" }) { index, item ->
                        TvTop10Card(
                            rank = index + 1,
                            item = item,
                            onClick = { onItemClick(item) },
                            onFocused = { onItemFocused(item) }
                        )
                    }
                }
                else -> {
                    items(row.items, key = { "${row.id}_${it.id}" }) { item ->
                        TvPosterCard(
                            item = item,
                            showNewBadge = row.showNewBadge,
                            onClick = { onItemClick(item) },
                            onFocused = { onItemFocused(item) }
                        )
                    }
                }
            }
        }
    }
}
