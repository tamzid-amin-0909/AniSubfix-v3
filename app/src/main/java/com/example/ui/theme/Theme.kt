package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val AniLabDarkColorScheme = darkColorScheme(
    primary = AniLabRed,
    onPrimary = Color.White,
    primaryContainer = AniLabRedDark,
    onPrimaryContainer = Color.White,
    secondary = AniLabButtonGray,
    onSecondary = Color.White,
    secondaryContainer = AniLabCardElevated,
    onSecondaryContainer = Color.White,
    tertiary = AniLabFiller,
    onTertiary = Color.White,
    background = AniLabSurface,
    onBackground = AniLabTextPrimary,
    surface = AniLabSurface,
    onSurface = AniLabTextPrimary,
    surfaceVariant = AniLabCard,
    onSurfaceVariant = AniLabTextSecondary,
    surfaceContainerLow = AniLabObsidian,
    surfaceContainer = AniLabCard,
    surfaceContainerHigh = AniLabCardElevated,
    outline = AniLabBorder,
    outlineVariant = AniLabBorderSubtle,
    error = AniLabRedDark,
    onError = Color.White
)

val AniLabShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun AniLabTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = AniLabDarkColorScheme,
        typography = AniLabTypography,
        shapes = AniLabShapes,
        content = content
    )
}
