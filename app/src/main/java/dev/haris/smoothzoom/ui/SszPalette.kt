package dev.haris.smoothzoom.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Fixed semantic palette inspired by Apple's grouped system surfaces.
 * It is deliberately independent of Android Monet / wallpaper extraction.
 */
internal data class SszColors(
    val pageBackground: Color,
    val groupedSurface: Color,
    val secondaryGroupedSurface: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val tertiaryText: Color,
    val separator: Color,
    val accent: Color,
    val accentContainer: Color,
    val positive: Color,
    val warning: Color,
    val negative: Color
) {
    companion object {
        val Light = SszColors(
            pageBackground = Color(0xFFF2F2F7),
            groupedSurface = Color(0xFFFFFFFF),
            secondaryGroupedSurface = Color(0xFFF7F7FA),
            primaryText = Color(0xFF111114),
            secondaryText = Color(0xFF73737A),
            tertiaryText = Color(0xFF98989F),
            separator = Color(0xFFD8D8DE),
            accent = Color(0xFF007AFF),
            accentContainer = Color(0xFFE5F1FF),
            positive = Color(0xFF248A3D),
            warning = Color(0xFFB86A00),
            negative = Color(0xFFD72D25)
        )

        val Dark = SszColors(
            pageBackground = Color(0xFF000000),
            groupedSurface = Color(0xFF1C1C1E),
            secondaryGroupedSurface = Color(0xFF2C2C2E),
            primaryText = Color(0xFFF5F5F7),
            secondaryText = Color(0xFF98989F),
            tertiaryText = Color(0xFF6F6F76),
            separator = Color(0xFF3A3A3C),
            accent = Color(0xFF0A84FF),
            accentContainer = Color(0xFF102E4C),
            positive = Color(0xFF30D158),
            warning = Color(0xFFFF9F0A),
            negative = Color(0xFFFF453A)
        )
    }
}

internal val LocalSszColors = staticCompositionLocalOf { SszColors.Light }

internal object SszPalette {
    val current: SszColors
        @Composable get() = LocalSszColors.current
}
