package com.example.ui.theme

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private fun buildAniLabColorScheme(usePureBlack: Boolean) = darkColorScheme(
    primary = AniLabRed,
    onPrimary = Color.White,
    primaryContainer = AniLabRedDark,
    onPrimaryContainer = Color.White,
    secondary = if (usePureBlack) Color(0xFF1C1C1F) else Color(0xFF2B2D37),
    onSecondary = Color.White,
    secondaryContainer = if (usePureBlack) Color(0xFF18181B) else Color(0xFF272A33),
    onSecondaryContainer = Color.White,
    tertiary = AniLabFiller,
    onTertiary = Color.White,
    background = if (usePureBlack) Color.Black else Color(0xFF181A20),
    onBackground = AniLabTextPrimary,
    surface = if (usePureBlack) Color.Black else Color(0xFF181A20),
    onSurface = AniLabTextPrimary,
    surfaceVariant = if (usePureBlack) Color(0xFF101012) else Color(0xFF1F222A),
    onSurfaceVariant = AniLabTextSecondary,
    surfaceContainerLow = if (usePureBlack) Color.Black else Color(0xFF121318),
    surfaceContainer = if (usePureBlack) Color(0xFF101012) else Color(0xFF1F222A),
    surfaceContainerHigh = if (usePureBlack) Color(0xFF18181B) else Color(0xFF272A33),
    outline = if (usePureBlack) Color(0xFF222226) else Color(0xFF292B34),
    outlineVariant = if (usePureBlack) Color(0xFF1A1A1E) else Color(0xFF272732),
    error = AniLabRedDark,
    onError = Color.White
)

private val AniLabDarkColorScheme = buildAniLabColorScheme(usePureBlack = false)
private val AniLabPureBlackColorScheme = buildAniLabColorScheme(usePureBlack = true)

val AniLabShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun AniLabTheme(
    usePureBlack: Boolean = aniLabPureBlackState.value,
    content: @Composable () -> Unit
) {
    if (aniLabPureBlackState.value != usePureBlack) {
        aniLabPureBlackState.value = usePureBlack
    }
    val view = LocalView.current
    val surfaceColor = if (usePureBlack) Color.Black else Color(0xFF181A20)
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.setBackgroundDrawable(ColorDrawable(surfaceColor.toArgb()))
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = if (usePureBlack) AniLabPureBlackColorScheme else AniLabDarkColorScheme,
        typography = AniLabTypography,
        shapes = AniLabShapes,
        content = content
    )
}
