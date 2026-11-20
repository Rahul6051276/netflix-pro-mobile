package com.netflixpro.tv.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.netflixpro.tv.ui.theme.BebasNeueFamily
import com.netflixpro.tv.ui.theme.TvColors
import com.netflixpro.tv.ui.viewmodel.TvNavSection

@Composable
fun TvNavigationRail(
    activeSection: TvNavSection,
    activeSourceCount: Int,
    onSelectSection: (TvNavSection) -> Unit,
    modifier: Modifier = Modifier
) {
    var railHasFocus by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(
        targetValue = if (railHasFocus) 224.dp else 82.dp,
        animationSpec = spring(stiffness = 380f),
        label = "rail_width"
    )

    Column(
        horizontalAlignment = if (railHasFocus) Alignment.Start else Alignment.CenterHorizontally,
        modifier = modifier
            .width(railWidth)
            .fillMaxHeight()
            .background(TvColors.RailBackground)
            .onFocusChanged { railHasFocus = it.hasFocus }
            .focusGroup()
            .padding(vertical = 22.dp, horizontal = 12.dp)
            .testTag("tv_nav_rail")
    ) {
        // Brand Badge
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(TvColors.NetflixRed)
            ) {
                Text(
                    text = "N",
                    fontFamily = BebasNeueFamily,
                    fontSize = 32.sp,
                    color = Color.White
                )
            }
            AnimatedVisibility(
                visible = railHasFocus,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        text = "NETFLIX PRO",
                        fontFamily = BebasNeueFamily,
                        fontSize = 22.sp,
                        letterSpacing = 1.5.sp,
                        color = Color.White
                    )
                    Text(
                        text = "TV EDITION",
                        style = MaterialTheme.typography.labelSmall,
                        color = TvColors.NetflixRed
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            TvNavSection.entries.forEach { section ->
                TvRailItem(
                    section = section,
                    icon = sectionIcon(section),
                    selected = section == activeSection,
                    expanded = railHasFocus,
                    onClick = { onSelectSection(section) }
                )
            }
        }

        AnimatedVisibility(visible = railHasFocus) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = TvColors.Surface,
                border = BorderStroke(1.dp, TvColors.SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (activeSourceCount > 0) TvColors.MatchGreen else TvColors.GoldAccent)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$activeSourceCount Active Sources",
                        style = MaterialTheme.typography.labelMedium,
                        color = TvColors.TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun TvRailItem(
    section: TvNavSection,
    icon: ImageVector,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val containerColor = when {
        isFocused -> Color.White
        selected -> TvColors.NetflixRed.copy(alpha = 0.22f)
        else -> Color.Transparent
    }
    val contentColor = when {
        isFocused -> Color(0xFF141414)
        selected -> Color.White
        else -> TvColors.TextSecondary
    }
    val border = when {
        isFocused -> BorderStroke(2.5.dp, TvColors.NetflixRed)
        selected -> BorderStroke(1.dp, TvColors.NetflixRed.copy(alpha = 0.65f))
        else -> null
    }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag("tv_nav_${section.name.lowercase()}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (expanded) 14.dp else 0.dp)
        ) {
            if (selected && !isFocused) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(TvColors.NetflixRed)
                )
                Spacer(Modifier.width(if (expanded) 10.dp else 6.dp))
            }
            Icon(
                imageVector = icon,
                contentDescription = section.label,
                modifier = Modifier.size(24.dp)
            )
            if (expanded) {
                Spacer(Modifier.width(14.dp))
                Text(
                    text = section.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

private fun sectionIcon(section: TvNavSection): ImageVector = when (section) {
    TvNavSection.HOME -> Icons.Rounded.Home
    TvNavSection.MOVIES -> Icons.Rounded.Movie
    TvNavSection.SERIES -> Icons.Rounded.Tv
    TvNavSection.LIVE_TV -> Icons.Rounded.LiveTv
    TvNavSection.SEARCH -> Icons.Rounded.Search
    TvNavSection.SETTINGS -> Icons.Rounded.Settings
}
