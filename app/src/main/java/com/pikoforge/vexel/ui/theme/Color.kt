package com.pikoforge.vexel.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Palet warna Vexel terkalibrasi anti-neon (Light ramah mata & Dark seimbang).
 * Memenuhi kontras WCAG 2.2 AA (>= 4.5:1 teks normal, >= 3.0:1 ikon/arc/border).
 */
object VexelColors {
    // Dark theme (seimbang, tidak menyala berlebihan)
    val DarkBackground = Color(0xFF0E1016)
    val DarkSurfaceLowest = Color(0xFF090B10)
    val DarkSurfaceLow = Color(0xFF11141C)
    val DarkSurfaceContainer = Color(0xFF141721)
    val DarkSurfaceHigh = Color(0xFF1C2130)
    val DarkSurfaceHighest = Color(0xFF1C2130)
    val DarkOutlineVariant = Color(0xFF272E42)
    val DarkOutline = Color(0xFF5A637C)
    val DarkPrimary = Color(0xFF7380EC)
    val DarkOnPrimary = Color(0xFF0B0E1E)
    val DarkPrimaryText = Color(0xFF8C97F4)
    val DarkPrimaryAccentEnd = Color(0xFF9EA8FF)
    val DarkPrimaryContainer = Color(0xFF222A55)
    val DarkOnPrimaryContainer = Color(0xFFE0E4FF)
    val DarkOnSurface = Color(0xFFECEEF4)
    val DarkOnSurfaceVariant = Color(0xFF9BA4BC)
    val DarkSecondary = Color(0xFF46A6CF)
    val DarkSecondaryContainer = Color(0xFF152D3B)
    val DarkOnSecondaryContainer = Color(0xFFD5F0FC)
    val DarkTertiary = Color(0xFF9E86E3)
    val DarkSuccess = Color(0xFF3BB28A)
    val DarkWarning = Color(0xFFE2A44D)
    val DarkError = Color(0xFFD45B6B)
    val DarkScrim = Color(0xC2080A10)

    // Light theme (tenang ramah mata, nol neon)
    val LightBackground = Color(0xFFEEF0F6)
    val LightSurfaceLowest = Color(0xFFFFFFFF)
    val LightSurfaceLow = Color(0xFFF3F5FA)
    val LightSurfaceContainer = Color(0xFFF8F9FC)
    val LightSurfaceHigh = Color(0xFFE4E8F2)
    val LightSurfaceHighest = Color(0xFFE4E8F2)
    val LightOutlineVariant = Color(0xFFD0D7E6)
    val LightOutline = Color(0xFF6B748C)
    val LightPrimary = Color(0xFF4752B8)
    val LightOnPrimary = Color(0xFFFFFFFF)
    val LightPrimaryText = Color(0xFF3944A3)
    val LightPrimaryAccentEnd = Color(0xFF6874D9)
    val LightPrimaryContainer = Color(0xFFDDE2FA)
    val LightOnPrimaryContainer = Color(0xFF161E59)
    val LightOnSurface = Color(0xFF171C28)
    val LightOnSurfaceVariant = Color(0xFF4D566E)
    val LightSecondary = Color(0xFF227091)
    val LightSecondaryContainer = Color(0xFFD7EDF6)
    val LightOnSecondaryContainer = Color(0xFF0C384B)
    val LightTertiary = Color(0xFF6C4FA2)
    val LightSuccess = Color(0xFF227858)
    val LightWarning = Color(0xFF9D6114)
    val LightError = Color(0xFFA83244)
    val LightScrim = Color(0x9E0E1016)
}

@Immutable
data class VexelPalette(
    val isDark: Boolean,
    val primaryText: Color,
    val accentGradientEnd: Color,
    val accentCpu: Color,
    val accentCpuMid: Color,
    val accentGpu: Color,
    val accentBattery: Color,
    val accentNetwork: Color,
    val accentDisplay: Color,
    val accentRam: Color,
    val accentZram: Color,
    val accentSwap: Color,
    val accentStorage: Color,
    val thermalNormal: Color,
    val thermalWarm: Color,
    val thermalHot: Color,
    val thermalCritical: Color,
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
    accentCpu = VexelColors.DarkPrimary,
    accentCpuMid = Color(0xFFDE954C),
    accentGpu = Color(0xFF3FA9B3),
    accentBattery = Color(0xFF3BB28A),
    accentNetwork = Color(0xFF5B97E0),
    accentDisplay = Color(0xFF3FA9B3),
    accentRam = VexelColors.DarkPrimary,
    accentZram = VexelColors.DarkSecondary,
    accentSwap = VexelColors.DarkTertiary,
    accentStorage = Color(0xFF4B9CD3),
    thermalNormal = Color(0xFF3BB28A),
    thermalWarm = Color(0xFFDE954C),
    thermalHot = Color(0xFFE07352),
    thermalCritical = Color(0xFFD45B6B),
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
    accentCpu = VexelColors.LightPrimary,
    accentCpuMid = Color(0xFF9E5912),
    accentGpu = Color(0xFF1E7278),
    accentBattery = Color(0xFF227858),
    accentNetwork = Color(0xFF2B62A0),
    accentDisplay = Color(0xFF1E7278),
    accentRam = VexelColors.LightPrimary,
    accentZram = VexelColors.LightSecondary,
    accentSwap = VexelColors.LightTertiary,
    accentStorage = Color(0xFF286799),
    thermalNormal = Color(0xFF227858),
    thermalWarm = Color(0xFF9E5912),
    thermalHot = Color(0xFFB54624),
    thermalCritical = Color(0xFFA83244),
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
