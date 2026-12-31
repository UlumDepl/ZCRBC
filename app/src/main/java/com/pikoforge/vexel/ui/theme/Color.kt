package com.pikoforge.vexel.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Palet warna Vexel diturunkan dari logo V pita periwinkle-indigo (#0E0F14 / #6F7CFB / #EEEFF3).
 * Rasio kontras utama diverifikasi untuk WCAG 2.2 AA (>= 4.5:1 teks normal).
 */
object VexelColors {
    // Dark theme (utama)
    val DarkBackground = Color(0xFF0E0F14)
    val DarkSurfaceLowest = Color(0xFF08090D)
    val DarkSurfaceLow = Color(0xFF12141B)
    val DarkSurfaceContainer = Color(0xFF171A24)
    val DarkSurfaceHigh = Color(0xFF1F2330)
    val DarkSurfaceHighest = Color(0xFF282D3D)
    val DarkOutlineVariant = Color(0xFF262B3B)
    val DarkOutline = Color(0xFF5C637C)
    val DarkPrimary = Color(0xFF6F7CFB)
    val DarkOnPrimary = Color(0xFF090C1E)
    val DarkPrimaryText = Color(0xFF8490FC)
    val DarkPrimaryAccentEnd = Color(0xFF9EA8FF)
    val DarkPrimaryContainer = Color(0xFF212957)
    val DarkOnPrimaryContainer = Color(0xFFDFE3FF)
    val DarkOnSurface = Color(0xFFEEEFF3)
    val DarkOnSurfaceVariant = Color(0xFFA6ACBF)
    val DarkSecondary = Color(0xFFAEB4CC)
    val DarkSecondaryContainer = Color(0xFF232838)
    val DarkOnSecondaryContainer = Color(0xFFE6E9F5)
    val DarkSuccess = Color(0xFF47D1A2)
    val DarkWarning = Color(0xFFF2BD60)
    val DarkError = Color(0xFFF27482)
    val DarkScrim = Color(0xB808090D)

    // Light theme (pendamping AA)
    val LightBackground = Color(0xFFF4F5F8)
    val LightSurfaceLowest = Color(0xFFFFFFFF)
    val LightSurfaceLow = Color(0xFFF9FAFC)
    val LightSurfaceContainer = Color(0xFFFFFFFF)
    val LightSurfaceHigh = Color(0xFFEAECEF)
    val LightSurfaceHighest = Color(0xFFDDE1EB)
    val LightOutlineVariant = Color(0xFFD6DBE8)
    val LightOutline = Color(0xFF747C94)
    val LightPrimary = Color(0xFF4353C7)
    val LightOnPrimary = Color(0xFFFFFFFF)
    val LightPrimaryText = Color(0xFF3645B3)
    val LightPrimaryAccentEnd = Color(0xFF6F7CFB)
    val LightPrimaryContainer = Color(0xFFDFE4FF)
    val LightOnPrimaryContainer = Color(0xFF131C57)
    val LightOnSurface = Color(0xFF11131A)
    val LightOnSurfaceVariant = Color(0xFF4B5266)
    val LightSecondary = Color(0xFF4C536B)
    val LightSecondaryContainer = Color(0xFFE3E6F0)
    val LightOnSecondaryContainer = Color(0xFF1B2030)
    val LightSuccess = Color(0xFF147A58)
    val LightWarning = Color(0xFF9A6200)
    val LightError = Color(0xFFC63748)
    val LightScrim = Color(0x9908090D)
}

@Immutable
data class VexelPalette(
    val isDark: Boolean,
    val primaryText: Color,
    val accentGradientEnd: Color,
    val cardSurface: Color,
    val tileSurface: Color,
    val track: Color,
    val borderSubtle: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val scrim: Color,
    val badgeBg: Color,
    val badgeFg: Color
)

val DarkVexelPalette = VexelPalette(
    isDark = true,
    primaryText = VexelColors.DarkPrimaryText,
    accentGradientEnd = VexelColors.DarkPrimaryAccentEnd,
    cardSurface = VexelColors.DarkSurfaceContainer,
    tileSurface = VexelColors.DarkSurfaceHigh,
    track = VexelColors.DarkSurfaceHighest,
    borderSubtle = VexelColors.DarkOutlineVariant,
    success = VexelColors.DarkSuccess,
    warning = VexelColors.DarkWarning,
    danger = VexelColors.DarkError,
    scrim = VexelColors.DarkScrim,
    badgeBg = VexelColors.DarkPrimaryContainer,
    badgeFg = VexelColors.DarkOnPrimaryContainer
)

val LightVexelPalette = VexelPalette(
    isDark = false,
    primaryText = VexelColors.LightPrimaryText,
    accentGradientEnd = VexelColors.LightPrimaryAccentEnd,
    cardSurface = VexelColors.LightSurfaceContainer,
    tileSurface = VexelColors.LightSurfaceHigh,
    track = VexelColors.LightSurfaceHighest,
    borderSubtle = VexelColors.LightOutlineVariant,
    success = VexelColors.LightSuccess,
    warning = VexelColors.LightWarning,
    danger = VexelColors.LightError,
    scrim = VexelColors.LightScrim,
    badgeBg = VexelColors.LightPrimaryContainer,
    badgeFg = VexelColors.LightOnPrimaryContainer
)

val LocalVexelPalette = staticCompositionLocalOf { DarkVexelPalette }
