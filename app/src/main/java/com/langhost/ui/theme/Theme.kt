package com.langhost.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = Primary,
    onPrimary = OnPrimary,
    secondary = Secondary,
    onSecondary = OnSecondary,
    tertiary = AccentCyan,
    onTertiary = OnAccentCyan,
    background = Background,
    surface = Surface,
    surfaceVariant = SurfaceVariant,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    outline = ControlOutline,
    outlineVariant = Divider,
    error = Danger,
    onError = Background,
    errorContainer = SurfaceElevated,
    onErrorContainer = Danger,
    primaryContainer = SurfaceHighlight,
    onPrimaryContainer = TextPrimary,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiaryContainer = SurfaceElevated,
    onTertiaryContainer = AccentCyan
)

private val LanGhostMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(7.dp),
    small = LanGhostShapes.control,
    medium = LanGhostShapes.card,
    large = LanGhostShapes.panel,
    extraLarge = LanGhostShapes.hero
)

@Composable
fun LanGhostTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Background.toArgb()
            window.navigationBarColor = Background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        shapes = LanGhostMaterialShapes,
        content = content
    )
}
