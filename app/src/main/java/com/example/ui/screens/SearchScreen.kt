package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.ui.components.NetflixPosterCard
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixDivider
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixSurfaceVariant
import com.example.ui.theme.NetflixTextMuted
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import com.example.ui.viewmodel.SearchUiState

private val quickSearchSuggestions = listOf(
    "Action", "Hindi", "Thriller", "Mirzapur", "Sci-Fi", "Anime", "Crime", "Comedy"
)

@Composable
fun SearchScreen(
    searchState: SearchUiState,
    suggestedItems: List<MediaItem>,
    onQueryChange: (String) -> Unit,
    onTypeFilterChange: (MediaType?) -> Unit,
    onOpenDetails: (MediaItem) -> Unit
) {
    val displayedResults = searchState.results.filter { item ->
        searchState.selectedTypeFilter == null || item.mediaType == searchState.selectedTypeFilter
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NetflixBackground)
            .statusBarsPadding()
    ) {
        Text(
            text = "SEARCH",
            style = MaterialTheme.typography.headlineLarge,
            color = NetflixTextPrimary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )

        OutlinedTextField(
            value = searchState.query,
            onValueChange = onQueryChange,
            placeholder = {
                Text(
                    text = "Search movies, web series, Hindi hits…",
                    color = NetflixTextMuted
                )
            },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = NetflixTextSecondary)
            },
            trailingIcon = {
                if (searchState.query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.testTag("clear_search_button")
                    ) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear search", tint = NetflixTextSecondary)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = NetflixSurfaceVariant,
                unfocusedContainerColor = NetflixSurface,
                focusedBorderColor = NetflixRed,
                unfocusedBorderColor = NetflixDivider,
                focusedTextColor = NetflixTextPrimary,
                unfocusedTextColor = NetflixTextPrimary,
                cursorColor = NetflixRed
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("search_input_field")
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Filter Chips (All / Movies / Web Series)
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(null to "All", MediaType.MOVIE to "Movies", MediaType.SERIES to "Web Series").forEach { (type, label) ->
                val selected = searchState.selectedTypeFilter == type
                FilterChip(
                    selected = selected,
                    onClick = { onTypeFilterChange(type) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NetflixRed,
                        selectedLabelColor = Color.White,
                        containerColor = NetflixSurface,
                        labelColor = NetflixTextSecondary
                    ),
                    border = null,
                    modifier = Modifier.testTag("search_filter_${label.lowercase().replace(" ", "_")}")
                )
            }
        }

        if (searchState.query.isBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(quickSearchSuggestions) { chip ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(NetflixSurfaceVariant)
                            .clickable { onQueryChange(chip) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = chip,
                            style = MaterialTheme.typography.labelMedium,
                            color = NetflixTextPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Popular Searches",
                style = MaterialTheme.typography.titleMedium,
                color = NetflixTextPrimary,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))

            val filteredSuggestions = suggestedItems.filter {
                searchState.selectedTypeFilter == null || it.mediaType == searchState.selectedTypeFilter
            }
            if (filteredSuggestions.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize().padding(32.dp)
                ) {
                    Text(
                        text = "Type a movie or web series name to search across TMDB and active sources.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NetflixTextSecondary
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredSuggestions.take(24), key = { "sug_${it.id}" }) { item ->
                        NetflixPosterCard(item = item, onClick = { onOpenDetails(item) })
                    }
                }
            }
        } else if (searchState.isSearching) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                CircularProgressIndicator(color = NetflixRed, modifier = Modifier.size(36.dp))
            }
        } else if (displayedResults.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().padding(32.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No results for \"${searchState.query}\"",
                        style = MaterialTheme.typography.titleMedium,
                        color = NetflixTextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Try another title or switch the All / Movies / Web Series filter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NetflixTextSecondary
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(displayedResults, key = { "res_${it.id}" }) { item ->
                    NetflixPosterCard(item = item, onClick = { onOpenDetails(item) })
                }
            }
        }
    }
}
