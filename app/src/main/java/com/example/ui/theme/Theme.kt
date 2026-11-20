package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NetflixDarkColorScheme = darkColorScheme(
    primary = NetflixRed,
    onPrimary = NetflixTextPrimary,
    primaryContainer = NetflixRedDark,
    onPrimaryContainer = NetflixTextPrimary,
    secondary = NetflixMatchGreen,
    onSecondary = NetflixBackground,
    secondaryContainer = NetflixSurfaceVariant,
    onSecondaryContainer = NetflixTextPrimary,
    tertiary = NetflixGold,
    onTertiary = NetflixBackground,
    background = NetflixBackground,
    onBackground = NetflixTextPrimary,
    surface = NetflixSurface,
    onSurface = NetflixTextPrimary,
    surfaceVariant = NetflixSurfaceVariant,
    onSurfaceVariant = NetflixTextSecondary,
    outline = NetflixDivider,
    outlineVariant = NetflixSurfaceElevated,
    error = NetflixRed,
    onError = NetflixTextPrimary
)

val NetflixShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun NetflixProTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NetflixDarkColorScheme,
        typography = NetflixTypography,
        shapes = NetflixShapes,
        content = content
    )
}
