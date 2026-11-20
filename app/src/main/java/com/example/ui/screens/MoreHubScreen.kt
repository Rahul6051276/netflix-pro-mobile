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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.unit.dp
import com.example.data.model.CatalogTaxonomy
import com.example.data.model.GenreCategory
import com.example.data.remote.TmdbConfig
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixDivider
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary

/**
 * Clean, focused "More" hub containing Sources & Settings access, engine health status,
 * and Genre browsing (OTT Platforms now live directly on the Home screen).
 */
@Composable
fun MoreHubScreen(
    activeGistCount: Int,
    savedIndividualCount: Int,
    onOpenSettings: () -> Unit,
    onSelectGenre: (GenreCategory) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixBackground)
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Text(
                text = "MORE & GENRES",
                style = MaterialTheme.typography.headlineLarge,
                color = NetflixTextPrimary
            )
        }

        // Sources & Gist Settings Card
        item {
            Surface(
                color = NetflixSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenSettings)
                    .testTag("more_open_settings_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(NetflixRed.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Sources & Settings",
                            tint = NetflixRed,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sources, Gist & App Settings",
                            style = MaterialTheme.typography.titleMedium,
                            color = NetflixTextPrimary
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "Gist ($activeGistCount) • Saved Custom ($savedIndividualCount) • TMDB: ${if (TmdbConfig.isConfigured) "Active" else "Fallback Mode"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NetflixTextSecondary
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = NetflixTextSecondary
                    )
                }
            }
        }

        // Engine Status Summary Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    label = "TMDB",
                    active = TmdbConfig.isConfigured,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    label = "GIST",
                    active = activeGistCount > 0,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    label = "CUSTOM",
                    active = savedIndividualCount > 0,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Genres Grid (2 columns)
        item {
            Text(
                text = "Browse by Genre",
                style = MaterialTheme.typography.titleLarge,
                color = NetflixTextPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CatalogTaxonomy.genres.chunked(2).forEach { rowGenres ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowGenres.forEach { genre ->
                            val accent = Color(genre.accentHex)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                NetflixSurface,
                                                accent.copy(alpha = 0.28f)
                                            )
                                        )
                                    )
                                    .clickable { onSelectGenre(genre) }
                                    .padding(horizontal = 14.dp)
                                    .testTag("genre_card_${genre.id}"),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = genre.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = NetflixTextPrimary
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(accent)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatusPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        color = NetflixSurface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (active) NetflixMatchGreen.copy(alpha = 0.4f) else NetflixDivider),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.CloudDone,
                contentDescription = null,
                tint = if (active) NetflixMatchGreen else NetflixGold,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) NetflixTextPrimary else NetflixTextSecondary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
