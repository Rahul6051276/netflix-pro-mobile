package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import android.graphics.Bitmap
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.model.CatalogTaxonomy
import com.example.data.model.ContinueWatchingItem
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.ui.theme.BebasNeueFontFamily
import com.example.ui.theme.NetflixBackground
import com.example.ui.theme.NetflixDivider
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixSurface
import com.example.ui.theme.NetflixSurfaceVariant
import com.example.ui.theme.NetflixTextMuted
import com.example.ui.theme.NetflixTextPrimary
import com.example.ui.theme.NetflixTextSecondary
import com.example.ui.viewmodel.MobileTab
import kotlinx.coroutines.delay

private val CardEdgeBorder = Color.White.copy(alpha = 0.08f)

@Composable
internal fun rememberCardImageRequest(
    data: Any?,
    widthPx: Int,
    heightPx: Int,
    fallbackRes: Int
): ImageRequest {
    val context = LocalContext.current
    return remember(data, widthPx, heightPx, fallbackRes) {
        ImageRequest.Builder(context)
            .data(data)
            .size(widthPx, heightPx)
            .precision(Precision.INEXACT)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .diskCachePolicy(CachePolicy.DISABLED)
            .crossfade(160)
            .error(fallbackRes)
            .placeholder(fallbackRes)
            .build()
    }
}

@Composable
fun NetflixTopHeader(
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.90f),
                        Color.Black.copy(alpha = 0.42f),
                        Color.Transparent
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        IconButton(
            onClick = onSettingsClick,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(48.dp)
                .testTag("top_settings_button")
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = "Sources & Settings",
                tint = NetflixTextPrimary
            )
        }

        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "NETFLIX",
                fontFamily = BebasNeueFontFamily,
                fontSize = 29.sp,
                letterSpacing = 2.6.sp,
                color = NetflixRed,
                style = TextStyle(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.8f),
                        offset = Offset(0f, 2f),
                        blurRadius = 6f
                    )
                )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(NetflixRed)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "PRO",
                    fontFamily = BebasNeueFontFamily,
                    fontSize = 14.sp,
                    letterSpacing = 1.5.sp,
                    color = Color.White
                )
            }
        }

        IconButton(
            onClick = onSearchClick,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(48.dp)
                .testTag("top_search_button")
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search catalog",
                tint = NetflixTextPrimary
            )
        }
    }
}

@Composable
fun HeroBannerSlider(
    items: List<MediaItem>,
    watchlistIds: Set<String>,
    onWatchNow: (MediaItem) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onInfoClick: (MediaItem) -> Unit
) {
    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_fallback),
                contentDescription = "Netflix Pro showcase",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.55f),
                                Color.Transparent,
                                NetflixBackground.copy(alpha = 0.86f),
                                NetflixBackground
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                NetflixMonogramEyebrow(label = "ORIGINAL SHOWCASE")
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "UNLIMITED STREAMING",
                    style = MaterialTheme.typography.displayMedium,
                    color = NetflixTextPrimary,
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Gist  •  Xtream IPTV  •  Stalker Portal  •  Stremio",
                    style = MaterialTheme.typography.bodySmall,
                    color = NetflixTextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { items.size })

    LaunchedEffect(items.size) {
        while (items.size > 1) {
            delay(5500L)
            val nextPage = (pagerState.currentPage + 1) % items.size
            pagerState.animateScrollToPage(nextPage)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(495.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = items[page]
            val inList = item.id in watchlistIds
            val genreNames = CatalogTaxonomy.namesFor(item.genreIds)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onInfoClick(item) }
            ) {
                AsyncImage(
                    model = rememberCardImageRequest(
                        data = item.backdropUrl ?: item.posterUrl,
                        widthPx = 780,
                        heightPx = 540,
                        fallbackRes = R.drawable.img_hero_fallback
                    ),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Cinematic multi-stop dark vignette
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.78f),
                                0.22f to Color.Black.copy(alpha = 0.14f),
                                0.50f to Color.Transparent,
                                0.72f to NetflixBackground.copy(alpha = 0.72f),
                                0.90f to NetflixBackground.copy(alpha = 0.96f),
                                1.0f to NetflixBackground
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp)
                        .padding(bottom = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Authentic Netflix Original eyebrow ("N FILM" / "N SERIES")
                    NetflixMonogramEyebrow(
                        label = if (item.mediaType == MediaType.SERIES) "SERIES" else "FILM"
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = item.title.uppercase(),
                        fontFamily = BebasNeueFontFamily,
                        fontSize = 36.sp,
                        lineHeight = 38.sp,
                        letterSpacing = 1.6.sp,
                        color = NetflixTextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.85f),
                                offset = Offset(0f, 3f),
                                blurRadius = 10f
                            )
                        )
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Clean Match % + Year + Genres line
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .border(0.8.dp, NetflixTextMuted.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = if (item.rating >= 7.5) "4K UHD" else "HD",
                                style = MaterialTheme.typography.labelSmall,
                                color = NetflixTextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (genreNames.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = genreNames.joinToString("  •  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = NetflixTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Netflix Mobile Action Row: My List | Watch Now | Info
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Watch Now primary crisp white CTA
                        Button(
                            onClick = { onWatchNow(item) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1.35f)
                                .height(46.dp)
                                .testTag("hero_watch_now_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Watch Now",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black
                            )
                        }

                        // My List dark glass secondary button
                        Surface(
                            color = NetflixSurfaceVariant.copy(alpha = 0.84f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(0.8.dp, CardEdgeBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clickable { onToggleWatchlist(item) }
                                .testTag("hero_mylist_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    imageVector = if (inList) Icons.Default.Check else Icons.Default.Add,
                                    contentDescription = "My List",
                                    tint = if (inList) NetflixMatchGreen else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (inList) "In List" else "My List",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (inList) NetflixMatchGreen else Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        // Compact Info icon button
                        Surface(
                            color = NetflixSurfaceVariant.copy(alpha = 0.84f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(0.8.dp, CardEdgeBorder),
                            modifier = Modifier
                                .size(46.dp)
                                .clickable { onInfoClick(item) }
                                .testTag("hero_info_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "More Info",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sleek minimal progress pill indicators
        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                repeat(items.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .width(if (selected) 20.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (selected) NetflixRed else Color.White.copy(alpha = 0.28f))
                    )
                }
            }
        }
    }
}

@Composable
private fun NetflixMonogramEyebrow(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = "N",
            fontFamily = BebasNeueFontFamily,
            fontSize = 18.sp,
            color = NetflixRed,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = NetflixTextSecondary,
            letterSpacing = 2.8.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun CircularPreviewCard(
    item: MediaItem,
    ringColors: List<Color>,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(106.dp)
            .clickable(onClick = onClick)
            .testTag("preview_circle_${item.id}")
    ) {
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier.size(104.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(98.dp)
                    .clip(CircleShape)
                    .border(
                        width = 2.5.dp,
                        brush = Brush.linearGradient(ringColors),
                        shape = CircleShape
                    )
                    .padding(3.5.dp)
                    .clip(CircleShape)
                    .background(NetflixSurfaceVariant)
            ) {
                AsyncImage(
                    model = rememberCardImageRequest(
                        data = item.posterUrl ?: item.backdropUrl,
                        widthPx = 220,
                        heightPx = 220,
                        fallbackRes = R.drawable.img_poster_placeholder
                    ),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, NetflixBackground.copy(alpha = 0.94f))
                        )
                    )
                    .padding(top = 10.dp, bottom = 2.dp, start = 4.dp, end = 4.dp)
            ) {
                Text(
                    text = item.title.uppercase(),
                    fontFamily = BebasNeueFontFamily,
                    fontSize = 14.sp,
                    letterSpacing = 0.8.sp,
                    color = NetflixTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun ContinueWatchingCard(
    cwItem: ContinueWatchingItem,
    onResume: () -> Unit,
    onInfo: () -> Unit,
    onRemove: () -> Unit
) {
    val item = cwItem.mediaItem
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(NetflixSurface)
            .border(0.6.dp, CardEdgeBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onResume)
            .testTag("continue_card_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(192.dp)
        ) {
            AsyncImage(
                model = rememberCardImageRequest(
                    data = item.posterUrl ?: item.backdropUrl,
                    widthPx = 280,
                    heightPx = 380,
                    fallbackRes = R.drawable.img_poster_placeholder
                ),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.26f))
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .border(2.dp, Color.White, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Resume playback",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.68f))
                    .clickable(onClick = onRemove)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove from Continue Watching",
                    tint = NetflixTextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }

            if (cwItem.seasonNumber != null && cwItem.episodeNumber != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.80f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "S${cwItem.seasonNumber}:E${cwItem.episodeNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NetflixTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(NetflixDivider)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(cwItem.progressFraction)
                    .height(3.dp)
                    .background(NetflixRed)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelMedium,
                color = NetflixTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = "Title info",
                tint = NetflixTextSecondary,
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onInfo)
            )
        }
    }
}

/**
 * Clean, crisp Netflix Original vertical poster card.
 * Keeps poster artwork uncluttered on Home rows (only minimal corner micro-badges),
 * with optional compact bottom metadata footer for grid views (See All / Search / Watchlist).
 */
@Composable
fun NetflixPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    aspectRatio: Float = 0.67f,
    showNewBadge: Boolean = false,
    showOriginalMonogram: Boolean = false,
    showGridCaption: Boolean = true
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .testTag("poster_card_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .shadow(4.dp, RoundedCornerShape(6.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(6.dp))
                .background(NetflixSurfaceVariant)
                .border(0.6.dp, CardEdgeBorder, RoundedCornerShape(6.dp))
        ) {
            AsyncImage(
                model = rememberCardImageRequest(
                    data = item.posterUrl ?: item.backdropUrl,
                    widthPx = 260,
                    heightPx = 390,
                    fallbackRes = R.drawable.img_poster_placeholder
                ),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Subtle ambient bottom depth shadow
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
            )

            // Top-left minimal brand or direct source badge
            if (item.sourceTag != "TMDB") {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(NetflixRed.copy(alpha = 0.92f))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(
                        text = item.sourceTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (showOriginalMonogram) {
                Text(
                    text = "N",
                    fontFamily = BebasNeueFontFamily,
                    fontSize = 18.sp,
                    color = NetflixRed,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.85f),
                            offset = Offset(0f, 1.5f),
                            blurRadius = 4f
                        )
                    ),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 6.dp, top = 4.dp)
                )
            }

            // Minimal Netflix-style bottom-center "NEW" crimson pill on fresh releases
            val isFreshYear = item.releaseYear.toIntOrNull()?.let { it >= 2025 } == true
            if (showNewBadge && isFreshYear) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(NetflixRed)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "NEW",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                }
            } else if (item.posterUrl == null && item.backdropUrl == null) {
                // Fallback title only when no artwork URL exists
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = NetflixTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(6.dp)
                )
            }
        }

        // Clean below-card caption for Grid views (never covering poster art!)
        if (showGridCaption) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 5.dp, start = 2.dp, end = 2.dp, bottom = 2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = NetflixTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "${item.matchPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = NetflixMatchGreen,
                        fontWeight = FontWeight.Bold
                    )
                    if (item.releaseYear.isNotBlank()) {
                        Text(
                            text = item.releaseYear,
                            style = MaterialTheme.typography.labelSmall,
                            color = NetflixTextMuted
                        )
                    }
                }
            }
        }
    }
}

/**
 * Iconic Netflix Top 10 Ranked Card with oversized outlined rank numeral overlapping the crisp poster.
 */
@Composable
fun Top10RankedPosterCard(
    rank: Int,
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .width(152.dp)
            .height(176.dp)
            .clickable(onClick = onClick)
            .testTag("top10_card_${rank}_${item.id}")
    ) {
        // Oversized outlined Bebas Neue numeral on bottom-left
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-2).dp, y = 10.dp)
        ) {
            Text(
                text = rank.toString(),
                fontFamily = BebasNeueFontFamily,
                fontSize = 112.sp,
                lineHeight = 112.sp,
                color = NetflixBackground,
                style = TextStyle(
                    drawStyle = Stroke(width = 7f, join = StrokeJoin.Round)
                )
            )
            Text(
                text = rank.toString(),
                fontFamily = BebasNeueFontFamily,
                fontSize = 112.sp,
                lineHeight = 112.sp,
                color = Color(0xFF1F1F1F),
                style = TextStyle(
                    shadow = Shadow(
                        color = Color.White.copy(alpha = 0.28f),
                        offset = Offset(0f, 0f),
                        blurRadius = 3f
                    )
                )
            )
            Text(
                text = rank.toString(),
                fontFamily = BebasNeueFontFamily,
                fontSize = 112.sp,
                lineHeight = 112.sp,
                color = Color.White.copy(alpha = 0.42f),
                style = TextStyle(
                    drawStyle = Stroke(width = 2.6f, join = StrokeJoin.Round)
                )
            )
        }

        // Crisp 2:3 poster aligned right, slightly overlapping the numeral
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(114.dp)
                .aspectRatio(0.67f)
                .shadow(8.dp, RoundedCornerShape(6.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(6.dp))
                .background(NetflixSurfaceVariant)
                .border(0.6.dp, CardEdgeBorder, RoundedCornerShape(6.dp))
        ) {
            AsyncImage(
                model = rememberCardImageRequest(
                    data = item.posterUrl ?: item.backdropUrl,
                    widthPx = 240,
                    heightPx = 360,
                    fallbackRes = R.drawable.img_poster_placeholder
                ),
                contentDescription = "#$rank ${item.title}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Tiny crimson TOP 10 corner ribbon on top-right
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(bottomStart = 5.dp))
                    .background(NetflixRed)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Curated 16:9 Cinema Backdrop Card for editorial genre & prestige rows on Home.
 */
@Composable
fun CinemaWideCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .width(226.dp)
            .aspectRatio(16f / 9.5f)
            .shadow(6.dp, RoundedCornerShape(8.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(8.dp))
            .background(NetflixSurfaceVariant)
            .border(0.6.dp, CardEdgeBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag("wide_card_${item.id}")
    ) {
        AsyncImage(
            model = rememberCardImageRequest(
                data = item.backdropUrl ?: item.posterUrl,
                widthPx = 440,
                heightPx = 260,
                fallbackRes = R.drawable.img_hero_fallback
            ),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.45f to Color.Black.copy(alpha = 0.25f),
                        1.0f to Color.Black.copy(alpha = 0.90f)
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${item.matchPercent}% Match",
                    style = MaterialTheme.typography.labelSmall,
                    color = NetflixMatchGreen,
                    fontWeight = FontWeight.Bold
                )
                if (item.releaseYear.isNotBlank()) {
                    Text(
                        text = "•  ${item.releaseYear}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NetflixTextSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun TmdbMissingFallbackBanner(
    activeSourceCount: Int,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = NetflixSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, NetflixRed.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("tmdb_missing_banner")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(NetflixGold)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "TMDB Catalog Key Not Configured",
                    style = MaterialTheme.typography.titleMedium,
                    color = NetflixTextPrimary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "TMDB_API_KEY is currently empty. Showing catalog from $activeSourceCount active Gist / Xtream / Stalker / Stremio source(s). Configure TMDB_API_KEY in GitHub Secrets / AI Studio Secrets, or manage your Gist & individual sources below.",
                style = MaterialTheme.typography.bodySmall,
                color = NetflixTextSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onOpenSettings,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NetflixRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .height(44.dp)
                    .testTag("banner_open_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Open Sources & Gist Settings",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
fun NetflixBottomNavBar(
    selectedTab: MobileTab,
    onSelectTab: (MobileTab) -> Unit
) {
    Surface(
        color = Color(0xFF0E0E0E),
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 0.5.dp, color = NetflixDivider)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(62.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MobileTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                val icon = when (tab) {
                    MobileTab.HOME -> if (isSelected) Icons.Filled.Home else Icons.Outlined.Home
                    MobileTab.SEARCH -> if (isSelected) Icons.Filled.Search else Icons.Outlined.Search
                    MobileTab.WATCHLIST -> if (isSelected) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
                    MobileTab.MORE -> if (isSelected) Icons.Filled.Explore else Icons.Outlined.Explore
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectTab(tab) }
                        .testTag("nav_tab_${tab.name.lowercase()}")
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tab.label,
                        tint = if (isSelected) NetflixRed else NetflixTextMuted,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) NetflixTextPrimary else NetflixTextMuted,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}
