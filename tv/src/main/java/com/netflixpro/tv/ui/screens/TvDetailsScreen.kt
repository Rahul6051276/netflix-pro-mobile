package com.netflixpro.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netflixpro.tv.R
import com.netflixpro.tv.data.model.EpisodeInfo
import com.netflixpro.tv.data.model.MediaDetails
import com.netflixpro.tv.data.model.MediaType
import com.netflixpro.tv.ui.components.TvActionButton
import com.netflixpro.tv.ui.components.TvAsyncImage
import com.netflixpro.tv.ui.components.TvFilterChip
import com.netflixpro.tv.ui.theme.TvColors

@Composable
fun TvDetailsScreen(
    details: MediaDetails,
    inWatchlist: Boolean,
    selectedSeasonNumber: Int,
    seasonEpisodes: List<EpisodeInfo>,
    isLoadingEpisodes: Boolean,
    onPlayMovieOrFirstEpisode: () -> Unit,
    onPlayEpisode: (EpisodeInfo) -> Unit,
    onSelectSeason: (Int) -> Unit,
    onToggleWatchlist: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val item = details.item
    val playFocusRequester = remember { FocusRequester() }

    LaunchedEffect(item.id) {
        runCatching { playFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .testTag("tv_details_screen")
    ) {
        TvAsyncImage(
            url = item.backdropUrl ?: item.posterUrl,
            contentDescription = item.title,
            widthPx = 1280,
            heightPx = 720,
            fallbackResId = R.drawable.img_hero_fallback,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xF8101012),
                            0.55f to Color(0xE0101012),
                            1.0f to Color(0x88101012)
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0x66101012), Color.Transparent, Color(0xF2141414))
                    )
                )
        )

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 42.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "details_header") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .width(196.dp)
                            .height(292.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(TvColors.Surface)
                    ) {
                        TvAsyncImage(
                            url = item.posterUrl ?: item.backdropUrl,
                            contentDescription = item.title,
                            widthPx = 392,
                            heightPx = 584,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.displayLarge,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (details.tagline.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = details.tagline,
                                style = MaterialTheme.typography.titleMedium,
                                color = TvColors.NetflixRed
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "${item.matchPercent}% Match",
                                style = MaterialTheme.typography.titleMedium,
                                color = TvColors.MatchGreen
                            )
                            if (item.releaseYear.isNotBlank()) {
                                Text(
                                    text = item.releaseYear,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TvColors.TextSecondary
                                )
                            }
                            if (details.runtimeMinutes > 0) {
                                val hrs = details.runtimeMinutes / 60
                                val mins = details.runtimeMinutes % 60
                                val rt = if (hrs > 0) "${hrs}h ${mins}m" else "${mins}m"
                                Text(
                                    text = rt,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TvColors.TextSecondary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(TvColors.SurfaceElevated)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = item.mediaType.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }

                        if (details.genres.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = details.genres.joinToString("  •  "),
                                style = MaterialTheme.typography.labelLarge,
                                color = TvColors.TextSecondary
                            )
                        }

                        if (item.overview.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = item.overview,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TvColors.TextPrimary.copy(alpha = 0.92f),
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (details.cast.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Starring: ${details.cast.joinToString(", ")}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TvColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.height(22.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            TvActionButton(
                                text = if (item.mediaType == MediaType.SERIES) "Play S${selectedSeasonNumber}E1" else "Watch Now",
                                icon = Icons.Rounded.PlayArrow,
                                isPrimary = true,
                                focusRequester = playFocusRequester,
                                onClick = onPlayMovieOrFirstEpisode,
                                testTagName = "tv_details_watch_now"
                            )
                            TvActionButton(
                                text = if (inWatchlist) "In My List" else "Add to My List",
                                icon = if (inWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                                isPrimary = false,
                                onClick = onToggleWatchlist,
                                testTagName = "tv_details_watchlist"
                            )
                            TvActionButton(
                                text = "Back",
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                isPrimary = false,
                                onClick = onBack,
                                testTagName = "tv_details_back"
                            )
                        }
                    }
                }
            }

            if (item.mediaType == MediaType.SERIES && details.seasons.isNotEmpty()) {
                item(key = "seasons_strip") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "SEASONS & EPISODES",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(details.seasons, key = { it.seasonNumber }) { season ->
                                TvFilterChip(
                                    label = season.name.ifBlank { "Season ${season.seasonNumber}" },
                                    selected = season.seasonNumber == selectedSeasonNumber,
                                    onClick = { onSelectSeason(season.seasonNumber) }
                                )
                            }
                        }
                    }
                }

                item(key = "episodes_row") {
                    if (isLoadingEpisodes) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 18.dp)
                        ) {
                            CircularProgressIndicator(
                                color = TvColors.NetflixRed,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "Loading Season $selectedSeasonNumber episodes…",
                                style = MaterialTheme.typography.bodyLarge,
                                color = TvColors.TextSecondary
                            )
                        }
                    } else if (seasonEpisodes.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(seasonEpisodes, key = { it.id }) { ep ->
                                TvEpisodeCard(
                                    episode = ep,
                                    fallbackBackdrop = item.backdropUrl ?: item.posterUrl,
                                    onClick = { onPlayEpisode(ep) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvEpisodeCard(
    episode: EpisodeInfo,
    fallbackBackdrop: String?,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "ep_scale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = if (isFocused) TvColors.SurfaceElevated else TvColors.Surface,
        border = BorderStroke(
            width = if (isFocused) 3.dp else 1.dp,
            color = if (isFocused) Color.White else TvColors.SubtleBorder
        ),
        modifier = Modifier
            .width(270.dp)
            .scale(scale)
            .testTag("tv_episode_${episode.seasonNumber}_${episode.episodeNumber}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(142.dp)
            ) {
                TvAsyncImage(
                    url = episode.stillUrl ?: fallbackBackdrop,
                    contentDescription = episode.title,
                    widthPx = 540,
                    heightPx = 284,
                    fallbackResId = R.drawable.img_hero_fallback,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(TvColors.NetflixRed)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "S${episode.seasonNumber} E${episode.episodeNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
                if (isFocused) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(TvColors.NetflixRed.copy(alpha = 0.92f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play episode",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (episode.overview.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = episode.overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TvColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
