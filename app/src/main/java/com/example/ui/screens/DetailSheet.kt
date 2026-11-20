package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixDivider
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixSurfaceVariant
import com.example.ui.theme.NetflixTextMuted
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import com.example.ui.viewmodel.DetailSheetState

/**
 * Dedicated Netflix Pro Mobile Detail Screen.
 * Clicking "Watch Now" or selecting an episode NEVER dumps a raw source list here —
 * it triggers automatic multi-source stream resolution and launches the Media Player directly.
 */
@Composable
fun DetailSheetScreen(
    state: DetailSheetState,
    inWatchlist: Boolean,
    onClose: () -> Unit,
    onWatchNow: (MediaItem, EpisodeInfo?, List<EpisodeInfo>) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onSelectSeason: (Int) -> Unit,
    onOpenSettings: () -> Unit
) {
    val item = state.item ?: return
    val details = state.details

    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixBackground)
            .navigationBarsPadding()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            // Hero Backdrop Header
            item(key = "detail_backdrop") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(item.backdropUrl ?: item.posterUrl)
                            .crossfade(true)
                            .error(R.drawable.img_hero_fallback)
                            .placeholder(R.drawable.img_hero_fallback)
                            .build(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.65f),
                                        Color.Transparent,
                                        NetflixBackground.copy(alpha = 0.85f),
                                        NetflixBackground
                                    )
                                )
                            )
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(8.dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                }
            }

            // Title, Metadata & Direct "Watch Now" CTA
            item(key = "detail_info") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = NetflixTextPrimary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${item.matchPercent}% Match",
                            style = MaterialTheme.typography.labelLarge,
                            color = NetflixMatchGreen,
                            fontWeight = FontWeight.Bold
                        )
                        if (item.releaseYear.isNotBlank()) {
                            Text(
                                text = item.releaseYear,
                                style = MaterialTheme.typography.labelLarge,
                                color = NetflixTextSecondary
                            )
                        }
                        if ((details?.runtimeMinutes ?: 0) > 0) {
                            val mins = details!!.runtimeMinutes
                            val fmt = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
                            Text(
                                text = fmt,
                                style = MaterialTheme.typography.labelLarge,
                                color = NetflixTextSecondary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(NetflixSurfaceVariant)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "HD",
                                style = MaterialTheme.typography.labelSmall,
                                color = NetflixTextPrimary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Direct "Watch Now" button -> Auto Stream Resolver -> Mobile Media Player
                    val primaryEpisode = if (item.mediaType == MediaType.SERIES) {
                        state.episodes.firstOrNull()
                    } else null

                    Button(
                        onClick = { onWatchNow(item, primaryEpisode, state.episodes) },
                        enabled = !state.isResolvingStream,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NetflixRed,
                            contentColor = Color.White,
                            disabledContainerColor = NetflixRed.copy(alpha = 0.6f)
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("detail_watch_now_button")
                    ) {
                        if (state.isResolvingStream) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = state.resolutionStatus.ifBlank { "Resolving best stream…" },
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (item.mediaType == MediaType.SERIES && primaryEpisode != null) {
                                    "Watch Now • S${primaryEpisode.seasonNumber} E${primaryEpisode.episodeNumber}"
                                } else {
                                    "Watch Now"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { onToggleWatchlist(item) },
                        border = BorderStroke(1.dp, if (inWatchlist) NetflixMatchGreen else NetflixDivider),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("detail_watchlist_button")
                    ) {
                        Icon(
                            imageVector = if (inWatchlist) Icons.Default.Check else Icons.Default.Add,
                            contentDescription = null,
                            tint = if (inWatchlist) NetflixMatchGreen else NetflixTextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (inWatchlist) "In My Watchlist" else "Add to My Watchlist",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (inWatchlist) NetflixMatchGreen else NetflixTextPrimary
                        )
                    }

                    // Stream resolution failure hint with direct shortcut to Settings
                    if (!state.resolutionError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = NetflixSurface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.6f))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = state.resolutionError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NetflixTextPrimary
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = onOpenSettings,
                                    border = BorderStroke(1.dp, NetflixRed),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("detail_error_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = null,
                                        tint = NetflixRed,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Manage Gist & Sources",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = NetflixRed
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (item.overview.isNotBlank()) {
                        Text(
                            text = item.overview,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NetflixTextPrimary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    if (details != null && details.genres.isNotEmpty()) {
                        Text(
                            text = "Genres: ${details.genres.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NetflixTextSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    if (details != null && details.cast.isNotEmpty()) {
                        Text(
                            text = "Cast: ${details.cast.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NetflixTextMuted
                        )
                    }
                }
            }

            // Series Seasons & Episodes Section
            if (item.mediaType == MediaType.SERIES) {
                val seasons = details?.seasons.orEmpty()
                if (seasons.isNotEmpty()) {
                    item(key = "seasons_selector") {
                        Column(modifier = Modifier.padding(top = 20.dp)) {
                            Text(
                                text = "Episodes",
                                style = MaterialTheme.typography.titleLarge,
                                color = NetflixTextPrimary,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(seasons, key = { "s_${it.seasonNumber}" }) { season ->
                                    val selected = season.seasonNumber == state.selectedSeason
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectSeason(season.seasonNumber) },
                                        label = { Text("Season ${season.seasonNumber}") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = NetflixRed,
                                            selectedLabelColor = Color.White,
                                            containerColor = NetflixSurface,
                                            labelColor = NetflixTextSecondary
                                        ),
                                        border = null,
                                        modifier = Modifier.testTag("season_chip_${season.seasonNumber}")
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }

                if (state.isLoadingEpisodes) {
                    item(key = "episodes_loading") {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                        ) {
                            CircularProgressIndicator(color = NetflixRed, modifier = Modifier.size(28.dp))
                        }
                    }
                } else {
                    items(state.episodes, key = { it.id }) { ep ->
                        EpisodeListRow(
                            episode = ep,
                            fallbackBackdrop = item.backdropUrl ?: item.posterUrl,
                            onClick = { onWatchNow(item, ep, state.episodes) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeListRow(
    episode: EpisodeInfo,
    fallbackBackdrop: String?,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("episode_row_s${episode.seasonNumber}e${episode.episodeNumber}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(126.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(NetflixSurfaceVariant)
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(episode.stillUrl ?: fallbackBackdrop)
                        .crossfade(true)
                        .error(R.drawable.img_hero_fallback)
                        .placeholder(R.drawable.img_hero_fallback)
                        .build(),
                    contentDescription = episode.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play episode",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${episode.episodeNumber}. ${episode.title}",
                    style = MaterialTheme.typography.titleSmall,
                    color = NetflixTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (episode.runtimeMinutes > 0) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${episode.runtimeMinutes}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = NetflixTextMuted
                    )
                }
            }
        }

        if (episode.overview.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = episode.overview,
                style = MaterialTheme.typography.bodySmall,
                color = NetflixTextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
