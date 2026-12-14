package com.clearscanner.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.clearscanner.app.data.settings.ThemeMode

@Composable
fun ClearScannerTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accent: Color = DefaultAccent,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (dark) darkScannerColors(accent) else lightScannerColors(accent)
    val scheme = if (dark) {
        darkColorScheme(
            background = colors.background, surface = colors.surface, surfaceVariant = colors.surfaceAlt,
            primary = colors.accent, onPrimary = Color.White, secondary = colors.accent,
            onBackground = colors.onPrimary, onSurface = colors.onPrimary,
            onSurfaceVariant = colors.onSecondary, outline = colors.divider
        )
    } else {
        lightColorScheme(
            background = colors.background, surface = colors.surface, surfaceVariant = colors.surfaceAlt,
            primary = colors.accent, onPrimary = Color.White, secondary = colors.accent,
            onBackground = colors.onPrimary, onSurface = colors.onPrimary,
            onSurfaceVariant = colors.onSecondary, outline = colors.divider
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = colors.toolbar.toArgb()
            window.navigationBarColor = colors.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(LocalScannerColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ClearScannerTypography,
            shapes = ClearScannerShapes,
            content = content
        )
    }
}
