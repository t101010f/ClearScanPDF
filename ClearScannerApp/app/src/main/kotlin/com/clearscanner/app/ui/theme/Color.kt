package com.clearscanner.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ScannerColors(
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val divider: Color,
    val onPrimary: Color,
    val onSecondary: Color,
    val toolbar: Color,
    val accent: Color,
    val isDark: Boolean
)

fun darkScannerColors(accent: Color) = ScannerColors(
    background = Color(0xFF000000),
    surface = Color(0xFF1C1C1C),
    surfaceAlt = Color(0xFF242424),
    divider = Color(0xFF2E2E2E),
    onPrimary = Color(0xFFFFFFFF),
    onSecondary = Color(0xFFB3B3B3),
    toolbar = Color(0xFF2B2B2B),
    accent = accent,
    isDark = true
)

fun lightScannerColors(accent: Color) = ScannerColors(
    background = Color(0xFFF2F2F2),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFE8E8E8),
    divider = Color(0xFFD6D6D6),
    onPrimary = Color(0xFF1A1A1A),
    onSecondary = Color(0xFF5F5F5F),
    toolbar = Color(0xFFFFFFFF),
    accent = accent,
    isDark = false
)

val DefaultAccent = Color(0xFF178F80)

val LocalScannerColors = staticCompositionLocalOf { darkScannerColors(DefaultAccent) }

// Token names kept from the dark-only version so every screen follows the active theme.
val ScannerBackground: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.background
val ScannerSurface: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.surface
val ScannerSurfaceAlt: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.surfaceAlt
val ScannerDivider: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.divider
val OnScannerPrimary: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.onPrimary
val OnScannerSecondary: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.onSecondary
val ScannerToolbar: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.toolbar
val ScannerTeal: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.accent
val ScannerAccent: Color @Composable @ReadOnlyComposable get() = LocalScannerColors.current.accent
val ScannerCropGreen = Color(0xFF2ECC40)
