package com.netflixpro.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.ui.components.TvFilterChip
import com.netflixpro.tv.ui.components.TvPosterCard
import com.netflixpro.tv.ui.theme.TvColors
import com.netflixpro.tv.ui.viewmodel.TvCatalogFilter

@Composable
fun TvCatalogGridScreen(
    screenTitle: String,
    subtitle: String,
    filters: List<TvCatalogFilter>,
    selectedFilterId: String,
    items: List<MediaItem>,
    isLoading: Boolean,
    onSelectFilter: (String) -> Unit,
    onOpenDetails: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(top = 24.dp)
            .testTag("tv_catalog_${screenTitle.lowercase()}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 32.dp)) {
            Text(
                text = screenTitle,
                style = MaterialTheme.typography.displayMedium,
                color = Color.White
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = TvColors.TextSecondary
            )
        }

        Spacer(Modifier.height(14.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(filters, key = { it.id }) { filter ->
                TvFilterChip(
                    label = filter.label,
                    selected = filter.id == selectedFilterId,
                    onClick = { onSelectFilter(filter.id) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (isLoading && items.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                CircularProgressIndicator(
                    color = TvColors.NetflixRed,
                    modifier = Modifier.size(40.dp)
                )
            }
        } else if (items.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = "No titles available for this category.",
                    style = MaterialTheme.typography.titleMedium,
                    color = TvColors.TextSecondary
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items, key = { it.id }) { media ->
                    TvPosterCard(
                        item = media,
                        onClick = { onOpenDetails(media) }
                    )
                }
            }
        }
    }
}
