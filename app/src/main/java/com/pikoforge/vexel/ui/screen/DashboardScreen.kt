package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.core.AccessLevel
import com.pikoforge.vexel.core.FastTelemetrySnapshot
import com.pikoforge.vexel.core.GpuCardVisibility
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.ReadStatus
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.TelemetryCoordinator
import com.pikoforge.vexel.core.TweakEngine
import com.pikoforge.vexel.core.TweakPreset
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.resolveGpuCardVisibility
import com.pikoforge.vexel.data.GameSessionStore
import com.pikoforge.vexel.data.GameSessionSummary
import com.pikoforge.vexel.ui.theme.VexelSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun DashboardScreen(
    shizukuBridge: ShizukuBridge,
    privilegeManager: PrivilegeManager,
    tweakEngine: TweakEngine,
    gameSessionStore: GameSessionStore,
    telemetryCoordinator: TelemetryCoordinator,
    onRequestShizukuPermission: () -> Unit
) {
    val snapshot by telemetryCoordinator.telemetryFlow.collectAsState()
    var isMonitoring by remember { mutableStateOf(true) }
    var presetStatus by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val gpuVisibility = remember(snapshot) {
        val snap = snapshot
        if (snap == null) {
            GpuCardVisibility.HIDDEN
        } else {
            resolveGpuCardVisibility(
                gpuLoadStatus = ReadStatus.fromWire(snap.gpuUtilStatus),
                gpuFreqStatus = ReadStatus.fromWire(snap.gpuFreqStatus),
                probeCompleted = true
            )
        }
    }

    val lastSession = remember(snapshot) { gameSessionStore.loadSessions().firstOrNull() }
    val showGpuCard = gpuVisibility != GpuCardVisibility.HIDDEN

    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // --- Header Status Engine ---
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Beranda",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ModeChip(mode = privilegeManager.modeLabel())
                        if (privilegeManager.accessLevel != AccessLevel.READ_ONLY) {
                            Switch(
                                checked = isMonitoring,
                                onCheckedChange = { enabled ->
                                    isMonitoring = enabled
                                    if (enabled) telemetryCoordinator.start()
                                    else telemetryCoordinator.setGameInForeground(false)
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = statusSubtitle(privilegeManager, shizukuBridge),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (privilegeManager.accessLevel == AccessLevel.READ_ONLY ||
                            !shizukuBridge.isDaemonBound()
                        ) {
                            TextButton(onClick = onRequestShizukuPermission) {
                                Text(text = "Hubungkan Shizuku")
                            }
                        }
                        TextButton(onClick = { telemetryCoordinator.refreshNow() }) {
                            Text(text = "Segarkan")
                        }
                    }
                }
            }
        }

        // --- Hero FPS & Frame Pacing ---
        HeroFpsCard(snapshot = snapshot)

        // --- Grid Telemetri Hardware 2 kolom ---
        if (showGpuCard) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CpuClusterCard(snapshot = snapshot, modifier = Modifier.weight(1f))
                GpuCard(snapshot = snapshot, visibility = gpuVisibility, modifier = Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PowerBatteryCard(snapshot = snapshot, modifier = Modifier.weight(1f))
                ThermalMemoryCard(snapshot = snapshot, modifier = Modifier.weight(1f))
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CpuClusterCard(snapshot = snapshot, modifier = Modifier.weight(1f))
                PowerBatteryCard(snapshot = snapshot, modifier = Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThermalCard(snapshot = snapshot, modifier = Modifier.weight(1f))
                MemoryCard(snapshot = snapshot, modifier = Modifier.weight(1f))
            }
        }

        // --- Kartu Last Game Session ---
        LastGameSessionCard(session = lastSession)

        // --- Quick Preset Bar ---
        QuickPresetBar(
            statusMessage = presetStatus,
            onApplyPreset = { preset ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        tweakEngine.applyPreset(preset)
                    }
                    presetStatus = when (result) {
                        is TweakResult.Success -> result.message
                        is TweakResult.RootUnavailable -> "Root tidak tersedia"
                        is TweakResult.PermissionDenied -> "Izin ditolak"
                        is TweakResult.Unsupported -> result.reason
                        is TweakResult.InvalidValue -> result.reason
                        is TweakResult.IoError -> result.message
                    }
                }
            }
        )
    }
}

private fun statusSubtitle(
    privilegeManager: PrivilegeManager,
    shizukuBridge: ShizukuBridge
): String {
    return when {
        privilegeManager.accessLevel == AccessLevel.FULL_ACCESS && !shizukuBridge.isDaemonBound() ->
            "Akses root aktif"
        shizukuBridge.isDaemonBound() && privilegeManager.serverUid == 0 ->
            "Shizuku Root UID 0 terhubung"
        shizukuBridge.isDaemonBound() ->
            "Shizuku UID 2000 mode ringan"
        else -> "Mode baca-saja"
    }
}

@Composable
private fun ModeChip(mode: String) {
    AssistChip(
        onClick = {},
        label = { Text(text = mode) },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            labelColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}

@Composable
private fun HeroFpsCard(snapshot: FastTelemetrySnapshot?) {
    val isDark = isSystemInDarkTheme()
    val fpsSource = snapshot?.fpsMethod ?: "IDLE"
    val chipColor = when (fpsSource) {
        "LATENCY" -> if (isDark) VexelSemanticColors.SuccessContainerDark else VexelSemanticColors.SuccessContainerLight
        "TIMESTATS" -> if (isDark) VexelSemanticColors.WarningContainerDark else VexelSemanticColors.WarningContainerLight
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "FPS & Frame Pacing",
                    style = MaterialTheme.typography.titleMedium
                )
                AssistChip(
                    onClick = {},
                    label = { Text(text = fpsSource) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = chipColor)
                )
            }

            val contentFpsText = snapshot?.contentFps?.takeIf { it > 0.0 }
                ?.let { String.format(Locale.US, "%.1f", it) } ?: "-"
            val low1Text = snapshot?.low1PercentFps?.takeIf { it > 0.0 }
                ?.let { String.format(Locale.US, "%.1f", it) } ?: "-"
            val frameTimeText = snapshot?.frameTimeMs?.takeIf { it > 0.0 }
                ?.let { String.format(Locale.US, "%.1f", it) } ?: "-"
            val displayHzText = snapshot?.displayRefreshHz?.takeIf { it > 0.0 }
                ?.let { String.format(Locale.US, "%.0f", it) } ?: "-"

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricValue(label = "Content FPS", value = contentFpsText, unit = "", modifier = Modifier.weight(1f))
                MetricValue(label = "1% Low", value = low1Text, unit = "", modifier = Modifier.weight(1f))
                MetricValue(label = "Frame Time", value = frameTimeText, unit = "ms", modifier = Modifier.weight(1f))
                MetricValue(label = "Display Hz", value = displayHzText, unit = "Hz", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CpuClusterCard(
    snapshot: FastTelemetrySnapshot?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "CPU Clusters",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            val clusters = snapshot?.cpuClusters.orEmpty()
            if (clusters.isNotEmpty()) {
                clusters.forEach { cluster ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "CPU ${cluster.cpus.joinToString(",")}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(0.38f)
                        )
                        Text(
                            text = "${cluster.curFreqKhz / 1000L} MHz",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(0.32f)
                        )
                        Text(
                            text = cluster.governor,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(0.30f)
                        )
                    }
                }
            } else {
                Text(
                    text = "Tidak ada data cluster",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun GpuCard(
    snapshot: FastTelemetrySnapshot?,
    visibility: GpuCardVisibility,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "GPU",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (visibility == GpuCardVisibility.PARTIAL_LOAD || visibility == GpuCardVisibility.FULL) {
                    val busyText = snapshot?.gpuBusyPercent?.takeIf { it >= 0.0 }?.toInt()?.toString() ?: "-"
                    MetricValue(label = "Beban", value = busyText, unit = "%", modifier = Modifier.weight(1f))
                }
                if (visibility == GpuCardVisibility.PARTIAL_FREQ || visibility == GpuCardVisibility.FULL) {
                    val clkText = snapshot?.gpuClockMhz?.takeIf { it > 0.0 }?.toInt()?.toString() ?: "-"
                    MetricValue(label = "Clock", value = clkText, unit = "MHz", modifier = Modifier.weight(1f))
                }
            }
            if (visibility == GpuCardVisibility.PARTIAL_LOAD || visibility == GpuCardVisibility.PARTIAL_FREQ) {
                Text(
                    text = "Sumber: ${snapshot?.gpuSource ?: "none"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PowerBatteryCard(
    snapshot: FastTelemetrySnapshot?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Daya & Baterai",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val powerText = snapshot?.batteryPowerMw?.takeIf { it > 0.0 }?.toInt()?.toString() ?: "-"
                val capText = snapshot?.batteryCapacityPercent?.takeIf { it > 0 }?.toString() ?: "-"
                MetricValue(label = "Daya", value = powerText, unit = "mW", modifier = Modifier.weight(1f))
                MetricValue(label = "Kapasitas", value = capText, unit = "%", modifier = Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val batTempText = snapshot?.batteryTempTenthsC?.takeIf { it > 0 }
                    ?.let { String.format(Locale.US, "%.1f", it / 10.0) } ?: "-"
                MetricValue(label = "Suhu Baterai", value = batTempText, unit = "C", modifier = Modifier.weight(1f))
                MetricValue(label = "Status", value = snapshot?.batteryStatus ?: "Unknown", unit = "", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThermalCard(
    snapshot: FastTelemetrySnapshot?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Thermal",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            val peakTemp = snapshot?.thermalZones?.maxByOrNull { it.maxTempMillic }?.maxTempMillic ?: 0L
            val tempText = if (peakTemp > 0L) String.format(Locale.US, "%.1f", peakTemp / 1000.0) else "-"
            Row(modifier = Modifier.fillMaxWidth()) {
                MetricValue(label = "SoC Puncak", value = tempText, unit = "C", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MemoryCard(
    snapshot: FastTelemetrySnapshot?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Memori",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            val usedGb = if ((snapshot?.memUsedKb ?: 0L) > 0L) {
                String.format(Locale.US, "%.1f", (snapshot?.memUsedKb ?: 0L) / (1024.0 * 1024.0))
            } else {
                "-"
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                MetricValue(label = "RAM Terpakai", value = usedGb, unit = "GB", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThermalMemoryCard(
    snapshot: FastTelemetrySnapshot?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Thermal & Memori",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            val peakTemp = snapshot?.thermalZones?.maxByOrNull { it.maxTempMillic }?.maxTempMillic ?: 0L
            val tempText = if (peakTemp > 0L) String.format(Locale.US, "%.1f", peakTemp / 1000.0) else "-"
            val usedGb = if ((snapshot?.memUsedKb ?: 0L) > 0L) {
                String.format(Locale.US, "%.1f", (snapshot?.memUsedKb ?: 0L) / (1024.0 * 1024.0))
            } else {
                "-"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricValue(label = "SoC Puncak", value = tempText, unit = "C", modifier = Modifier.weight(1f))
                MetricValue(label = "RAM", value = usedGb, unit = "GB", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun LastGameSessionCard(session: GameSessionSummary?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Sesi Game Terakhir",
                    style = MaterialTheme.typography.titleMedium
                )
                if (session != null) {
                    Text(
                        text = session.fpsMethod,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (session != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(text = session.packageName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.5f))
                    Text(text = "${session.durationSeconds} dtk", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.25f))
                    Text(text = session.presetName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.25f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MetricValue(label = "Rata FPS", value = "${session.avgFps.toInt()}", unit = "", modifier = Modifier.weight(1f))
                    MetricValue(label = "1% Low", value = "${session.low1PercentFps.toInt()}", unit = "", modifier = Modifier.weight(1f))
                    MetricValue(label = "Daya", value = "${session.avgPowerMw.toInt()}", unit = "mW", modifier = Modifier.weight(1f))
                    MetricValue(label = "Suhu", value = "${session.peakTempC.toInt()}", unit = "C", modifier = Modifier.weight(1f))
                }
            } else {
                Text(
                    text = "Belum ada sesi game yang tercatat.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickPresetBar(
    statusMessage: String?,
    onApplyPreset: (TweakPreset) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "Preset Cepat",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TweakPreset.all.forEach { preset ->
                    Button(
                        onClick = { onApplyPreset(preset) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = preset.label, maxLines = 1)
                    }
                }
            }
            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun MetricValue(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(fontFeatureSettings = "tnum")) {
                    append(value)
                }
                if (unit.isNotEmpty()) {
                    append(" $unit")
                }
            },
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
