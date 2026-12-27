package com.cineo.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.cineo.core.model.CineoThemeId

data class TvPalette(
    val id: CineoThemeId,
    val background: Color,
    val rail: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentGlow: Color,
    val focusRing: Color,
    val starGold: Color,
    val isDark: Boolean,
)

fun tvPaletteFor(id: CineoThemeId): TvPalette = when (id) {
    CineoThemeId.DARK_CINEMA -> TvPalette(
        id = id,
        background = Color(0xFF090B12),
        rail = Color(0xFF0D111C),
        surface = Color(0xFF141927),
        surfaceElevated = Color(0xFF1E263A),
        border = Color(0xFF28324B),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8),
        accent = Color(0xFF3B82F6),
        accentGlow = Color(0xFF8B5CF6),
        focusRing = Color(0xFFFFFFFF),
        starGold = Color(0xFFFACC15),
        isDark = true,
    )
    CineoThemeId.AMOLED_BLACK -> TvPalette(
        id = id,
        background = Color(0xFF000000),
        rail = Color(0xFF07090E),
        surface = Color(0xFF0E1017),
        surfaceElevated = Color(0xFF191D29),
        border = Color(0xFF2A3042),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF9CA3AF),
        accent = Color(0xFF6366F1),
        accentGlow = Color(0xFFA855F7),
        focusRing = Color(0xFFFFFFFF),
        starGold = Color(0xFFFACC15),
        isDark = true,
    )
    CineoThemeId.MIDNIGHT_SLATE -> TvPalette(
        id = id,
        background = Color(0xFF061016),
        rail = Color(0xFF0A1821),
        surface = Color(0xFF10222E),
        surfaceElevated = Color(0xFF183141),
        border = Color(0xFF244357),
        textPrimary = Color(0xFFF1F5F9),
        textSecondary = Color(0xFF93ACBC),
        accent = Color(0xFF0EA5E9),
        accentGlow = Color(0xFFF59E0B),
        focusRing = Color(0xFFBAE6FD),
        starGold = Color(0xFFFBBF24),
        isDark = true,
    )
    CineoThemeId.LIGHT_EDITORIAL -> TvPalette(
        id = id,
        background = Color(0xFFF8FAFC),
        rail = Color(0xFFFFFFFF),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFE2E8F0),
        border = Color(0xFFCBD5E1),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        accent = Color(0xFF2563EB),
        accentGlow = Color(0xFF7C3AED),
        focusRing = Color(0xFF2563EB),
        starGold = Color(0xFFEAB308),
        isDark = false,
    )
}

val LocalTvPalette = staticCompositionLocalOf { tvPaletteFor(CineoThemeId.DARK_CINEMA) }

@Composable
fun CineoTvTheme(
    themeId: CineoThemeId,
    content: @Composable () -> Unit,
) {
    val palette = tvPaletteFor(themeId)
    val scheme = if (palette.isDark) {
        darkColorScheme(primary = palette.accent, background = palette.background, surface = palette.surface)
    } else {
        lightColorScheme(primary = palette.accent, background = palette.background, surface = palette.surface)
    }
    CompositionLocalProvider(LocalTvPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
