package com.pikoforge.vexel.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.data.SettingsStore.ThemeMode

// Dark Tactical Minimalism palette (AMOLED-first, WCAG 2.2 AA).
private val DarkColorScheme = darkColorScheme(
    surface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFF2A2A2A),
    background = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFFB3B3B3),
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF065F46),
    onPrimaryContainer = Color(0xFFD1FAE5),
    secondary = Color(0xFF6B7280),
    onSecondary = Color(0xFFFFFFFF),
    error = Color(0xFFF87171),
    onError = Color(0xFF000000),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
    inverseSurface = Color(0xFFF1F1F1),
    inverseOnSurface = Color(0xFF000000),
    inversePrimary = Color(0xFF047857)
)

// Light palette: #047857 with #FFFFFF yields contrast ~5.48:1 (WCAG 2.2 AA pass).
private val LightColorScheme = lightColorScheme(
    surface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFFE5E5E5),
    background = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    onSurfaceVariant = Color(0xFF4B5563),
    primary = Color(0xFF047857),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFF6B7280),
    onSecondary = Color(0xFFFFFFFF),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    inverseSurface = Color(0xFF000000),
    inverseOnSurface = Color(0xFFFFFFFF),
    inversePrimary = Color(0xFF34D399)
)

object VexelSemanticColors {
    val SuccessContainerDark = Color(0xFF065F46)
    val SuccessContainerLight = Color(0xFFD1FAE5)
    val WarningContainerDark = Color(0xFF78350F)
    val WarningContainerLight = Color(0xFFFEF3C7)
}

@Composable
fun VexelTheme(
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val app = context.applicationContext as? VexelApplication
    val mode = if (app != null) {
        val flowMode by app.settings.themeModeFlow.collectAsState()
        flowMode
    } else {
        ThemeMode.SYSTEM
    }

    val isDark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isDark ->
            dynamicDarkColorScheme(context)
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)
        isDark -> DarkColorScheme
        else -> LightColorScheme
    }

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                // Dark background requires light icons (isAppearanceLight* = false).
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

/** Token border tipis untuk kartu dan divider. */
val BorderStrokeWidth = 1.dp

/** Target sentuh minimum untuk aksesibilitas WCAG 2.2 AA. */
val MinTouchTarget = 48.dp

/** Jarak minimum antar elemen interaktif. */
val MinTouchSpacing = 8.dp
