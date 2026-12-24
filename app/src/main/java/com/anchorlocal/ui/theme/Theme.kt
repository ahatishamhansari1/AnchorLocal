package com.anchorlocal.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = AnchorTeal,
    onPrimary = AnchorOnTeal,
    primaryContainer = AnchorTealContainer,
    onPrimaryContainer = AnchorTeal,
    secondary = AnchorSlate300,
    onSecondary = AnchorSlate950,
    secondaryContainer = AnchorSlate800,
    onSecondaryContainer = AnchorSlate100,
    background = AnchorSlate950,
    onBackground = AnchorSlate100,
    surface = AnchorSlate900,
    onSurface = AnchorSlate100,
    surfaceVariant = AnchorSlate850,
    onSurfaceVariant = AnchorSlate300,
    outline = AnchorSlate700,
    error = AnchorRed,
    onError = Color(0xFF450A0A),
    errorContainer = AnchorRedContainer,
    onErrorContainer = AnchorRed,
)

private val LightColors = lightColorScheme(
    primary = AnchorTealDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = AnchorOnTeal,
    secondary = Color(0xFF334155),
    onSecondary = Color.White,
    secondaryContainer = AnchorLightSurfaceVariant,
    onSecondaryContainer = AnchorLightOnSurface,
    background = AnchorLightBg,
    onBackground = AnchorLightOnSurface,
    surface = AnchorLightSurface,
    onSurface = AnchorLightOnSurface,
    surfaceVariant = AnchorLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF334155),
    outline = AnchorLightOutline,
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

@Composable
fun AnchorLocalTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AnchorTypography,
        content = content,
    )
}
