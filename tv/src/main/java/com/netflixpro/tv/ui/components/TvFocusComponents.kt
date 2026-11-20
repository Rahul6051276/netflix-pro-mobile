package com.netflixpro.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.netflixpro.tv.R
import com.netflixpro.tv.data.model.ContinueWatchingItem
import com.netflixpro.tv.data.model.MediaItem
import com.netflixpro.tv.data.model.SourceEngine
import com.netflixpro.tv.ui.theme.BebasNeueFamily
import com.netflixpro.tv.ui.theme.TvColors
import kotlinx.coroutines.delay

@Composable
fun TvAsyncImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    widthPx: Int = 300,
    heightPx: Int = 450,
    contentScale: ContentScale = ContentScale.Crop,
    fallbackResId: Int = R.drawable.img_poster_placeholder
) {
    val context = LocalContext.current
    if (url.isNullOrBlank()) {
        Image(
            painter = painterResource(fallbackResId),
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        val request = remember(url, widthPx, heightPx) {
            ImageRequest.Builder(context)
                .data(url)
                .size(widthPx, heightPx)
                .diskCachePolicy(CachePolicy.DISABLED)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .crossfade(160)
                .error(fallbackResId)
                .placeholder(fallbackResId)
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    }
}

@Composable
fun TvPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showNewBadge: Boolean = false,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 142.dp,
    cardHeight: Dp = 212.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.08f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "poster_scale"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) 3.dp else 1.dp,
        label = "poster_border"
    )

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (isFocused) 4f else 0f)
            .scale(scale)
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .testTag("tv_poster_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .shadow(
                    elevation = if (isFocused) 18.dp else 4.dp,
                    shape = RoundedCornerShape(10.dp),
                    ambientColor = if (isFocused) TvColors.NetflixRed else Color.Black,
                    spotColor = if (isFocused) TvColors.NetflixRed else Color.Black
                )
                .clip(RoundedCornerShape(10.dp))
                .background(TvColors.Surface)
                .border(
                    width = borderWidth,
                    color = if (isFocused) TvColors.FocusBorder else TvColors.SubtleBorder.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp)
                )
        ) {
            TvAsyncImage(
                url = item.posterUrl ?: item.backdropUrl,
                contentDescription = item.title,
                widthPx = 284,
                heightPx = 424,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xE60D0D0F))
                        )
                    )
            )

            if (showNewBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(TvColors.NetflixRed)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "NEW",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }

            if (item.rating > 0.0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCC0D0D0F))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = TvColors.GoldAccent,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = item.formattedRating,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.labelMedium,
                color = if (isFocused) Color.White else TvColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 8.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
fun TvWideCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    progressFraction: Float? = null,
    onFocused: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.07f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "wide_scale"
    )

    Box(
        modifier = modifier
            .width(256.dp)
            .height(148.dp)
            .zIndex(if (isFocused) 4f else 0f)
            .scale(scale)
            .shadow(
                elevation = if (isFocused) 18.dp else 4.dp,
                shape = RoundedCornerShape(10.dp),
                ambientColor = if (isFocused) TvColors.NetflixRed else Color.Black,
                spotColor = if (isFocused) TvColors.NetflixRed else Color.Black
            )
            .clip(RoundedCornerShape(10.dp))
            .background(TvColors.Surface)
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) TvColors.FocusBorder else TvColors.SubtleBorder.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp)
            )
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .testTag("tv_wide_${item.id}")
    ) {
        TvAsyncImage(
            url = item.backdropUrl ?: item.posterUrl,
            contentDescription = item.title,
            widthPx = 512,
            heightPx = 296,
            fallbackResId = R.drawable.img_hero_fallback,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xCC0C0C0E), Color(0xF00C0C0E))
                    )
                )
        )
        if (isFocused) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(30.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(TvColors.NetflixRed),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = subtitle ?: listOfNotNull(
                item.releaseYear.takeIf { it.isNotBlank() },
                item.mediaType.label,
                if (item.rating > 0.0) "★ ${item.formattedRating}" else null
            ).joinToString(" • ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelMedium,
                    color = TvColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (progressFraction != null) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progressFraction },
                    color = TvColors.NetflixRed,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

@Composable
fun TvContinueWatchingCard(
    item: ContinueWatchingItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null
) {
    val sub = if (item.seasonNumber != null && item.episodeNumber != null) {
        "Resume S${item.seasonNumber}E${item.episodeNumber}"
    } else {
        "Resume Watching"
    }
    TvWideCard(
        item = item.mediaItem,
        onClick = onClick,
        subtitle = sub,
        progressFraction = item.progressFraction,
        onFocused = onFocused
    )
}

@Composable
fun TvTop10Card(
    rank: Int,
    item: MediaItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.width(188.dp)
    ) {
        Text(
            text = rank.toString(),
            fontFamily = BebasNeueFamily,
            fontSize = 96.sp,
            color = Color.White.copy(alpha = 0.22f),
            modifier = Modifier
                .width(52.dp)
                .padding(bottom = 2.dp)
        )
        TvPosterCard(
            item = item,
            onClick = onClick,
            onFocused = onFocused,
            cardWidth = 134.dp,
            cardHeight = 198.dp
        )
    }
}

@Composable
fun TvActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isPrimary: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    testTagName: String = "tv_btn_${text.lowercase().replace(" ", "_")}"
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "btn_scale"
    )

    val containerColor = when {
        !enabled -> TvColors.SurfaceElevated.copy(alpha = 0.45f)
        isPrimary && isFocused -> Color.White
        isPrimary -> TvColors.NetflixRed
        isFocused -> Color.White
        else -> TvColors.SurfaceElevated.copy(alpha = 0.92f)
    }
    val contentColor = when {
        !enabled -> TvColors.TextMuted
        isFocused -> Color(0xFF141414)
        else -> Color.White
    }
    val border = when {
        isFocused -> BorderStroke(3.dp, if (isPrimary) TvColors.NetflixRed else Color.White)
        isPrimary -> BorderStroke(1.dp, TvColors.NetflixRed)
        else -> BorderStroke(1.dp, TvColors.SubtleBorder)
    }

    val baseMod = modifier
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .scale(scale)
        .height(48.dp)
        .testTag(testTagName)

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = baseMod
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 20.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun TvFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    testTagName: String = "tv_chip_${label.lowercase().replace(" ", "_")}"
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.07f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chip_scale"
    )
    val bgColor = when {
        isFocused -> Color.White
        selected -> TvColors.NetflixRed
        else -> TvColors.SurfaceElevated
    }
    val fgColor = when {
        isFocused -> Color(0xFF141414)
        else -> Color.White
    }
    val baseMod = modifier
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .scale(scale)
        .height(48.dp)
        .testTag(testTagName)

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(24.dp),
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(
            width = if (isFocused) 3.dp else 1.dp,
            color = if (isFocused) TvColors.NetflixRed else if (selected) TvColors.NetflixRed else TvColors.SubtleBorder
        ),
        modifier = baseMod
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 18.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1
            )
        }
    }
}

fun engineBadgeColor(engine: SourceEngine): Color = when (engine) {
    SourceEngine.XTREAM -> TvColors.XtreamBadge
    SourceEngine.STALKER -> TvColors.StalkerBadge
    SourceEngine.STREMIO -> TvColors.StremioBadge
    SourceEngine.CLOUD -> TvColors.CloudBadge
}

@Composable
fun TvLaunchIntro(
    onFinished: () -> Unit
) {
    val ribbonProgress = remember { Animatable(0f) }
    val glowProgress = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        ribbonProgress.animateTo(1f, tween(780, easing = FastOutSlowInEasing))
        glowProgress.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        textAlpha.animateTo(1f, tween(420))
        delay(650)
        exitAlpha.animateTo(0f, tween(320))
        onFinished()
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .alpha(exitAlpha.value)
            .background(Color(0xFF070709))
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.Back)
                ) {
                    onFinished()
                    true
                } else {
                    false
                }
            }
            .clickable(onClick = onFinished)
            .testTag("tv_launch_intro")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f

            // Volumetric crimson glow behind ribbon
            val glowRadius = size.minDimension * (0.45f + 0.3f * glowProgress.value)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x66E50914),
                        Color(0x22E50914),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = glowRadius
                ),
                radius = glowRadius,
                center = Offset(cx, cy)
            )

            // Stylized Cinema "N" ribbon
            val nHeight = size.height * 0.34f
            val nWidth = nHeight * 0.68f
            val strokeW = nWidth * 0.28f
            val left = cx - nWidth / 2f
            val top = cy - nHeight / 2f - 28f
            val progress = ribbonProgress.value

            // Left vertical bar
            val leftH = nHeight * (progress / 0.45f).coerceIn(0f, 1f)
            drawRect(
                color = Color(0xFFB20710),
                topLeft = Offset(left, top + nHeight - leftH),
                size = Size(strokeW, leftH)
            )

            // Right vertical bar
            if (progress > 0.45f) {
                val rightH = nHeight * ((progress - 0.45f) / 0.35f).coerceIn(0f, 1f)
                drawRect(
                    color = Color(0xFFB20710),
                    topLeft = Offset(left + nWidth - strokeW, top),
                    size = Size(strokeW, rightH)
                )
            }

            // Diagonal ribbon
            if (progress > 0.25f) {
                val diagP = ((progress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val endX = left + (nWidth - strokeW) * diagP
                val endY = top + nHeight * diagP
                val path = Path().apply {
                    moveTo(left, top)
                    lineTo(left + strokeW, top)
                    lineTo(endX + strokeW, endY)
                    lineTo(endX, endY)
                    close()
                }
                drawPath(
                    path = path,
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFFFF1F2B), Color(0xFFE50914), Color(0xFFC40812)),
                        start = Offset(left, top),
                        end = Offset(left + nWidth, top + nHeight)
                    )
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 86.dp)
                .alpha(textAlpha.value)
        ) {
            Text(
                text = "NETFLIX PRO",
                fontFamily = BebasNeueFamily,
                fontSize = 46.sp,
                letterSpacing = 6.sp,
                color = Color.White
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "ANDROID TV  •  GOOGLE TV  •  FIRE TV",
                style = MaterialTheme.typography.labelMedium,
                letterSpacing = 2.5.sp,
                color = TvColors.NetflixRed,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
