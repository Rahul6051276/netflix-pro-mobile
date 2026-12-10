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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.TrackGroup
import com.example.data.model.ResolvedStream
import com.example.data.model.SourceEngine
import com.example.data.model.SourceScanEntry
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixBlue
import com.example.ui.theme.NetflixDivider
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixPurple
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixSurfaceVariant
import com.example.ui.theme.NetflixTextMuted
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import java.util.Locale

data class PlayerTrackOption(
    val id: String,
    val label: String,
    val group: TrackGroup?,
    val trackIndex: Int,
    val isSelected: Boolean
)

enum class GestureHudType {
    BRIGHTNESS,
    VOLUME
}

@Composable
fun GestureHudOverlay(
    type: GestureHudType,
    percent: Int,
    modifier: Modifier = Modifier
) {
    val isBoosted = type == GestureHudType.VOLUME && percent > 100
    val accent = when {
        isBoosted -> NetflixGold
        type == GestureHudType.BRIGHTNESS -> Color.White
        else -> NetflixRed
    }
    val icon = when {
        isBoosted -> Icons.Default.GraphicEq
        type == GestureHudType.BRIGHTNESS -> Icons.Default.BrightnessHigh
        else -> Icons.AutoMirrored.Filled.VolumeUp
    }
    val maxScale = if (type == GestureHudType.VOLUME) 200f else 100f
    val fraction = (percent / maxScale).coerceIn(0f, 1f)

    Surface(
        color = Color.Black.copy(alpha = 0.78f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(NetflixDivider)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = when {
                    isBoosted -> "BOOST $percent%"
                    type == GestureHudType.BRIGHTNESS -> "Brightness $percent%"
                    else -> "Volume $percent%"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (isBoosted) NetflixGold else Color.White,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun AvailableStreamsDrawer(
    streams: List<ResolvedStream>,
    activeStreamUrl: String?,
    isResolvingMore: Boolean,
    resolutionStatus: String,
    checkedSources: List<SourceScanEntry> = emptyList(),
    onRetryScan: (() -> Unit)? = null,
    onSelectStream: (ResolvedStream) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = NetflixBackground.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, NetflixDivider),
        modifier = modifier
            .fillMaxHeight()
            .width(340.dp)
            .testTag("available_streams_drawer")
    ) {
        Column(modifier = Modifier.fillMaxHeight()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sources (${streams.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = NetflixTextPrimary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isResolvingMore) {
                            CircularProgressIndicator(
                                color = NetflixRed,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = if (isResolvingMore) {
                                resolutionStatus.ifBlank { "Scanning more sources…" }
                            } else {
                                "${streams.size} source(s) resolved • ${checkedSources.size} checked"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isResolvingMore) NetflixMatchGreen else NetflixTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_streams_drawer_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close drawer", tint = NetflixTextPrimary)
                }
            }

            if (streams.isEmpty()) {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    item(key = "empty_streams_header") {
                        Surface(
                            color = NetflixSurface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, NetflixDivider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(14.dp)
                            ) {
                                if (isResolvingMore) {
                                    CircularProgressIndicator(
                                        color = NetflixRed,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = resolutionStatus.ifBlank { "Searching Stalker, Xtream & Stremio…" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NetflixTextSecondary
                                    )
                                } else {
                                    Text(
                                        text = "No streams found for this title across active sources.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NetflixTextPrimary
                                    )
                                    if (onRetryScan != null) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Button(
                                            onClick = onRetryScan,
                                            colors = ButtonDefaults.buttonColors(containerColor = NetflixRed),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("drawer_retry_scan_button")
                                        ) {
                                            Text("Retry Scan", color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (checkedSources.isNotEmpty()) {
                        item(key = "checked_sources_title") {
                            Text(
                                text = "CHECKED SERVERS (${checkedSources.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = NetflixTextSecondary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                            )
                        }
                        itemsIndexed(
                            checkedSources,
                            key = { idx, entry -> "checked_${entry.engine}_${entry.sourceName}_$idx" }
                        ) { _, entry ->
                            val engineColor = when (entry.engine) {
                                SourceEngine.STALKER -> NetflixPurple
                                SourceEngine.XTREAM -> NetflixBlue
                                SourceEngine.STREMIO -> NetflixMatchGreen
                                SourceEngine.CLOUD -> NetflixGold
                            }
                            Surface(
                                color = NetflixSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, NetflixDivider),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(engineColor.copy(alpha = 0.22f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = entry.engine.badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = engineColor,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = entry.sourceName,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = NetflixTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = if (entry.foundCount > 0) "${entry.foundCount} link(s)" else "0 links",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.foundCount > 0) NetflixMatchGreen else NetflixTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(streams, key = { idx, s -> "${s.url}_$idx" }) { index, stream ->
                        val isActive = stream.url == activeStreamUrl
                        val engineColor = when (stream.engine) {
                            SourceEngine.STALKER -> NetflixPurple
                            SourceEngine.XTREAM -> NetflixBlue
                            SourceEngine.STREMIO -> NetflixMatchGreen
                            SourceEngine.CLOUD -> NetflixGold
                        }

                        Surface(
                            color = if (isActive) NetflixRed.copy(alpha = 0.18f) else NetflixSurface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isActive) NetflixRed else NetflixDivider
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectStream(stream) }
                                .testTag("stream_option_$index")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(engineColor.copy(alpha = 0.22f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = stream.engine.badge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = engineColor,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(NetflixSurfaceVariant)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = stream.quality,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NetflixTextPrimary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    if (stream.isHindiPriority) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(NetflixMatchGreen.copy(alpha = 0.2f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = stream.languageLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NetflixMatchGreen,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    if (stream.isVerifiedReachable) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(NetflixMatchGreen.copy(alpha = 0.16f))
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "OK",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NetflixMatchGreen,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = "Playing",
                                            tint = NetflixRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stream.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NetflixTextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stream.sourceName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NetflixTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
fun TrackSelectorDialog(
    title: String,
    options: List<PlayerTrackOption>,
    includeOffOption: Boolean = false,
    isOffSelected: Boolean = false,
    onSelectOption: (PlayerTrackOption?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NetflixSurface,
        title = { Text(text = title, color = NetflixTextPrimary) },
        text = {
            if (options.isEmpty() && !includeOffOption) {
                Text(
                    text = "No alternate tracks available in this stream.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NetflixTextSecondary
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (includeOffOption) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectOption(null) }
                                    .padding(vertical = 8.dp, horizontal = 6.dp)
                            ) {
                                RadioButton(
                                    selected = isOffSelected,
                                    onClick = { onSelectOption(null) },
                                    colors = RadioButtonDefaults.colors(selectedColor = NetflixRed)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Off (Disabled)", color = NetflixTextPrimary)
                            }
                        }
                    }
                    itemsIndexed(options) { _, option ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectOption(option) }
                                .padding(vertical = 8.dp, horizontal = 6.dp)
                        ) {
                            RadioButton(
                                selected = option.isSelected && !isOffSelected,
                                onClick = { onSelectOption(option) },
                                colors = RadioButtonDefaults.colors(selectedColor = NetflixRed)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = option.label,
                                color = NetflixTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (option.isSelected && !isOffSelected) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = NetflixMatchGreen, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = NetflixRed)
            }
        }
    )
}

fun formatTimeMs(ms: Long): String {
    val totalSecs = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val hours = totalSecs / 3600
    val minutes = (totalSecs % 3600) / 60
    val seconds = totalSecs % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

fun formatResolutionBadge(width: Int, height: Int): String {
    val maxDim = maxOf(width, height)
    val minDim = minOf(width, height)
    return when {
        maxDim >= 3800 || minDim >= 2100 -> "4K"
        maxDim >= 2500 || minDim >= 1400 -> "1440p"
        maxDim >= 1880 || minDim >= 1040 -> "1080p"
        maxDim >= 1240 || minDim >= 700 -> "720p"
        minDim >= 460 -> "480p"
        minDim > 0 -> "${minDim}p"
        else -> ""
    }
}
