package com.netflixpro.tv.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.netflixpro.tv.data.model.LiveTvCategory
import com.netflixpro.tv.data.model.LiveTvChannel
import com.netflixpro.tv.ui.components.TvActionButton
import com.netflixpro.tv.ui.components.TvAsyncImage
import com.netflixpro.tv.ui.components.TvFilterChip
import com.netflixpro.tv.ui.components.engineBadgeColor
import com.netflixpro.tv.ui.theme.TvColors

@Composable
fun TvLiveTvScreen(
    categories: List<LiveTvCategory>,
    selectedCategoryId: String,
    isLoading: Boolean,
    message: String?,
    onSelectCategory: (String) -> Unit,
    onRefresh: () -> Unit,
    onPlayChannel: (LiveTvChannel) -> Unit,
    modifier: Modifier = Modifier
) {
    val visibleChannels = remember(categories, selectedCategoryId) {
        if (selectedCategoryId == "all") {
            categories.flatMap { it.channels }.take(180)
        } else {
            categories.firstOrNull { it.id == selectedCategoryId }?.channels.orEmpty()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(top = 24.dp)
            .testTag("tv_live_tv_screen")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(TvColors.NetflixRed)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "LIVE TV CHANNELS",
                        style = MaterialTheme.typography.displayMedium,
                        color = Color.White
                    )
                }
                Text(
                    text = "${visibleChannels.size} channels ready from active Xtream & Stalker sources",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSecondary
                )
            }

            TvActionButton(
                text = if (isLoading) "Refreshing…" else "Refresh Channels",
                icon = Icons.Rounded.Refresh,
                isPrimary = false,
                enabled = !isLoading,
                onClick = onRefresh,
                testTagName = "tv_live_refresh_button"
            )
        }

        Spacer(Modifier.height(14.dp))

        if (categories.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item(key = "cat_all") {
                    TvFilterChip(
                        label = "All Channels",
                        selected = selectedCategoryId == "all",
                        onClick = { onSelectCategory("all") }
                    )
                }
                items(categories, key = { it.id }) { cat ->
                    TvFilterChip(
                        label = "${cat.name} (${cat.channels.size})",
                        selected = selectedCategoryId == cat.id,
                        onClick = { onSelectCategory(cat.id) }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when {
            isLoading && visibleChannels.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    CircularProgressIndicator(
                        color = TvColors.NetflixRed,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = message ?: "Loading Live TV channels…",
                        style = MaterialTheme.typography.titleMedium,
                        color = TvColors.TextSecondary
                    )
                }
            }
            visibleChannels.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = null,
                        tint = TvColors.TextMuted,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = message ?: "No Live TV channels available.",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Spacer(Modifier.height(16.dp))
                    TvActionButton(
                        text = "Sync & Reload",
                        icon = Icons.Rounded.Refresh,
                        isPrimary = true,
                        onClick = onRefresh
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 240.dp),
                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleChannels, key = { it.id }) { channel ->
                        TvLiveChannelCard(
                            channel = channel,
                            onClick = { onPlayChannel(channel) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvLiveChannelCard(
    channel: LiveTvChannel,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "live_card_scale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(12.dp),
        color = if (isFocused) TvColors.SurfaceElevated else TvColors.Surface,
        border = BorderStroke(
            width = if (isFocused) 3.dp else 1.dp,
            color = if (isFocused) Color.White else TvColors.SubtleBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .zIndex(if (isFocused) 3f else 0f)
            .scale(scale)
            .testTag("tv_live_channel_${channel.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF101014))
            ) {
                if (!channel.logoUrl.isNullOrBlank()) {
                    TvAsyncImage(
                        url = channel.logoUrl,
                        contentDescription = channel.name,
                        widthPx = 128,
                        heightPx = 128,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp)
                    )
                } else {
                    Text(
                        text = channel.name.take(2).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = TvColors.NetflixRed,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (channel.number.isNotBlank()) "${channel.number}. ${channel.name}" else channel.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(TvColors.NetflixRed)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(engineBadgeColor(channel.engine).copy(alpha = 0.2f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = channel.engine.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = engineBadgeColor(channel.engine)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = channel.categoryName,
                    style = MaterialTheme.typography.labelMedium,
                    color = TvColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
