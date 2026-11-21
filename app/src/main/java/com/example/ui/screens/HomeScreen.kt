package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CatalogRow
import com.example.data.model.CatalogRowStyle
import com.example.data.model.CatalogTaxonomy
import com.example.data.model.ContinueWatchingItem
import com.example.data.model.MediaItem
import com.example.data.model.OttPlatform
import com.example.ui.components.CinemaWideCard
import com.example.ui.components.CircularPreviewCard
import com.example.ui.components.ContinueWatchingCard
import com.example.ui.components.HeroBannerSlider
import com.example.ui.components.NetflixPosterCard
import com.example.ui.components.NetflixTopHeader
import com.example.ui.components.TmdbMissingFallbackBanner
import com.example.ui.components.Top10RankedPosterCard
import com.example.ui.theme.BebasNeueFontFamily
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixBlue
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixPurple
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixTextMuted
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import com.example.ui.viewmodel.HomeUiState

private val previewRingPalettes = listOf(
    listOf(NetflixRed, NetflixGold),
    listOf(NetflixMatchGreen, NetflixBlue),
    listOf(NetflixPurple, NetflixRed),
    listOf(NetflixGold, NetflixRed),
    listOf(NetflixBlue, NetflixPurple)
)

private val postHubOttRowIds = setOf(
    "ott_hotstar",
    "ott_jiocinema",
    "ott_sonyliv",
    "ott_zee5",
    "ott_mxplayer",
    "ott_appletv",
    "ott_max"
)

@Composable
fun HomeScreen(
    homeState: HomeUiState,
    continueWatching: List<ContinueWatchingItem>,
    watchlistIds: Set<String>,
    onWatchNow: (MediaItem) -> Unit,
    onOpenDetails: (MediaItem) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onRemoveContinueWatching: (String) -> Unit,
    onSeeAllRow: (CatalogRow) -> Unit,
    onSelectOttPlatform: (OttPlatform) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onRefresh: () -> Unit
) {
    val primaryRows = homeState.rows.filter { it.id !in postHubOttRowIds }
    val additionalOttRows = homeState.rows.filter { it.id in postHubOttRowIds }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixBackground)
    ) {
        if (homeState.isLoading && homeState.rows.isEmpty() && homeState.heroItems.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = NetflixRed, strokeWidth = 3.dp)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Curating your Netflix Pro catalog…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NetflixTextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // 1. Auto-Sliding Hero Banner Showcase
                item(key = "hero_slider") {
                    HeroBannerSlider(
                        items = homeState.heroItems,
                        watchlistIds = watchlistIds,
                        onWatchNow = onWatchNow,
                        onToggleWatchlist = onToggleWatchlist,
                        onInfoClick = onOpenDetails
                    )
                }

                // 2. Safe TMDB Empty Fallback Banner
                if (!homeState.tmdbConfigured || homeState.usingSourceFallback) {
                    item(key = "tmdb_fallback_banner") {
                        TmdbMissingFallbackBanner(
                            activeSourceCount = homeState.activeSourceCount,
                            onOpenSettings = onSettingsClick
                        )
                    }
                }

                // 3. Circular Previews Row
                if (homeState.previewItems.isNotEmpty()) {
                    item(key = "previews_row") {
                        Column {
                            Text(
                                text = "Previews",
                                style = MaterialTheme.typography.titleLarge,
                                color = NetflixTextPrimary,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(
                                    items = homeState.previewItems,
                                    key = { _, item -> "prev_${item.id}" }
                                ) { idx, item ->
                                    CircularPreviewCard(
                                        item = item,
                                        ringColors = previewRingPalettes[idx % previewRingPalettes.size],
                                        onClick = { onOpenDetails(item) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Continue Watching Row (shown when non-empty)
                if (continueWatching.isNotEmpty()) {
                    item(key = "continue_watching_row") {
                        Column {
                            Text(
                                text = "Continue Watching",
                                style = MaterialTheme.typography.titleLarge,
                                color = NetflixTextPrimary,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    items = continueWatching,
                                    key = { "cw_${it.mediaItem.id}" }
                                ) { cw ->
                                    ContinueWatchingCard(
                                        cwItem = cw,
                                        onResume = { onWatchNow(cw.mediaItem) },
                                        onInfo = { onOpenDetails(cw.mediaItem) },
                                        onRemove = { onRemoveContinueWatching(cw.mediaItem.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Primary Curated Catalog Rows (Bollywood Latest -> Trending Hindi Web Series)
                items(
                    items = primaryRows,
                    key = { row -> row.id }
                ) { row ->
                    CuratedCatalogRowSection(
                        row = row,
                        onOpenDetails = onOpenDetails,
                        onSeeAllRow = onSeeAllRow
                    )
                }

                // 6. OTT Platforms Quick-Browse Hub directly on Home Screen
                item(key = "home_ott_platforms_hub") {
                    HomeOttPlatformsStrip(
                        platforms = CatalogTaxonomy.ottPlatforms,
                        onSelectPlatform = onSelectOttPlatform
                    )
                }

                // 7. Additional OTT Platform Curated Rows directly on Home
                items(
                    items = additionalOttRows,
                    key = { row -> row.id }
                ) { row ->
                    CuratedCatalogRowSection(
                        row = row,
                        onOpenDetails = onOpenDetails,
                        onSeeAllRow = onSeeAllRow
                    )
                }

                // Empty state when both TMDB key is missing and no source items were fetched yet
                if (homeState.rows.isEmpty() && !homeState.isLoading) {
                    item(key = "empty_sources_hint") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "No catalog items loaded yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = NetflixTextPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Sync your Gist URL or add an Xtream IPTV, Stalker Portal, or Stremio Addon in Settings to start streaming immediately.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NetflixTextSecondary
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onRefresh,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NetflixRed,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("home_retry_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Reload Catalog")
                            }
                        }
                    }
                }
            }
        }

        // Translucent floating centered "NETFLIX PRO" top header with search icon
        NetflixTopHeader(
            onSearchClick = onSearchClick,
            onSettingsClick = onSettingsClick,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun CuratedCatalogRowSection(
    row: CatalogRow,
    onOpenDetails: (MediaItem) -> Unit,
    onSeeAllRow: (CatalogRow) -> Unit
) {
    Column {
        // Curated Editorial Header (optional subtle eyebrow + bold white title + sleek See All pill)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                if (!row.eyebrow.isNullOrBlank()) {
                    Text(
                        text = row.eyebrow,
                        style = MaterialTheme.typography.labelSmall,
                        color = NetflixRed,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = NetflixTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .clickable { onSeeAllRow(row) }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("see_all_${row.id}")
            ) {
                Text(
                    text = "See All",
                    style = MaterialTheme.typography.labelMedium,
                    color = NetflixTextSecondary,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "See All ${row.title}",
                    tint = NetflixRed,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (row.style) {
            CatalogRowStyle.TOP_10_NUMBERED -> {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = row.items.take(10),
                        key = { _, item -> "${row.id}_${item.id}" }
                    ) { index, item ->
                        Top10RankedPosterCard(
                            rank = index + 1,
                            item = item,
                            onClick = { onOpenDetails(item) }
                        )
                    }
                }
            }

            CatalogRowStyle.CINEMA_WIDE -> {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = row.items,
                        key = { item -> "${row.id}_${item.id}" }
                    ) { item ->
                        CinemaWideCard(
                            item = item,
                            onClick = { onOpenDetails(item) }
                        )
                    }
                }
            }

            CatalogRowStyle.SPOTLIGHT_TALL -> {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = row.items,
                        key = { item -> "${row.id}_${item.id}" }
                    ) { item ->
                        NetflixPosterCard(
                            item = item,
                            onClick = { onOpenDetails(item) },
                            aspectRatio = 0.63f,
                            showNewBadge = row.showNewBadge,
                            showOriginalMonogram = true,
                            showGridCaption = false,
                            modifier = Modifier.width(142.dp)
                        )
                    }
                }
            }

            CatalogRowStyle.STANDARD_POSTER -> {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = row.items,
                        key = { item -> "${row.id}_${item.id}" }
                    ) { item ->
                        NetflixPosterCard(
                            item = item,
                            onClick = { onOpenDetails(item) },
                            aspectRatio = 0.67f,
                            showNewBadge = row.showNewBadge,
                            showOriginalMonogram = false,
                            showGridCaption = false,
                            modifier = Modifier.width(116.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeOttPlatformsStrip(
    platforms: List<OttPlatform>,
    onSelectPlatform: (OttPlatform) -> Unit
) {
    Column(modifier = Modifier.testTag("home_ott_hub")) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = "STREAMING NETWORKS",
                style = MaterialTheme.typography.labelSmall,
                color = NetflixRed,
                letterSpacing = 1.6.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Explore OTT Platforms",
                style = MaterialTheme.typography.titleLarge,
                color = NetflixTextPrimary
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(platforms, key = { "home_ott_${it.id}" }) { platform ->
                val accent = Color(platform.accentHex)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NetflixSurface,
                    border = BorderStroke(0.8.dp, accent.copy(alpha = 0.50f)),
                    modifier = Modifier
                        .width(164.dp)
                        .height(64.dp)
                        .clickable { onSelectPlatform(platform) }
                        .testTag("home_ott_card_${platform.id}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        accent.copy(alpha = 0.28f),
                                        NetflixSurface
                                    )
                                )
                            )
                            .padding(horizontal = 12.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent)
                        ) {
                            Text(
                                text = platform.shortBadge,
                                fontFamily = BebasNeueFontFamily,
                                fontSize = 15.sp,
                                color = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = platform.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = NetflixTextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Browse All",
                                style = MaterialTheme.typography.labelSmall,
                                color = NetflixTextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}
