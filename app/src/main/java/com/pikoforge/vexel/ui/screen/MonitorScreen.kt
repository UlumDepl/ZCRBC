package com.pikoforge.vexel.ui.screen

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.capability.DeviceCapabilities
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.memory.MemoryOverviewSnapshot
import com.pikoforge.vexel.core.memory.MemoryTuningController
import com.pikoforge.vexel.core.power.PowerAction
import com.pikoforge.vexel.core.power.PowerActionController
import com.pikoforge.vexel.core.power.PowerActionResult
import com.pikoforge.vexel.core.telemetry.AvailabilityStatus
import com.pikoforge.vexel.core.telemetry.BatterySnapshot
import com.pikoforge.vexel.core.telemetry.CpuClusterSnapshot
import com.pikoforge.vexel.core.telemetry.CpuCoreSnapshot
import com.pikoforge.vexel.core.telemetry.CpuDetailSnapshot
import com.pikoforge.vexel.core.telemetry.DeviceIdentitySnapshot
import com.pikoforge.vexel.core.telemetry.GpuDisplaySnapshot
import com.pikoforge.vexel.core.telemetry.LiveNetworkState
import com.pikoforge.vexel.core.telemetry.StorageSnapshot
import com.pikoforge.vexel.core.telemetry.TelemetryRepository
import com.pikoforge.vexel.core.telemetry.ThermalOverviewSnapshot
import com.pikoforge.vexel.data.SettingsStore
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.DynamicThermometerIcon
import com.pikoforge.vexel.ui.components.KeyValueRow
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelCircularIconButton
import com.pikoforge.vexel.ui.components.VexelConcentricMemoryRings
import com.pikoforge.vexel.ui.components.VexelRadarWaveform
import com.pikoforge.vexel.ui.components.VexelRingGauge
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.monitor.MonitorViewModel
import com.pikoforge.vexel.ui.theme.LocalVexelIsDark
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.launch
import java.util.Locale

private enum class MonitorSheet {
    POWER, CPU, NETWORK, THERMAL, DISPLAY_GPU, MEMORY, STORAGE, DEVICE, ACCESS_STATUS
}

@Composable
fun MonitorScreen(
    viewModel: MonitorViewModel,
    memoryTuningController: MemoryTuningController,
    capabilityRepository: CapabilityRepository,
    powerActionController: PowerActionController,
    settings: SettingsStore,
    onOpenPowerStats: () -> Unit = {}
) {
    val caps by capabilityRepository.capabilitiesFlow.collectAsState()
    val cpuDetail by viewModel.cpuDetail.collectAsState()
    val cpuHistory by viewModel.cpuHistory.collectAsState()
    val thermal by viewModel.thermal.collectAsState()
    val gpuDisplay by viewModel.gpuDisplay.collectAsState()
    val gpuHistory by viewModel.gpuHistory.collectAsState()
    val battery by viewModel.battery.collectAsState()
    val network by viewModel.networkState.collectAsState()
    val netSamples by viewModel.networkSamples.collectAsState()
    val memory by viewModel.memory.collectAsState()
    val storage by viewModel.storage.collectAsState()
    val deviceInfo by viewModel.deviceInfo.collectAsState()
    val cpuCardMode by settings.cpuCardModeFlow.collectAsState()

    val isDark = LocalVexelIsDark.current
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val themeFollowMsg = stringResource(R.string.theme_follow_system_toast)

    val reduceMotion = remember(context) {
        Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1000
        ) <= 0
    }

    var activeSheet by remember { mutableStateOf<MonitorSheet?>(null) }
    var pendingPower by remember { mutableStateOf<PowerAction?>(null) }
    var confirmDropCache by remember { mutableStateOf(false) }

    val blurActive = pendingPower != null || confirmDropCache

    Column(
        modifier = Modifier
            .fillMaxSize()
            .vexelBackdropBlur(blurActive)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        // Header: ONLY bold "Monitor" on left, EXACT 2 symmetric circular buttons on right
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.nav_monitor),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VexelCircularIconButton(
                    onClick = {
                        val next = if (isDark) SettingsStore.ThemeMode.LIGHT else SettingsStore.ThemeMode.DARK
                        settings.setThemeMode(next)
                        VexelLogManager.updateUiPreferences(
                            languageLabel = settings.getLanguageMode().name,
                            themeLabel = next.name
                        )
                        VexelLogManager.event("Monitor", "Tema diubah ke ${next.name}")
                    },
                    onLongClick = {
                        settings.setThemeMode(SettingsStore.ThemeMode.SYSTEM)
                        VexelLogManager.updateUiPreferences(
                            languageLabel = settings.getLanguageMode().name,
                            themeLabel = SettingsStore.ThemeMode.SYSTEM.name
                        )
                        VexelLogManager.event("Monitor", "Tema direset mengikuti sistem")
                        showToast(themeFollowMsg)
                    },
                    contentDescription = if (isDark) stringResource(R.string.theme_switch_light) else stringResource(R.string.theme_switch_dark)
                ) {
                    Icon(
                        imageVector = if (isDark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
                VexelCircularIconButton(
                    onClick = { activeSheet = MonitorSheet.POWER },
                    contentDescription = stringResource(R.string.power_control)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = palette.danger,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // 1. Dual-Mode CPU Card (more menu button: persistent Batang per inti toggle)
        CpuDualModeCard(
            detail = cpuDetail,
            history = cpuHistory,
            displayMode = cpuCardMode,
            reduceMotion = reduceMotion,
            onToggleMode = { next -> settings.setCpuCardDisplayMode(next) },
            onClick = { activeSheet = MonitorSheet.CPU }
        )

        // 2. Symmetric 2x3 Grid
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BatteryTileCard(
                battery = battery,
                onClick = {
                    VexelLogManager.event("Monitor", "Membuka Statistik Daya")
                    onOpenPowerStats()
                },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            NetworkTileCard(
                network = network,
                onClick = { activeSheet = MonitorSheet.NETWORK },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ThermalTileCard(
                thermal = thermal,
                onClick = { activeSheet = MonitorSheet.THERMAL },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            DisplayGpuTileCard(
                gpuDisplay = gpuDisplay,
                onClick = { activeSheet = MonitorSheet.DISPLAY_GPU },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Memory3RingCard(
                memory = memory,
                onClick = { activeSheet = MonitorSheet.MEMORY },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            StorageRingCard(
                storage = storage,
                onClick = { activeSheet = MonitorSheet.STORAGE },
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }

        // 3. Access Status Card (di atas Identitas Perangkat)
        AccessStatusCard(
            caps = caps,
            onClick = { activeSheet = MonitorSheet.ACCESS_STATUS }
        )

        // 4. Device Identity Card (diperbesar & informatif)
        DeviceIdentityCard(
            info = deviceInfo,
            onClick = { activeSheet = MonitorSheet.DEVICE }
        )

        Spacer(
            modifier = Modifier
                .navigationBarsPadding()
                .height(108.dp)
        )
    }

    // --- Non-blocking Detail Bottom Sheets ---
    when (activeSheet) {
        MonitorSheet.POWER -> PowerSheet(
            actions = powerActionController.availableActions(),
            canExecute = caps.canExecutePower,
            onPick = { act -> activeSheet = null; pendingPower = act },
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.CPU -> CpuDetailBottomSheet(
            detail = cpuDetail,
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.NETWORK -> NetworkDetailSheet(
            network = network,
            samples = netSamples,
            reduceMotion = reduceMotion,
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.THERMAL -> ThermalDetailSheet(
            thermal = thermal,
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.DISPLAY_GPU -> DisplayGpuDetailSheet(
            gpuDisplay = gpuDisplay,
            samples = gpuHistory,
            reduceMotion = reduceMotion,
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.MEMORY -> MemoryTuningSheet(
            memory = memory,
            canTune = caps.canWriteVmTuning,
            controller = memoryTuningController,
            onRecheckRoot = { viewModel.recheckCapabilities() },
            onRequestDropCache = { confirmDropCache = true },
            onRefreshMemory = { viewModel.refreshMemoryNow() },
            onToast = showToast,
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.STORAGE -> StorageDetailBottomSheet(
            storage = storage,
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.DEVICE -> DeviceDetailSheet(
            info = deviceInfo,
            onDismiss = { activeSheet = null }
        )
        MonitorSheet.ACCESS_STATUS -> AccessStatusDetailSheet(
            caps = caps,
            onRecheck = { viewModel.recheckCapabilities() },
            onDismiss = { activeSheet = null }
        )
        null -> Unit
    }

    val confirmPwr = pendingPower
    if (confirmPwr != null) {
        VexelBlurredDialog(
            onDismissRequest = { pendingPower = null },
            title = confirmPwr.label,
            confirmText = stringResource(R.string.action_continue),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { pendingPower = null },
            onConfirm = {
                pendingPower = null
                scope.launch {
                    when (val res = powerActionController.execute(confirmPwr)) {
                        PowerActionResult.Executed -> showToast("${confirmPwr.label} OK")
                        is PowerActionResult.Denied -> showToast(res.reason)
                        is PowerActionResult.Failed -> showToast(res.reason)
                    }
                }
            }
        ) {
            Text(
                text = confirmPwr.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (confirmDropCache) {
        VexelBlurredDialog(
            onDismissRequest = { confirmDropCache = false },
            title = stringResource(R.string.drop_page_cache),
            confirmText = stringResource(R.string.action_clear),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { confirmDropCache = false },
            onConfirm = {
                confirmDropCache = false
                scope.launch {
                    val res = memoryTuningController.dropPageCache()
                    showToast(
                        when (res) {
                            is TweakResult.Success -> res.message
                            is TweakResult.IoError -> res.message
                            else -> "Error"
                        }
                    )
                    viewModel.refreshMemoryNow()
                }
            }
        ) {
            Text(
                text = stringResource(R.string.drop_page_cache_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CpuDualModeCard(
    detail: CpuDetailSnapshot?,
    history: List<Float>,
    displayMode: SettingsStore.CpuCardDisplayMode,
    reduceMotion: Boolean,
    onToggleMode: (SettingsStore.CpuCardDisplayMode) -> Unit,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    var menuOpen by remember { mutableStateOf(false) }

    val totalUtil = detail?.totalUtilization?.value
    val hasTrueLoad = detail?.totalUtilization?.status == AvailabilityStatus.OK && totalUtil != null
    val isBars = displayMode == SettingsStore.CpuCardDisplayMode.CORE_BARS
    val distinctCores = remember(detail?.cores) {
        detail?.cores?.distinctBy { it.coreId }?.sortedBy { it.coreId }.orEmpty()
    }

    val headerValue = when {
        detail == null -> "--"
        hasTrueLoad -> "${String.format(Locale.US, "%.0f", totalUtil)}%"
        else -> stringResource(R.string.scale_freq_label)
    }

    // Clip card cleanly for edge-to-edge area waveform in Mode 2
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.cardSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Mode 2 background edge-to-edge area waveform
            if (!isBars && history.size >= 2) {
                CpuAreaWaveformBackground(
                    samples = history,
                    accentColor = palette.accentCpu,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .align(Alignment.BottomCenter)
                )
            }

            Column(modifier = Modifier.padding(14.dp)) {
                // Header row with isolated 48x48dp overflow menu button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isBars) {
                                stringResource(R.string.cpu_status_title)
                            } else {
                                if (hasTrueLoad) {
                                    stringResource(R.string.cpu_load_prefix, headerValue)
                                } else {
                                    stringResource(R.string.cpu_scale_prefix, stringResource(R.string.scale_freq_label))
                                }
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isBars) MaterialTheme.colorScheme.onSurface else palette.primaryText,
                            maxLines = 1
                        )
                        Text(
                            text = detail?.let { "${it.socName} · ${it.onlineCores}/${it.totalCores}" } ?: stringResource(R.string.loading),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isBars) {
                        Text(
                            text = headerValue,
                            style = if (hasTrueLoad) MaterialTheme.typography.titleLarge.tabular() else MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (hasTrueLoad) palette.accentCpu else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.cpu_display_options),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            containerColor = palette.cardSurface
                        ) {
                            DropdownMenuItem(
                                modifier = Modifier.heightIn(min = 48.dp),
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.cpu_bars_per_core),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (isBars) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = palette.accentCpu,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    menuOpen = false
                                    onToggleMode(
                                        if (isBars) SettingsStore.CpuCardDisplayMode.WAVEFORM_FREQ
                                        else SettingsStore.CpuCardDisplayMode.CORE_BARS
                                    )
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (detail == null) {
                    Text(
                        text = stringResource(R.string.loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (isBars) {
                    // Model 1: fat rounded capsule bars per core + cluster divider lines
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        detail.clusters.forEachIndexed { cIdx, cluster ->
                            val clusterCores = cluster.coreIds.distinct().mapNotNull { id ->
                                distinctCores.firstOrNull { it.coreId == id }
                            }
                            Row(
                                modifier = Modifier.weight(clusterCores.size.coerceAtLeast(1).toFloat()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                clusterCores.forEach { core ->
                                    val ratio = computeCoreBarRatio(core)
                                    FatCpuCapsuleBar(
                                        core = core,
                                        ratio = ratio,
                                        reduceMotion = reduceMotion,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            if (cIdx < detail.clusters.lastIndex) {
                                Spacer(Modifier.width(4.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Colored horizontal cluster divider bar + centered cluster name
                    val clusterColors = listOf(palette.accentCpu, palette.accentZram, palette.accentSwap)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        detail.clusters.forEachIndexed { cIdx, cluster ->
                            val cc = clusterColors[cIdx % clusterColors.size]
                            Column(
                                modifier = Modifier.weight(cluster.coreIds.size.coerceAtLeast(1).toFloat()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(cc.copy(alpha = 0.78f))
                                )
                                Text(
                                    text = cluster.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                } else {
                    // Model 2: grid 2 kolom murni dari inti unik (sel ganjil terakhir dipusatkan)
                    val rows = distinctCores.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        rows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (pair.size == 1) {
                                    val core = pair.first()
                                    Spacer(Modifier.weight(0.5f))
                                    Text(
                                        text = if (!core.isOnline) "Offline" else core.currentFreqKhz?.let { "${it / 1000L} MHz" } ?: "N/A",
                                        style = MaterialTheme.typography.titleSmall.tabular(),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.weight(0.5f))
                                } else {
                                    pair.forEach { core ->
                                        Text(
                                            text = if (!core.isOnline) "Offline" else core.currentFreqKhz?.let { "${it / 1000L} MHz" } ?: "N/A",
                                            style = MaterialTheme.typography.titleSmall.tabular(),
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

private fun computeCoreBarRatio(core: CpuCoreSnapshot): Float {
    return when {
        !core.isOnline -> 0f
        core.utilizationPercent != null -> (core.utilizationPercent / 100.0).toFloat().coerceIn(0.05f, 1f)
        core.currentFreqKhz != null && core.maxFreqKhz != null && core.maxFreqKhz > 0L -> {
            val minF = core.minFreqKhz ?: 0L
            val span = (core.maxFreqKhz - minF).coerceAtLeast(1L)
            ((core.currentFreqKhz - minF).toFloat() / span.toFloat()).coerceIn(0.08f, 1f)
        }
        else -> 0.08f
    }
}

@Composable
private fun FatCpuCapsuleBar(
    core: CpuCoreSnapshot,
    ratio: Float,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val fill by animateFloatAsState(
        targetValue = ratio,
        animationSpec = if (reduceMotion) tween(0) else tween(320, easing = FastOutSlowInEasing),
        label = "fat_c${core.coreId}"
    )
    // Progressive anti-neon bar colors: 0-59% Vexel accent, 60-84% amber, >=85% soft crimson
    val barColor = when {
        !core.isOnline -> palette.track
        ratio >= 0.85f -> palette.danger
        ratio >= 0.60f -> palette.accentCpuMid
        else -> palette.accentCpu
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.track),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fill)
                    .clip(RoundedCornerShape(10.dp))
                    .background(barColor)
            )
        }
        Text(
            text = when {
                !core.isOnline -> "Off"
                core.utilizationPercent != null -> "${String.format(Locale.US, "%.0f", core.utilizationPercent)}%"
                core.currentFreqKhz != null -> "${core.currentFreqKhz / 1000L}"
                else -> "-"
            },
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = "cpu${core.coreId}",
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun CpuAreaWaveformBackground(
    samples: List<Float>,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val fillTop = accentColor.copy(alpha = 0.24f)
    val fillBottom = accentColor.copy(alpha = 0.03f)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (samples.size < 2 || w <= 0f || h <= 0f) return@Canvas
        val strokePx = 1.8.dp.toPx()
        val linePath = Path()
        val areaPath = Path()
        val pts = samples.mapIndexed { idx, v ->
            val x = (idx.toFloat() / (samples.size - 1).toFloat()) * w
            val y = h - (v.coerceIn(0f, 100f) / 100f) * (h * 0.72f) - strokePx
            Offset(x, y)
        }
        linePath.moveTo(pts.first().x, pts.first().y)
        areaPath.moveTo(pts.first().x, h)
        areaPath.lineTo(pts.first().x, pts.first().y)
        for (i in 1 until pts.size) {
            val prev = pts[i - 1]
            val curr = pts[i]
            val midX = (prev.x + curr.x) / 2f
            linePath.cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
            areaPath.cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
        }
        areaPath.lineTo(pts.last().x, h)
        areaPath.close()
        drawPath(areaPath, Brush.verticalGradient(listOf(fillTop, fillBottom)))
        drawPath(linePath, accentColor, style = Stroke(width = strokePx, cap = StrokeCap.Round))
    }
}

@Composable
private fun BatteryTileCard(
    battery: BatterySnapshot?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    VexelCard(modifier = modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                imageVector = if (battery?.isCharging == true) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                contentDescription = null,
                tint = palette.accentBattery,
                modifier = Modifier.size(20.dp)
            )
            Text(stringResource(R.string.tile_battery), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (battery != null) "${battery.levelPercent}% · ${String.format(Locale.US, "%.1f", battery.temperatureC)}°C" else "--",
            style = MaterialTheme.typography.titleMedium.tabular(),
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = battery?.statusLabel ?: stringResource(R.string.loading),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = battery?.powerWatts?.let {
                if (it < 0.05) "Standby" else "${String.format(Locale.US, "%.2f", it)} W"
            } ?: "Standby",
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = palette.accentBattery
        )
    }
}

@Composable
private fun NetworkTileCard(
    network: LiveNetworkState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val isWifi = network.connectionType == "Wi-Fi"
    VexelCard(modifier = modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                imageVector = if (isWifi) Icons.Rounded.Wifi else Icons.Rounded.SignalCellularAlt,
                contentDescription = null,
                tint = palette.accentNetwork,
                modifier = Modifier.size(20.dp)
            )
            Text(stringResource(R.string.tile_network), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = network.networkName ?: network.connectionType,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "↓ ${TelemetryRepository.formatThroughput(network.rxBytesPerSec)}",
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = palette.accentNetwork,
            maxLines = 1
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "↑ ${TelemetryRepository.formatThroughput(network.txBytesPerSec)}",
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun ThermalTileCard(
    thermal: ThermalOverviewSnapshot?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val peak = listOfNotNull(thermal?.cpuTempC, thermal?.gpuTempC).maxOrNull()
    val tierColor = when {
        peak == null -> MaterialTheme.colorScheme.onSurfaceVariant
        peak >= 70.0 -> palette.thermalCritical
        peak >= 55.0 -> palette.thermalHot
        peak >= 40.0 -> palette.thermalWarm
        else -> palette.thermalNormal
    }
    VexelCard(modifier = modifier, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DynamicThermometerIcon(tempCelsius = peak, size = 40.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.tile_thermal), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "CPU: ${thermal?.cpuTempC?.let { "${String.format(Locale.US, "%.1f", it)}°C" } ?: "--°C"}",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = if (thermal?.cpuTempC != null) tierColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = "GPU: ${thermal?.gpuTempC?.let { "${String.format(Locale.US, "%.1f", it)}°C" } ?: "--°C"}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = thermal?.statusLabel ?: stringResource(R.string.loading),
            style = MaterialTheme.typography.labelSmall,
            color = tierColor
        )
    }
}

@Composable
private fun DisplayGpuTileCard(
    gpuDisplay: GpuDisplaySnapshot?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    VexelCard(modifier = modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Speed, contentDescription = null, tint = palette.accentDisplay, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.tile_display), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = gpuDisplay?.gpuClockMhz?.let { "GPU: ${String.format(Locale.US, "%.0f", it)} MHz" } ?: "GPU: N/A",
            style = MaterialTheme.typography.bodyMedium.tabular(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            text = gpuDisplay?.let { "${it.widthPx} × ${it.heightPx}" } ?: "--",
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = gpuDisplay?.let { "${String.format(Locale.US, "%.0f", it.activeRefreshHz)} Hz" } ?: "-- Hz",
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = palette.accentDisplay
        )
    }
}

@Composable
private fun Memory3RingCard(
    memory: MemoryOverviewSnapshot?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    VexelCard(modifier = modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Memory, contentDescription = null, tint = palette.accentRam, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.memory), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VexelConcentricMemoryRings(
                ramRatio = memory?.ramRatio ?: 0f,
                zramRatio = memory?.zramRatio ?: 0f,
                swapRatio = memory?.swapRatio ?: 0f,
                ramColor = palette.accentRam,
                zramColor = palette.accentZram,
                swapColor = palette.accentSwap,
                size = 68.dp,
                strokeWidth = 5.5.dp,
                gap = 3.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.weight(1f)) {
                MiniLegendLine("RAM", memory?.let { "${(it.ramRatio * 100).toInt()}%" } ?: "--", palette.accentRam)
                MiniLegendLine(
                    "ZRAM",
                    when {
                        memory == null -> "--"
                        !memory.zram.configured -> "Off"
                        !memory.zram.readable -> "N/A"
                        else -> "${(memory.zramRatio * 100).toInt()}%"
                    },
                    palette.accentZram
                )
                MiniLegendLine(
                    "Swap",
                    memory?.let { if (it.displayedSwapTotalKb > 0L) "${(it.swapRatio * 100).toInt()}%" else "Off" } ?: "--",
                    palette.accentSwap
                )
            }
        }
    }
}

@Composable
private fun MiniLegendLine(label: String, valText: String, dotColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1
        )
        Text(
            text = valText,
            style = MaterialTheme.typography.labelSmall.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun StorageRingCard(
    storage: StorageSnapshot?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val pct = storage?.usedPercent ?: 0f
    VexelCard(modifier = modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.SdStorage, contentDescription = null, tint = palette.accentStorage, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.tile_storage), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Clean XX% only inside ring matching 3-ring Memory diameter (68.dp, thick 9.dp stroke)
            VexelRingGauge(
                progress = pct,
                label = "",
                valueText = if (storage != null) "${(pct * 100).toInt()}%" else "--",
                accentColor = palette.accentStorage,
                size = 68.dp,
                strokeWidth = 9.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    text = storage?.let { TelemetryRepository.formatDecimalGb(it.usedBytes) } ?: "--",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = storage?.let { stringResource(R.string.from_total_prefix, TelemetryRepository.formatDecimalGb(it.totalBytes)) } ?: stringResource(R.string.loading),
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DeviceIdentityCard(
    info: DeviceIdentitySnapshot?,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    val monogram = info?.manufacturer?.take(1)?.uppercase(Locale.US) ?: "A"
    VexelCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(70.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = monogram,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.badgeFg
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = info?.displayName ?: stringResource(R.string.loading),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = info?.socName ?: "--",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (info != null) "Android ${info.androidVersion} · API ${info.apiLevel}" else "--",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (info != null) stringResource(R.string.uptime_prefix, TelemetryRepository.formatDurationDhms(info.uptimeMs)) else "--",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = palette.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (info != null) stringResource(R.string.deep_sleep_prefix, TelemetryRepository.formatDurationHms(info.deepSleepMs), info.deepSleepPercent) else "--",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun AccessStatusCard(
    caps: DeviceCapabilities,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    val hasRoot = caps.canExecutePower
    val iconColor = if (hasRoot) palette.success else palette.primaryText
    VexelCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.tileSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.access_status_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = caps.statusLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = iconColor,
                    fontWeight = FontWeight.Medium
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// --- Detail Bottom Sheets ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PowerSheet(
    actions: List<PowerAction>,
    canExecute: Boolean,
    onPick: (PowerAction) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.power_control), style = MaterialTheme.typography.headlineSmall)
            if (!canExecute) {
                Surface(shape = RoundedCornerShape(12.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.power_requires_root),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.warning,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            actions.forEach { action ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.tileSurface)
                        .clickable(enabled = canExecute) { onPick(action) }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = action.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (canExecute) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(text = action.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CpuDetailBottomSheet(detail: CpuDetailSnapshot?, onDismiss: () -> Unit) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.detail_cpu_title), style = MaterialTheme.typography.headlineSmall)
            if (detail == null) {
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                KeyValueRow("SoC", detail.socName)
                KeyValueRow("Hardware", detail.hardware)
                KeyValueRow("Arsitektur", detail.architecture)
                KeyValueRow("ABI", detail.abis.joinToString(", "), forceStacked = detail.abis.size > 2)
                KeyValueRow("Inti Aktif", "${detail.onlineCores} / ${detail.totalCores}", monospaced = true)
                KeyValueRow("BogoMIPS", detail.bogoMips ?: "N/A", monospaced = true)
                KeyValueRow("Revisi CPU", detail.cpuRevision ?: "N/A", monospaced = true)
                KeyValueRow("Sumber Frekuensi", detail.freqSource.label)
                HorizontalDivider(color = palette.borderSubtle)
                detail.clusters.forEach { cluster: CpuClusterSnapshot ->
                    Surface(shape = RoundedCornerShape(14.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("${cluster.label} · ${cluster.coreRangeText}", style = MaterialTheme.typography.titleSmall)
                            KeyValueRow("Governor Aktif", cluster.activeGovernor ?: "N/A", monospaced = true)
                            KeyValueRow("Hardware Min/Max", "${cluster.minFreqKhz?.div(1000L) ?: "N/A"} / ${cluster.maxFreqKhz?.div(1000L) ?: "N/A"} MHz", monospaced = true)
                            KeyValueRow("Scaling Min/Max", "${cluster.scalingMinKhz?.div(1000L) ?: "N/A"} / ${cluster.scalingMaxKhz?.div(1000L) ?: "N/A"} MHz", monospaced = true)
                            if (cluster.availableGovernors.isNotEmpty()) {
                                Text(stringResource(R.string.governors_available), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    cluster.availableGovernors.forEach { gov ->
                                        Surface(shape = CircleShape, color = palette.badgeBg) {
                                            Text(gov, style = MaterialTheme.typography.labelSmall, color = palette.badgeFg, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (detail.restrictedNotes.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(12.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            detail.restrictedNotes.forEach { note ->
                                Text(note, style = MaterialTheme.typography.bodySmall, color = palette.warning)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BatteryDetailSheet(battery: BatterySnapshot?, onDismiss: () -> Unit) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.detail_battery_title), style = MaterialTheme.typography.headlineSmall)
            if (battery == null) {
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                KeyValueRow("Level", "${battery.levelPercent}%", monospaced = true)
                KeyValueRow("Status", battery.statusLabel)
                KeyValueRow("Suhu", "${String.format(Locale.US, "%.1f", battery.temperatureC)} °C", monospaced = true)
                KeyValueRow("Voltase", "${String.format(Locale.US, "%.3f", battery.voltageV)} V", monospaced = true)
                KeyValueRow("Arus", battery.currentMa?.let { "${String.format(Locale.US, "%.0f", it)} mA" } ?: "N/A", monospaced = true)
                KeyValueRow("Daya", battery.powerWatts?.let { if (it < 0.05) "Standby" else "${String.format(Locale.US, "%.2f", it)} W" } ?: "N/A", monospaced = true)
                KeyValueRow("Teknologi", battery.technology)
                battery.estimatedMinutesRemaining?.let { KeyValueRow("Estimasi Sisa", "${it / 60}j ${it % 60}m", monospaced = true) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NetworkDetailSheet(
    network: LiveNetworkState,
    samples: List<Float>,
    reduceMotion: Boolean,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    val maxKb = (samples.maxOrNull() ?: 10f).coerceAtLeast(10f)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.detail_network_title), style = MaterialTheme.typography.headlineSmall)
            VexelRadarWaveform(
                samples = samples,
                accentColor = palette.accentNetwork,
                active = network.isConnected && samples.isNotEmpty(),
                minValue = 0f,
                maxValue = maxKb * 1.15f,
                reduceMotion = reduceMotion,
                modifier = Modifier.fillMaxWidth().height(72.dp)
            )
            KeyValueRow("Koneksi", network.connectionType)
            network.networkName?.let { KeyValueRow("Nama", it) }
            KeyValueRow("Unduh", TelemetryRepository.formatThroughput(network.rxBytesPerSec), monospaced = true)
            KeyValueRow("Unggah", TelemetryRepository.formatThroughput(network.txBytesPerSec), monospaced = true)
            KeyValueRow("Kapasitas Tautan", network.linkCapacityMbps?.let { "$it Mbps" } ?: "N/A", monospaced = true)
            KeyValueRow("Sinyal", network.signalDbm?.let { "$it dBm" } ?: "N/A", monospaced = true)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThermalDetailSheet(thermal: ThermalOverviewSnapshot?, onDismiss: () -> Unit) {
    val palette = LocalVexelPalette.current
    val peak = listOfNotNull(thermal?.cpuTempC, thermal?.gpuTempC).maxOrNull()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DynamicThermometerIcon(tempCelsius = peak, size = 50.dp)
                Column {
                    Text(stringResource(R.string.detail_thermal_title), style = MaterialTheme.typography.headlineSmall)
                    Text(thermal?.statusLabel ?: stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (thermal != null) {
                KeyValueRow("CPU Puncak", thermal.cpuTempC?.let { "${String.format(Locale.US, "%.1f", it)} °C" } ?: "N/A", monospaced = true)
                KeyValueRow("GPU Puncak", thermal.gpuTempC?.let { "${String.format(Locale.US, "%.1f", it)} °C" } ?: "N/A", monospaced = true)
                HorizontalDivider(color = palette.borderSubtle)
                if (thermal.allZones.isEmpty()) {
                    Text(stringResource(R.string.no_data), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    thermal.allZones.forEach { z ->
                        KeyValueRow(z.type, "${String.format(Locale.US, "%.1f", z.tempCelsius)} °C", monospaced = true)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DisplayGpuDetailSheet(
    gpuDisplay: GpuDisplaySnapshot?,
    samples: List<Float>,
    reduceMotion: Boolean,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.detail_display_title), style = MaterialTheme.typography.headlineSmall)
            if (gpuDisplay == null) {
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                VexelRadarWaveform(
                    samples = samples,
                    accentColor = palette.accentDisplay,
                    active = gpuDisplay.gpuLoadAvailable && samples.isNotEmpty(),
                    minValue = 0f,
                    maxValue = 100f,
                    reduceMotion = reduceMotion,
                    modifier = Modifier.fillMaxWidth().height(74.dp)
                )
                KeyValueRow("GPU", gpuDisplay.gpuName ?: "N/A")
                KeyValueRow("Sumber Node", gpuDisplay.gpuSource, monospaced = true)
                KeyValueRow("Clock GPU", gpuDisplay.gpuClockMhz?.let { "${String.format(Locale.US, "%.0f", it)} MHz" } ?: "N/A", monospaced = true)
                KeyValueRow("Beban GPU", gpuDisplay.gpuLoadPercent?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "Terbatas OS", monospaced = true)
                HorizontalDivider(color = palette.borderSubtle)
                KeyValueRow("Resolusi", "${gpuDisplay.widthPx} × ${gpuDisplay.heightPx} px", monospaced = true)
                KeyValueRow("DPI", "${gpuDisplay.densityDpi} dpi", monospaced = true)
                KeyValueRow("Refresh Aktif", "${String.format(Locale.US, "%.0f", gpuDisplay.activeRefreshHz)} Hz", monospaced = true)
                KeyValueRow("Mode Didukung", gpuDisplay.supportedRefreshHz.joinToString(", ") { "${String.format(Locale.US, "%.0f", it)} Hz" })
                KeyValueRow("HDR", if (gpuDisplay.isHdr) stringResource(R.string.supported) else stringResource(R.string.unsupported))
                KeyValueRow("Wide Color", if (gpuDisplay.isWideColor) stringResource(R.string.supported) else stringResource(R.string.unsupported))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryTuningSheet(
    memory: MemoryOverviewSnapshot?,
    canTune: Boolean,
    controller: MemoryTuningController,
    onRecheckRoot: () -> Unit,
    onRequestDropCache: () -> Unit,
    onRefreshMemory: () -> Unit,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.memory_tuning_title), style = MaterialTheme.typography.headlineSmall)
            if (memory == null) {
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                var swappinessVal by remember(memory.vmParams.swappiness) { mutableFloatStateOf((memory.vmParams.swappiness ?: 60).toFloat()) }
                var vfsVal by remember(memory.vmParams.vfsCachePressure) { mutableFloatStateOf((memory.vmParams.vfsCachePressure ?: 100).toFloat()) }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    VexelConcentricMemoryRings(
                        ramRatio = memory.ramRatio,
                        zramRatio = memory.zramRatio,
                        swapRatio = memory.swapRatio,
                        ramColor = palette.accentRam,
                        zramColor = palette.accentZram,
                        swapColor = palette.accentSwap,
                        size = 94.dp,
                        strokeWidth = 7.dp,
                        gap = 4.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                        MiniLegendLine("RAM", "${TelemetryRepository.formatShortGb(memory.ramUsedKb * 1024L)} / ${TelemetryRepository.formatShortGb(memory.memTotalKb * 1024L)}", palette.accentRam)
                        MiniLegendLine(
                            "ZRAM",
                            if (memory.zram.configured && memory.zram.readable) "${TelemetryRepository.formatShortGb(memory.zram.origDataBytes)} / ${TelemetryRepository.formatShortGb(memory.zram.diskSizeBytes)}" else "N/A",
                            palette.accentZram
                        )
                        MiniLegendLine("Swap", "${TelemetryRepository.formatShortGb(memory.displayedSwapUsedKb * 1024L)} / ${TelemetryRepository.formatShortGb(memory.displayedSwapTotalKb * 1024L)}", palette.accentSwap)
                    }
                }
                if (!memory.swapSplitAvailable && memory.swapTotalKb > 0L) {
                    Text(stringResource(R.string.swap_split_notice), style = MaterialTheme.typography.labelSmall, color = palette.warning)
                }
                HorizontalDivider(color = palette.borderSubtle)
                KeyValueRow("MemTotal", "${memory.memTotalKb / 1024L} MB", monospaced = true)
                KeyValueRow("MemAvailable", "${memory.memAvailableKb / 1024L} MB", monospaced = true)
                KeyValueRow("Cached / Buffers", "${memory.cachedKb / 1024L} / ${memory.buffersKb / 1024L} MB", monospaced = true)
                KeyValueRow("SwapCached / Dirty", "${memory.swapCachedKb / 1024L} / ${memory.dirtyKb / 1024L} MB", monospaced = true)
                memory.zram.compressionRatio?.let { KeyValueRow("Rasio ZRAM", String.format(Locale.US, "%.2fx", it), monospaced = true) }
                memory.zram.activeAlgorithm?.let { KeyValueRow("Algoritma ZRAM", it, monospaced = true) }
                HorizontalDivider(color = palette.borderSubtle)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!canTune) Icon(Icons.Rounded.Lock, contentDescription = null, tint = palette.warning, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.kernel_tuning_title), style = MaterialTheme.typography.titleSmall)
                }
                if (!canTune) {
                    Surface(shape = RoundedCornerShape(12.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(stringResource(R.string.tuning_requires_root), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = onRecheckRoot) { Text(stringResource(R.string.action_recheck), maxLines = 1, softWrap = false) }
                        }
                    }
                } else {
                    Text("vm.swappiness: ${swappinessVal.toInt()}", style = MaterialTheme.typography.labelMedium.tabular())
                    Slider(
                        value = swappinessVal,
                        onValueChange = { swappinessVal = it },
                        valueRange = 0f..200f,
                        onValueChangeFinished = {
                            scope.launch {
                                val res = controller.writeVmInt("/proc/sys/vm/swappiness", swappinessVal.toInt(), 0, 200)
                                onToast(if (res is TweakResult.Success) "swappiness: ${res.message}" else "Error")
                                onRefreshMemory()
                            }
                        }
                    )
                    Text("vm.vfs_cache_pressure: ${vfsVal.toInt()}", style = MaterialTheme.typography.labelMedium.tabular())
                    Slider(
                        value = vfsVal,
                        onValueChange = { vfsVal = it },
                        valueRange = 1f..500f,
                        onValueChangeFinished = {
                            scope.launch {
                                val res = controller.writeVmInt("/proc/sys/vm/vfs_cache_pressure", vfsVal.toInt(), 1, 500)
                                onToast(if (res is TweakResult.Success) "vfs_cache_pressure: ${res.message}" else "Error")
                                onRefreshMemory()
                            }
                        }
                    )
                    Button(
                        onClick = onRequestDropCache,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.drop_page_cache))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageDetailBottomSheet(storage: StorageSnapshot?, onDismiss: () -> Unit) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.detail_storage_title), style = MaterialTheme.typography.headlineSmall)
            if (storage == null) {
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                KeyValueRow("Basis Satuan", "${storage.unitBasis} desimal")
                KeyValueRow("Total", TelemetryRepository.formatDecimalGb(storage.totalBytes), monospaced = true)
                KeyValueRow("Terpakai", TelemetryRepository.formatDecimalGb(storage.usedBytes), monospaced = true)
                KeyValueRow("Tersedia", TelemetryRepository.formatDecimalGb(storage.availableBytes), monospaced = true)
                KeyValueRow("Persentase", "${String.format(Locale.US, "%.1f", storage.usedPercent * 100f)}%", monospaced = true)
                KeyValueRow("Sistem Berkas", storage.filesystemType ?: "Terbatas OS", monospaced = true)
                HorizontalDivider(color = palette.borderSubtle)
                Text(stringResource(R.string.external_storage), style = MaterialTheme.typography.titleSmall)
                if (storage.externalVolumes.isEmpty()) {
                    Text(stringResource(R.string.no_external_storage), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    storage.externalVolumes.forEach { vol -> KeyValueRow(vol.description, vol.state) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceDetailSheet(info: DeviceIdentitySnapshot?, onDismiss: () -> Unit) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.detail_device_title), style = MaterialTheme.typography.headlineSmall)
            if (info == null) {
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                Surface(shape = RoundedCornerShape(14.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Perangkat", style = MaterialTheme.typography.labelLarge, color = palette.primaryText)
                        KeyValueRow("Model", info.model)
                        KeyValueRow("Merek", info.brand)
                        KeyValueRow("Device", info.device)
                        KeyValueRow("Board", info.board)
                    }
                }
                Surface(shape = RoundedCornerShape(14.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Prosesor & Sistem", style = MaterialTheme.typography.labelLarge, color = palette.primaryText)
                        KeyValueRow("SoC", info.socName)
                        KeyValueRow("Hardware", info.hardware)
                        KeyValueRow("Android", "${info.androidVersion} · API ${info.apiLevel}")
                        KeyValueRow("Security Patch", info.securityPatch, monospaced = true)
                        KeyValueRow("Build ID", info.buildId, monospaced = true)
                        KeyValueRow("Bootloader", info.bootloader, monospaced = true)
                        KeyValueRow("Kernel", info.kernelVersion, forceStacked = true, monospaced = true)
                    }
                }
                Surface(shape = RoundedCornerShape(14.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Waktu Aktif & Akses", style = MaterialTheme.typography.labelLarge, color = palette.primaryText)
                        KeyValueRow("Uptime", TelemetryRepository.formatDurationHm(info.uptimeMs), monospaced = true)
                        KeyValueRow("Deep Sleep", "${TelemetryRepository.formatDurationHm(info.deepSleepMs)} (${info.deepSleepPercent}%)", monospaced = true)
                        KeyValueRow("Root Manager", info.rootManagerName ?: "Tidak aktif")
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccessStatusDetailSheet(
    caps: DeviceCapabilities,
    onRecheck: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.access_status_title), style = MaterialTheme.typography.headlineSmall)
            KeyValueRow("Status", caps.statusLabel)
            KeyValueRow("Root Manager", caps.rootManagerName ?: "Tidak terdeteksi")
            KeyValueRow("Diagnostik", caps.diagCode.name, monospaced = true)
            KeyValueRow("Detail", caps.diagDetail, forceStacked = true)
            KeyValueRow("Node /proc/stat", if (caps.canReadProcStat) "Tersedia" else "Terbatas OS")
            KeyValueRow("Tuning Memori", if (caps.canWriteVmTuning) "Diizinkan" else "Terkunci")
            KeyValueRow("Aksi Daya", if (caps.canExecutePower) "Diizinkan" else "Terkunci")
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onRecheck,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_recheck))
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
