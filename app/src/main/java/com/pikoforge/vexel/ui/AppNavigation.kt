package com.pikoforge.vexel.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pikoforge.vexel.R
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.memory.MemoryTuningController
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.telemetry.TelemetryRepository
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.data.SettingsStore
import com.pikoforge.vexel.ui.components.VexelToastPill
import com.pikoforge.vexel.ui.monitor.MonitorViewModel
import com.pikoforge.vexel.ui.screen.MemoryControlScreen
import com.pikoforge.vexel.ui.screen.MonitorScreen
import com.pikoforge.vexel.ui.screen.OnboardingScreen
import com.pikoforge.vexel.ui.screen.OtomatisasiScreen
import com.pikoforge.vexel.ui.screen.PengaturanScreen
import com.pikoforge.vexel.ui.screen.PowerStatsScreen
import com.pikoforge.vexel.ui.screen.StorageDetailScreen
import com.pikoforge.vexel.ui.screen.UtilitasScreen
import com.pikoforge.vexel.ui.splash.SplashState
import com.pikoforge.vexel.ui.splash.VexelSplashOverlay
import com.pikoforge.vexel.ui.theme.BorderStrokeWidth
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.MinTouchTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class VexelDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector
) {
    data object Monitor : VexelDestination("monitor", R.string.nav_monitor, Icons.Rounded.Speed)
    data object Utilitas : VexelDestination("utilitas", R.string.nav_utilitas, Icons.Rounded.GridView)
    data object Otomatisasi : VexelDestination("otomatisasi", R.string.nav_otomatisasi, Icons.Rounded.AutoAwesome)
    data object Pengaturan : VexelDestination("pengaturan", R.string.nav_pengaturan, Icons.Rounded.Settings)

    companion object {
        val all: List<VexelDestination> = listOf(Monitor, Utilitas, Otomatisasi, Pengaturan)
    }
}

data class MemoryControlRoute(
    val memoryTuningController: MemoryTuningController,
    val capabilityRepository: CapabilityRepository,
    val onDismiss: () -> Unit
) : VexelDestination("memory_control", R.string.memory_tuning_title, Icons.Rounded.Memory)

data class StorageDetailRoute(
    val telemetryRepository: TelemetryRepository,
    val capabilityRepository: CapabilityRepository,
    val rootShell: RootShell,
    val shizukuBridge: ShizukuBridge,
    val onDismiss: () -> Unit
) : VexelDestination("storage_detail", R.string.detail_storage_title, Icons.Rounded.SdStorage)

val LocalVexelToast = compositionLocalOf<(String) -> Unit> { {} }

@Composable
fun AppNavigation(
    onLanguageSelected: (SettingsStore.LanguageMode) -> Unit = {}
) {
    val app = VexelApplication.instance
    val onboarded by app.settings.onboardingCompleteFlow.collectAsState()

    var showSplash by remember { mutableStateOf(!SplashState.hasShownSplashThisProcess) }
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
            if (!onboarded) {
                OnboardingScreen { mode, accepted ->
                    app.settings.setPrivilegeMode(mode)
                    if (accepted) app.settings.setRootRiskAccepted(true)
                    app.settings.setOnboardingComplete(true)
                    app.privilegeManager.refresh()
                    app.capabilityRepository.refresh()
                    VexelLogManager.event("Onboarding", "Selected access mode ${mode.name}")
                }
            } else {
                // Single lifecycle-aware ViewModel owner for Monitor polling
                val monitorViewModel: MonitorViewModel = viewModel(
                    factory = object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(modelClass: Class<T>): T {
                            return MonitorViewModel(
                                telemetryRepository = app.telemetryRepository,
                                memoryTuningController = app.memoryTuningController,
                                networkMonitor = app.networkMonitor,
                                capabilityRepository = app.capabilityRepository,
                                powerStatsStore = app.powerStatsStore
                            ) as T
                        }
                    }
                )

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val obs = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_START -> monitorViewModel.startPolling()
                            Lifecycle.Event.ON_RESUME -> {
                                monitorViewModel.refreshStorageNow()
                                monitorViewModel.recheckCapabilities()
                            }
                            Lifecycle.Event.ON_STOP -> monitorViewModel.stopPolling()
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(obs)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                }

                val destinations = VexelDestination.all
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { destinations.size })
                val scope = rememberCoroutineScope()
                var showPowerStats by remember { mutableStateOf(false) }
                var showMemoryControl by remember { mutableStateOf(false) }
                var showStorageDetail by remember { mutableStateOf(false) }
                val latestBattery by monitorViewModel.battery.collectAsState()

                BackHandler(enabled = showPowerStats || showMemoryControl || showStorageDetail) {
                    showPowerStats = false
                    showMemoryControl = false
                    showStorageDetail = false
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1
                    ) { page ->
                        when (destinations[page]) {
                            VexelDestination.Monitor -> MonitorScreen(
                                viewModel = monitorViewModel,
                                memoryTuningController = app.memoryTuningController,
                                capabilityRepository = app.capabilityRepository,
                                powerActionController = app.powerActionController,
                                settings = app.settings,
                                onOpenPowerStats = { showPowerStats = true },
                                onOpenMemoryControl = { showMemoryControl = true },
                                onOpenStorageDetail = { showStorageDetail = true }
                            )
                            VexelDestination.Utilitas -> UtilitasScreen(
                                settings = app.settings,
                                profilerConfigStore = app.profilerConfigStore,
                                telemetryRepository = app.telemetryRepository
                            )
                            VexelDestination.Otomatisasi -> OtomatisasiScreen(
                                capabilityRepository = app.capabilityRepository
                            )
                            VexelDestination.Pengaturan -> PengaturanScreen(
                                settings = app.settings,
                                onLanguageSelected = onLanguageSelected
                            )
                            is MemoryControlRoute, is StorageDetailRoute -> Unit
                        }
                    }

                    // Solid/high-alpha floating bottom pill bar (anti-ghosting)
                    FloatingPillNavigation(
                        destinations = destinations,
                        currentPage = pagerState.currentPage,
                        onSelectPage = { index ->
                            VexelLogManager.event("Nav", "Switched to tab ${destinations[index].route}")
                            scope.launch { pagerState.animateScrollToPage(index) }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )

                    // Route Statistik Daya di luar tab navigasi bawah
                    AnimatedVisibility(
                        visible = showPowerStats,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(160))
                    ) {
                        PowerStatsScreen(
                            powerStatsStore = app.powerStatsStore,
                            battery = latestBattery,
                            onBack = { showPowerStats = false }
                        )
                    }

                    // Route Kontrol Memori (halaman penuh, non-tab)
                    AnimatedVisibility(
                        visible = showMemoryControl,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(160))
                    ) {
                        MemoryControlScreen(
                            memoryTuningController = app.memoryTuningController,
                            capabilityRepository = app.capabilityRepository,
                            onDismiss = { showMemoryControl = false }
                        )
                    }

                    // Route Detail Penyimpanan (halaman penuh, non-tab)
                    AnimatedVisibility(
                        visible = showStorageDetail,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(160))
                    ) {
                        StorageDetailScreen(
                            telemetryRepository = app.telemetryRepository,
                            capabilityRepository = app.capabilityRepository,
                            rootShell = app.rootShell,
                            shizukuBridge = app.shizukuBridge,
                            onDismiss = { showStorageDetail = false }
                        )
                    }
                }
            }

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

            if (showSplash) {
                VexelSplashOverlay(onFinished = { showSplash = false })
            }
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
        color = palette.cardSurface.copy(alpha = 0.98f),
        border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
        shadowElevation = 6.dp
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
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    animationSpec = tween(durationMillis = 220),
                    label = "pill_bg_$index"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(durationMillis = 220),
                    label = "pill_fg_$index"
                )
                val label = stringResource(destination.labelRes)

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
                        .padding(vertical = 7.dp, horizontal = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = destination.icon,
                            contentDescription = label,
                            modifier = Modifier.size(23.dp),
                            tint = contentColor
                        )
                        Text(
                            text = label,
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
