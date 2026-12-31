package com.pikoforge.vexel.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.data.SettingsStore.ThemeMode

private val DarkColorScheme = darkColorScheme(
    primary = VexelColors.DarkPrimary,
    onPrimary = VexelColors.DarkOnPrimary,
    primaryContainer = VexelColors.DarkPrimaryContainer,
    onPrimaryContainer = VexelColors.DarkOnPrimaryContainer,
    secondary = VexelColors.DarkSecondary,
    onSecondary = VexelColors.DarkOnPrimary,
    secondaryContainer = VexelColors.DarkSecondaryContainer,
    onSecondaryContainer = VexelColors.DarkOnSecondaryContainer,
    tertiary = VexelColors.DarkSuccess,
    onTertiary = VexelColors.DarkOnPrimary,
    tertiaryContainer = VexelColors.DarkSurfaceHigh,
    onTertiaryContainer = VexelColors.DarkOnSurface,
    background = VexelColors.DarkBackground,
    onBackground = VexelColors.DarkOnSurface,
    surface = VexelColors.DarkBackground,
    onSurface = VexelColors.DarkOnSurface,
    surfaceVariant = VexelColors.DarkSurfaceHigh,
    onSurfaceVariant = VexelColors.DarkOnSurfaceVariant,
    surfaceContainerLowest = VexelColors.DarkSurfaceLowest,
    surfaceContainerLow = VexelColors.DarkSurfaceLow,
    surfaceContainer = VexelColors.DarkSurfaceContainer,
    surfaceContainerHigh = VexelColors.DarkSurfaceHigh,
    surfaceContainerHighest = VexelColors.DarkSurfaceHighest,
    outline = VexelColors.DarkOutline,
    outlineVariant = VexelColors.DarkOutlineVariant,
    error = VexelColors.DarkError,
    onError = VexelColors.DarkOnPrimary,
    errorContainer = VexelColors.DarkSurfaceHigh,
    onErrorContainer = VexelColors.DarkError,
    scrim = VexelColors.DarkScrim
)

private val LightColorScheme = lightColorScheme(
    primary = VexelColors.LightPrimary,
    onPrimary = VexelColors.LightOnPrimary,
    primaryContainer = VexelColors.LightPrimaryContainer,
    onPrimaryContainer = VexelColors.LightOnPrimaryContainer,
    secondary = VexelColors.LightSecondary,
    onSecondary = VexelColors.LightOnPrimary,
    secondaryContainer = VexelColors.LightSecondaryContainer,
    onSecondaryContainer = VexelColors.LightOnSecondaryContainer,
    tertiary = VexelColors.LightSuccess,
    onTertiary = VexelColors.LightOnPrimary,
    tertiaryContainer = VexelColors.LightSurfaceHigh,
    onTertiaryContainer = VexelColors.LightOnSurface,
    background = VexelColors.LightBackground,
    onBackground = VexelColors.LightOnSurface,
    surface = VexelColors.LightBackground,
    onSurface = VexelColors.LightOnSurface,
    surfaceVariant = VexelColors.LightSurfaceHigh,
    onSurfaceVariant = VexelColors.LightOnSurfaceVariant,
    surfaceContainerLowest = VexelColors.LightSurfaceLowest,
    surfaceContainerLow = VexelColors.LightSurfaceLow,
    surfaceContainer = VexelColors.LightSurfaceContainer,
    surfaceContainerHigh = VexelColors.LightSurfaceHigh,
    surfaceContainerHighest = VexelColors.LightSurfaceHighest,
    outline = VexelColors.LightOutline,
    outlineVariant = VexelColors.LightOutlineVariant,
    error = VexelColors.LightError,
    onError = VexelColors.LightOnPrimary,
    errorContainer = VexelColors.LightSurfaceHigh,
    onErrorContainer = VexelColors.LightError,
    scrim = VexelColors.LightScrim
)

val LocalVexelIsDark = compositionLocalOf { true }

@Composable
fun VexelTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val app = context.applicationContext as? VexelApplication
    val mode = if (app != null) {
        val flowMode by app.settings.themeModeFlow.collectAsState()
        flowMode
    } else {
        ThemeMode.DARK
    }

    val isDark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> darkTheme
    }

    val colorScheme = if (isDark) DarkColorScheme else LightColorScheme
    val palette = if (isDark) DarkVexelPalette else LightVexelPalette

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(
        LocalVexelIsDark provides isDark,
        LocalVexelPalette provides palette
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VexelTypography
        ) {
            Surface(
                color = colorScheme.background,
                contentColor = colorScheme.onBackground,
                content = content
            )
        }
    }
}

/** Border hairline untuk kartu dan pemisah. */
val BorderStrokeWidth = 1.dp

/** Target sentuh minimum untuk WCAG 2.2 AA. */
val MinTouchTarget = 48.dp

/** Jarak minimum antar elemen interaktif. */
val MinTouchSpacing = 8.dp

/** Radius khas Vexel: kartu besar, dialog, dan pill navigasi. */
val VexelCardRadius = 20.dp
val VexelDialogRadius = 24.dp
val VexelPillRadius = 999.dp
