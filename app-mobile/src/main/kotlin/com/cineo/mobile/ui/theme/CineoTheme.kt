package com.cineo.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.cineo.core.model.CineoThemeId

data class CineoPalette(
    val id: CineoThemeId,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentGlow: Color,
    val badgeNew: Color,
    val starGold: Color,
    val navBar: Color,
    val isDark: Boolean,
)

fun paletteFor(id: CineoThemeId): CineoPalette = when (id) {
    CineoThemeId.DARK_CINEMA -> CineoPalette(
        id = id,
        background = Color(0xFF0B0D14),
        surface = Color(0xFF141824),
        surfaceElevated = Color(0xFF1C2233),
        border = Color(0xFF283047),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8),
        accent = Color(0xFF3B82F6),
        accentGlow = Color(0xFF8B5CF6),
        badgeNew = Color(0xFF2563EB),
        starGold = Color(0xFFFACC15),
        navBar = Color(0xE0131825),
        isDark = true,
    )
    CineoThemeId.AMOLED_BLACK -> CineoPalette(
        id = id,
        background = Color(0xFF000000),
        surface = Color(0xFF0D0F14),
        surfaceElevated = Color(0xFF171A23),
        border = Color(0xFF252A38),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF9CA3AF),
        accent = Color(0xFF6366F1),
        accentGlow = Color(0xFFA855F7),
        badgeNew = Color(0xFF4F46E5),
        starGold = Color(0xFFFACC15),
        navBar = Color(0xE6080A0F),
        isDark = true,
    )
    CineoThemeId.MIDNIGHT_SLATE -> CineoPalette(
        id = id,
        background = Color(0xFF071117),
        surface = Color(0xFF0E1D26),
        surfaceElevated = Color(0xFF152936),
        border = Color(0xFF213C4E),
        textPrimary = Color(0xFFF1F5F9),
        textSecondary = Color(0xFF8FA7B8),
        accent = Color(0xFF0EA5E9),
        accentGlow = Color(0xFFF59E0B),
        badgeNew = Color(0xFF0284C7),
        starGold = Color(0xFFFBBF24),
        navBar = Color(0xE60B1821),
        isDark = true,
    )
    CineoThemeId.LIGHT_EDITORIAL -> CineoPalette(
        id = id,
        background = Color(0xFFFFFFFF),
        surface = Color(0xFFF1F3F7),
        surfaceElevated = Color(0xFFE5E9F0),
        border = Color(0xFFD9E0EB),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF64748B),
        accent = Color(0xFF2563EB),
        accentGlow = Color(0xFF7C3AED),
        badgeNew = Color(0xFF2563EB),
        starGold = Color(0xFFEAB308),
        navBar = Color(0xF5FFFFFF),
        isDark = false,
    )
}

val LocalCineoPalette = staticCompositionLocalOf { paletteFor(CineoThemeId.DARK_CINEMA) }

@Composable
fun CineoTheme(
    themeId: CineoThemeId,
    content: @Composable () -> Unit,
) {
    val palette = paletteFor(themeId)
    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.accent,
            secondary = palette.accentGlow,
            background = palette.background,
            surface = palette.surface,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            secondary = palette.accentGlow,
            background = palette.background,
            surface = palette.surface,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
        )
    }

    CompositionLocalProvider(LocalCineoPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
