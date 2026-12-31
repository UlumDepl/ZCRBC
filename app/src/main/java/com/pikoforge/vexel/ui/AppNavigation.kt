package com.pikoforge.vexel.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.ui.components.VexelToastPill
import com.pikoforge.vexel.ui.screen.MonitorScreen
import com.pikoforge.vexel.ui.screen.OnboardingScreen
import com.pikoforge.vexel.ui.screen.PengaturanScreen
import com.pikoforge.vexel.ui.screen.TweaksScreen
import com.pikoforge.vexel.ui.screen.UtilitasScreen
import com.pikoforge.vexel.ui.theme.BorderStrokeWidth
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.MinTouchTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class VexelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    data object Monitor : VexelDestination("monitor", "Monitor", Icons.Rounded.Speed)
    data object Tweak : VexelDestination("tweak", "Tweaks", Icons.Rounded.Tune)
    data object Utilitas : VexelDestination("utilitas", "Utilitas", Icons.Rounded.GridView)
    data object Pengaturan : VexelDestination("pengaturan", "Pengaturan", Icons.Rounded.Settings)

    companion object {
        val all: List<VexelDestination> = listOf(Monitor, Tweak, Utilitas, Pengaturan)
    }
}

val LocalVexelToast = compositionLocalOf<(String) -> Unit> { {} }

@Composable
fun AppNavigation() {
    val app = VexelApplication.instance
    val onboarded by app.settings.onboardingCompleteFlow.collectAsState()

    if (!onboarded) {
        OnboardingScreen { mode, accepted ->
            app.settings.setPrivilegeMode(mode)
            if (accepted) app.settings.setRootRiskAccepted(true)
            app.settings.setOnboardingComplete(true)
            app.privilegeManager.refresh()
        }
        return
    }

    val destinations = VexelDestination.all
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { destinations.size })
    val scope = rememberCoroutineScope()

    var toastMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2600L)
            toastMessage = null
        }
    }

    CompositionLocalProvider(
        LocalVexelToast provides { msg -> toastMessage = msg }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1
            ) { page ->
                when (destinations[page]) {
                    VexelDestination.Monitor -> MonitorScreen(
                        telemetryCoordinator = app.telemetryCoordinator,
                        privilegeManager = app.privilegeManager,
                        rootShell = app.rootShell
                    )
                    VexelDestination.Tweak -> TweaksScreen(
                        tweakEngine = app.tweakEngine,
                        privilegeManager = app.privilegeManager
                    )
                    VexelDestination.Utilitas -> UtilitasScreen(
                        gameSessionTracker = app.gameSessionTracker,
                        gameSessionStore = app.gameSessionStore
                    )
                    VexelDestination.Pengaturan -> PengaturanScreen(
                        settings = app.settings,
                        privilegeManager = app.privilegeManager
                    )
                }
            }

            // Floating toast pill above bottom pill bar
            AnimatedVisibility(
                visible = toastMessage != null,
                enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(180)) + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 84.dp)
            ) {
                VexelToastPill(message = toastMessage.orEmpty())
            }

            // Floating bottom pill navigation bar
            FloatingPillNavigation(
                destinations = destinations,
                currentPage = pagerState.currentPage,
                onSelectPage = { index ->
                    scope.launch {
                        pagerState.animateScrollToPage(index)
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun FloatingPillNavigation(
    destinations: List<VexelDestination>,
    currentPage: Int,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val pillShape = RoundedCornerShape(percent = 50)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = pillShape,
        color = palette.cardSurface.copy(alpha = 0.96f),
        border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            destinations.forEachIndexed { index, destination ->
                val selected = currentPage == index
                val containerColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(durationMillis = 220),
                    label = "pill_bg_$index"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(durationMillis = 220),
                    label = "pill_fg_$index"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = MinTouchTarget)
                        .clip(pillShape)
                        .background(containerColor)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelectPage(index) }
                        )
                        .padding(vertical = 7.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = destination.icon,
                            contentDescription = destination.label,
                            modifier = Modifier.size(22.dp),
                            tint = contentColor
                        )
                        Text(
                            text = destination.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
