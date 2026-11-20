package com.netflixpro.tv.ui.screens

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.ui.components.TvFilterChip
import com.netflixpro.tv.ui.components.TvPosterCard
import com.netflixpro.tv.ui.theme.TvColors

private val TvKeyboardKeys = listOf(
    "A", "B", "C", "D", "E", "F",
    "G", "H", "I", "J", "K", "L",
    "M", "N", "O", "P", "Q", "R",
    "S", "T", "U", "V", "W", "X",
    "Y", "Z", "1", "2", "3", "4",
    "5", "6", "7", "8", "9", "0"
)

private val QuickQueries = listOf("Pushpa", "Jawan", "Animal", "Mirzapur", "Avengers", "Salaar")

@Composable
fun TvSearchScreen(
    query: String,
    results: List<MediaItem>,
    isSearching: Boolean,
    onQueryChanged: (String) -> Unit,
    onOpenDetails: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(horizontal = 28.dp, vertical = 22.dp)
            .testTag("tv_search_screen")
    ) {
        // Left D-Pad On-Screen Keyboard & Input Panel
        Column(
            modifier = Modifier
                .width(340.dp)
                .fillMaxHeight()
                .padding(end = 22.dp)
        ) {
            Text(
                text = "SEARCH",
                style = MaterialTheme.typography.displayMedium,
                color = Color.White
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChanged,
                singleLine = true,
                placeholder = { Text("Search movies, series, actors…", color = TvColors.TextMuted) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = TvColors.NetflixRed)
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = TvColors.SubtleBorder,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = TvColors.Surface,
                    unfocusedContainerColor = TvColors.Surface,
                    cursorColor = TvColors.NetflixRed
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_search_input")
            )

            Spacer(Modifier.height(12.dp))

            // Space, Backspace, Clear action row
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                TvKeyButton(
                    label = "SPACE",
                    modifier = Modifier.weight(1.2f),
                    onClick = { onQueryChanged("$query ") }
                ) {
                    Icon(Icons.Rounded.SpaceBar, contentDescription = "Space", modifier = Modifier.size(18.dp))
                }
                TvKeyButton(
                    label = "DEL",
                    modifier = Modifier.weight(1f),
                    onClick = { if (query.isNotEmpty()) onQueryChanged(query.dropLast(1)) }
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                }
                TvKeyButton(
                    label = "CLEAR",
                    modifier = Modifier.weight(1f),
                    onClick = { onQueryChanged("") }
                ) {
                    Icon(Icons.Rounded.Clear, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            // 6x6 Remote Keypad Grid
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(TvKeyboardKeys, key = { it }) { char ->
                    TvKeyButton(
                        label = char,
                        onClick = { onQueryChanged(query + char.lowercase()) }
                    )
                }
            }
        }

        // Right Results Column
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(QuickQueries, key = { it }) { chip ->
                    TvFilterChip(
                        label = chip,
                        selected = query.equals(chip, ignoreCase = true),
                        onClick = { onQueryChanged(chip) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            when {
                isSearching -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        CircularProgressIndicator(color = TvColors.NetflixRed)
                    }
                }
                query.trim().length < 2 -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Text(
                            text = "Use the D-Pad keypad or quick tags above to search movies & web series.",
                            style = MaterialTheme.typography.titleMedium,
                            color = TvColors.TextSecondary
                        )
                    }
                }
                results.isEmpty() -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Text(
                            text = "No results found for \"$query\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = TvColors.TextSecondary
                        )
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 148.dp),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(results, key = { it.id }) { item ->
                            TvPosterCard(
                                item = item,
                                onClick = { onOpenDetails(item) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvKeyButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(8.dp),
        color = if (isFocused) Color.White else TvColors.Surface,
        contentColor = if (isFocused) Color(0xFF141414) else Color.White,
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = if (isFocused) TvColors.NetflixRed else TvColors.SubtleBorder
        ),
        modifier = modifier
            .height(48.dp)
            .testTag("tv_key_${label.lowercase()}")
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon != null) {
                icon()
            } else {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
