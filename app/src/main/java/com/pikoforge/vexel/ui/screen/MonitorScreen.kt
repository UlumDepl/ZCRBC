package com.pikoforge.vexel.ui.screen

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.CoreCpu
import com.pikoforge.vexel.core.FastTelemetrySnapshot
import com.pikoforge.vexel.core.GovernorInfo
import com.pikoforge.vexel.core.MemInfo
import com.pikoforge.vexel.core.MonitorData
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.ProcCpu
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.SwapInfo
import com.pikoforge.vexel.core.TelemetryCoordinator
import com.pikoforge.vexel.core.TopologyInfo
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelCpuCoreBar
import com.pikoforge.vexel.ui.components.VexelLinearBar
import com.pikoforge.vexel.ui.components.VexelRingGauge
import com.pikoforge.vexel.ui.components.VexelSparkline
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.BorderStrokeWidth
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.monoTabular
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val MAX_SPARKLINE_SAMPLES = 28

@Composable
fun MonitorScreen(
    telemetryCoordinator: TelemetryCoordinator,
    privilegeManager: PrivilegeManager,
    rootShell: RootShell
) {
    val snapshot by telemetryCoordinator.telemetryFlow.collectAsState()
    val canWrite by privilegeManager.canWriteFlow.collectAsState()
    val palette = LocalVexelPalette.current
    val isRoot = privilegeManager.modeName() == "Root"

    var cores by remember { mutableStateOf<List<CoreCpu>>(emptyList()) }
    var processes by remember { mutableStateOf<List<ProcCpu>>(emptyList()) }
    var memInfo by remember { mutableStateOf<MemInfo?>(null) }
    var swapInfo by remember { mutableStateOf<SwapInfo?>(null) }
    var topology by remember { mutableStateOf<TopologyInfo?>(null) }
    var uptime by remember { mutableStateOf(0.0) }
    var governor by remember { mutableStateOf<GovernorInfo?>(null) }

    var showSwap by remember { mutableStateOf(false) }
    var showGovernor by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    // Rolling real-time history buffers (strictly from live repo telemetry)
    val cpuHistory = remember { mutableStateListOf<Float>() }
    val powerHistory = remember { mutableStateListOf<Float>() }

    LaunchedEffect(snapshot?.timestampMs) {
        val snap = snapshot ?: return@LaunchedEffect
        cpuHistory.add(snap.cpuLoadPercent.toFloat().coerceIn(0f, 100f))
        if (cpuHistory.size > MAX_SPARKLINE_SAMPLES) {
            cpuHistory.removeAt(0)
        }
        val watts = (snap.batteryPowerMw / 1000.0).toFloat().coerceAtLeast(0f)
        if (watts > 0f) {
            powerHistory.add(watts)
            if (powerHistory.size > MAX_SPARKLINE_SAMPLES) {
                powerHistory.removeAt(0)
            }
        }
    }

    val context = LocalContext.current
    val battery = remember(context, snapshot?.timestampMs) {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        Triple(level, scale, voltage)
    }

    LaunchedEffect(isRoot) {
        while (true) {
            try {
                withContext(Dispatchers.IO) {
                    val paths = (0 until 16).flatMap { index ->
                        listOf(
                            "cpu$index/cpufreq/scaling_cur_freq",
                            "cpu$index/cpufreq/scaling_min_freq",
                            "cpu$index/cpufreq/scaling_max_freq"
                        ).map { "/sys/devices/system/cpu/$it" }
                    }
                    val freqs = rootShell.readNodes(paths)
                    val freqMap = freqs.entries.mapNotNull { (key, value) ->
                        value.toLongOrNull()?.let { key.removePrefix("/sys/devices/system/cpu/") to it }
                    }.toMap()
                    val sampledCores = MonitorData.sampleCores(freqMap)
                    val sampledProcs = MonitorData.sampleProcesses()
                    val mem = MonitorData.readMemInfo()
                    val swap = MonitorData.readSwapInfo()
                    val topo = MonitorData.readTopology()
                    val up = MonitorData.readUptimeSeconds()
                    val gov = if (isRoot) MonitorData.readGovernor(rootShell) else null
                    cores = sampledCores
                    processes = sampledProcs
                    memInfo = mem
                    swapInfo = swap
                    topology = topo
                    uptime = up
                    governor = gov
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep previous valid sample if transient proc read fails
            }
            delay(1000L)
        }
    }

    val snap = snapshot
    val mem = memInfo ?: MemInfo(
        totalKb = snap?.memTotalKb ?: 0L,
        freeKb = 0L,
        availableKb = snap?.memAvailableKb ?: 0L,
        bufferCacheKb = 0L,
        swapTotalKb = 0L,
        swapFreeKb = 0L,
        swapCachedKb = 0L,
        dirtyKb = 0L
    )
    val usedKb = snap?.memUsedKb ?: (mem.totalKb - mem.availableKb).coerceAtLeast(0L)
    val ramRatio = if (mem.totalKb > 0L) (usedKb.toDouble() / mem.totalKb.toDouble()).coerceIn(0.0, 1.0) else 0.0
    val swapUsed = swapInfo?.usedKb ?: 0L
    val swapTotal = swapInfo?.totalKb ?: 0L
    val swapRatio = if (swapTotal > 0L) (swapUsed.toDouble() / swapTotal.toDouble()).coerceIn(0.0, 1.0) else 0.0

    val anyDialogOpen = showGovernor || showAbout

    Column(
        modifier = Modifier
            .fillMaxSize()
            .vexelBackdropBlur(anyDialogOpen)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Monitor",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.badgeBg
                    ) {
                        Text(
                            text = "${privilegeManager.modeName()} · ${if (canWrite) "Baca-Tulis" else "Baca-Saja"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (snap != null && snap.displayRefreshHz > 0.0) {
                        Text(
                            text = "${String.format(Locale.US, "%.0f", snap.displayRefreshHz)} Hz",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            IconButton(onClick = { telemetryCoordinator.refreshNow() }) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Perbarui",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (snap == null) {
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Memuat telemetri perangkat...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            // 1. Memory Card (Overvi style)
            MemoryOverviewCard(
                usedKb = usedKb,
                totalKb = mem.totalKb,
                ramRatio = ramRatio.toFloat(),
                swapUsedKb = swapUsed,
                swapTotalKb = swapTotal,
                swapRatio = swapRatio.toFloat(),
                swapCachedKb = mem.swapCachedKb,
                dirtyKb = mem.dirtyKb,
                onClick = { showSwap = true }
            )

            // 2. GPU Card (Overvi style)
            GpuOverviewCard(snapshot = snap)

            // 3. Middle 2-Column Row: Top Processes + CPU/SoC card with sparkline
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ProcessListCard(
                    processes = processes,
                    modifier = Modifier.weight(1.1f)
                )
                CpuSocCard(
                    snapshot = snap,
                    topology = topology,
                    coresCount = cores.size,
                    cpuHistory = cpuHistory,
                    modifier = Modifier.weight(1f)
                )
            }

            // 4. Per-Core CPU Grid (2x4 adaptive rising bars)
            PerCoreGridCard(
                cores = cores,
                governor = governor,
                onOpenGovernor = { showGovernor = true }
            )

            // 5. Bottom 2-Column Metrics Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PowerBatteryCard(
                    snapshot = snap,
                    battery = battery,
                    powerHistory = powerHistory,
                    modifier = Modifier.weight(1.1f)
                )
                DeviceMetaCard(
                    uptimeSeconds = uptime,
                    onAbout = { showAbout = true },
                    modifier = Modifier.weight(0.9f)
                )
            }
        }

        // Clearance for floating bottom pill navigation bar
        Spacer(
            modifier = Modifier
                .navigationBarsPadding()
                .height(92.dp)
        )
    }

    if (showSwap) {
        SwapControlSheet(
            rootShell = rootShell,
            isRoot = isRoot,
            swapInfo = swapInfo,
            memInfo = memInfo,
            onDismiss = { showSwap = false }
        )
    }

    if (showGovernor) {
        VexelBlurredDialog(
            onDismissRequest = { showGovernor = false },
            title = "Governor Params",
            confirmText = "Tutup",
            onConfirm = { showGovernor = false }
        ) {
            val gov = governor
            if (gov == null) {
                Text(
                    text = "N/A. Node governor sysfs tidak terbaca pada mode kerja saat ini.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                MonoKvRow("Governor", gov.governor)
                MonoKvRow("Available", gov.available.joinToString(", ").ifEmpty { "N/A" })
                MonoKvRow("Min Freq", if (gov.minKhz > 0) "${gov.minKhz / 1000} MHz" else "N/A")
                MonoKvRow("Max Freq", if (gov.maxKhz > 0) "${gov.maxKhz / 1000} MHz" else "N/A")
            }
        }
    }

    if (showAbout) {
        VexelBlurredDialog(
            onDismissRequest = { showAbout = false },
            title = "Tentang Vexel",
            confirmText = "Mengerti",
            onConfirm = { showAbout = false }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_vexel_logo_transparent),
                    contentDescription = "Vexel",
                    modifier = Modifier.size(56.dp)
                )
                Column {
                    Text("Vexel", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Versi ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = "Utilitas telemetri dan optimasi ARM64 oleh PikoForge. Seluruh angka dibaca langsung dari perangkat; metrik tanpa akses ditampilkan N/A.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MemoryOverviewCard(
    usedKb: Long,
    totalKb: Long,
    ramRatio: Float,
    swapUsedKb: Long,
    swapTotalKb: Long,
    swapRatio: Float,
    swapCachedKb: Long,
    dirtyKb: Long,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    val ramAccent = when {
        ramRatio >= 0.85f -> palette.danger
        ramRatio >= 0.65f -> palette.warning
        else -> MaterialTheme.colorScheme.primary
    }

    VexelCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            VexelRingGauge(
                progress = ramRatio,
                label = "Memory",
                valueText = "${String.format(Locale.US, "%.0f", ramRatio * 100f)}%",
                accentColor = ramAccent,
                size = 90.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "RAM",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${fmtKb(usedKb)} / ${fmtKb(totalKb)}",
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                VexelLinearBar(progress = ramRatio, accentColor = ramAccent)

                Spacer(Modifier.height(2.dp))

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Swap",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (swapTotalKb > 0L) "${fmtKb(swapUsedKb)} / ${fmtKb(swapTotalKb)}" else "N/A",
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                VexelLinearBar(progress = swapRatio, accentColor = palette.success)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TinyStat("Used", fmtKb(usedKb), Modifier.weight(1f))
                    TinyStat("SwapCached", fmtKb(swapCachedKb), Modifier.weight(1f))
                    TinyStat("Dirty", fmtKb(dirtyKb), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GpuOverviewCard(snapshot: FastTelemetrySnapshot) {
    val palette = LocalVexelPalette.current
    val loadOk = snapshot.gpuUtilStatus == "ok" || snapshot.gpuBusyPercent > 0.0
    val clockOk = snapshot.gpuClockMhz > 0.0
    val gpuProgress = if (loadOk) (snapshot.gpuBusyPercent / 100.0).toFloat() else 0f
    val gpuAccent = when {
        snapshot.gpuBusyPercent >= 80.0 -> palette.danger
        snapshot.gpuBusyPercent >= 50.0 -> palette.warning
        else -> MaterialTheme.colorScheme.primary
    }

    VexelCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            VexelRingGauge(
                progress = gpuProgress,
                label = "GPU",
                valueText = if (loadOk) "${String.format(Locale.US, "%.0f", snapshot.gpuBusyPercent)}%" else "N/A",
                accentColor = gpuAccent,
                size = 86.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (clockOk) "${String.format(Locale.US, "%.0f", snapshot.gpuClockMhz)} MHz" else "N/A",
                    style = MaterialTheme.typography.headlineSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (loadOk) "Load: ${String.format(Locale.US, "%.1f", snapshot.gpuBusyPercent)}%" else "Load: N/A",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (snapshot.gpuSource.isNotBlank() && snapshot.gpuSource != "none") {
                        "Sumber: ${snapshot.gpuSource}"
                    } else {
                        "Renderer tidak diekspos oleh kernel"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ProcessListCard(
    processes: List<ProcCpu>,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    VexelCard(modifier = modifier.height(176.dp)) {
        Text(
            text = "Proses Teratas",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        if (processes.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Menunggu sampel...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                processes.take(5).forEach { proc ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(palette.primaryText)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = proc.name.substringAfterLast('/').take(16),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${String.format(Locale.US, "%.1f", proc.percent)}%",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        VexelLinearBar(
                            progress = (proc.percent / 100.0).toFloat(),
                            accentColor = MaterialTheme.colorScheme.primary,
                            height = 3.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CpuSocCard(
    snapshot: FastTelemetrySnapshot,
    topology: TopologyInfo?,
    coresCount: Int,
    cpuHistory: List<Float>,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val tempC = snapshot.thermalZones.maxOfOrNull { it.maxTempMillic }?.takeIf { it > 0 }?.div(1000.0)
    val tempColor = when {
        tempC != null && tempC >= 70.0 -> palette.danger
        tempC != null && tempC >= 55.0 -> palette.warning
        else -> palette.success
    }
    val totalCores = topology?.coreCount ?: coresCount
    val topoText = when {
        topology == null -> if (totalCores > 0) "$totalCores core" else "N/A"
        topology.clusterSizes.size == 2 -> "${topology.clusterSizes[0]}+${topology.clusterSizes[1]}"
        else -> "$totalCores core · ${topology.clusterSizes.size} cluster"
    }

    VexelCard(modifier = modifier.height(176.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = palette.primaryText,
                    modifier = Modifier.size(16.dp)
                )
                Text("CPU", style = MaterialTheme.typography.titleSmall)
            }
            Text(
                text = if (tempC != null) "${String.format(Locale.US, "%.1f", tempC)} °C" else "N/A",
                style = MaterialTheme.typography.labelLarge.tabular(),
                color = if (tempC != null) tempColor else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${String.format(Locale.US, "%.1f", snapshot.cpuLoadPercent)}%",
            style = MaterialTheme.typography.headlineSmall.tabular(),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "${Build.MODEL ?: "Device"} · $topoText",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(8.dp))
        VexelSparkline(
            samples = cpuHistory,
            accentColor = MaterialTheme.colorScheme.primary,
            minValue = 0f,
            maxValue = 100f,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
private fun PerCoreGridCard(
    cores: List<CoreCpu>,
    governor: GovernorInfo?,
    onOpenGovernor: () -> Unit
) {
    val palette = LocalVexelPalette.current
    VexelCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenGovernor) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Per-Core CPU",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = CircleShape,
                color = palette.tileSurface
            ) {
                Text(
                    text = governor?.governor ?: "Governor N/A",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.primaryText,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (cores.isEmpty()) {
            Text(
                text = "Membaca sampel inti CPU...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val rows = cores.chunked(4)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { rowCores ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowCores.forEach { core ->
                            val curMhz = if (core.curKhz > 0) "${core.curKhz / 1000}" else "N/A"
                            val range = if (core.minKhz > 0 && core.maxKhz > 0) {
                                "${core.minKhz / 1000}-${core.maxKhz / 1000}"
                            } else {
                                "N/A"
                            }
                            VexelCpuCoreBar(
                                coreIndex = core.index,
                                percent = core.percent,
                                curMhzText = if (core.curKhz > 0) "$curMhz MHz" else "N/A",
                                rangeText = range,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(4 - rowCores.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerBatteryCard(
    snapshot: FastTelemetrySnapshot,
    battery: Triple<Int, Int, Int>,
    powerHistory: List<Float>,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val level = battery.first
    val scale = battery.second.coerceAtLeast(1)
    val percent = if (level >= 0) level * 100.0 / scale else -1.0
    val voltageMv = battery.third
    val watts = snapshot.batteryPowerMw / 1000.0
    val maxW = (powerHistory.maxOrNull() ?: 10f).coerceAtLeast(5f)

    VexelCard(modifier = modifier.height(152.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BatteryChargingFull,
                contentDescription = null,
                tint = palette.success,
                modifier = Modifier.size(16.dp)
            )
            Text("Daya & Baterai", style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (watts > 0.0) "${String.format(Locale.US, "%.2f", watts)} W" else "N/A",
            style = MaterialTheme.typography.titleLarge.tabular(),
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (percent >= 0) "${String.format(Locale.US, "%.0f", percent)}% · ${String.format(Locale.US, "%.2f", voltageMv / 1000.0)} V" else "N/A",
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Thermostat,
                    contentDescription = null,
                    tint = palette.warning,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = if (snapshot.batteryTempTenthsC > 0) "${String.format(Locale.US, "%.1f", snapshot.batteryTempTenthsC / 10.0)} °C" else "N/A",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        VexelSparkline(
            samples = powerHistory,
            accentColor = palette.success,
            minValue = 0f,
            maxValue = maxW * 1.2f,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
private fun DeviceMetaCard(
    uptimeSeconds: Double,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    VexelCard(modifier = modifier.height(152.dp), onClick = onAbout) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = palette.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text("Perangkat", style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(10.dp))
        MonoKvRow("SDK", "API ${Build.VERSION.SDK_INT}")
        MonoKvRow("Uptime", if (uptimeSeconds > 0) fmtUptime(uptimeSeconds) else "N/A")
        MonoKvRow("Versi", BuildConfig.VERSION_NAME)
        Spacer(Modifier.weight(1f))
        Text(
            text = "Ketuk untuk info Vexel",
            style = MaterialTheme.typography.labelSmall,
            color = palette.primaryText
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwapControlSheet(
    rootShell: RootShell,
    isRoot: Boolean,
    swapInfo: SwapInfo?,
    memInfo: MemInfo?,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    var zram by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var mmStat by remember { mutableStateOf("") }
    var vmSwappiness by remember { mutableStateOf<String?>(null) }
    var vmOvercommit by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isRoot) {
        try {
            withContext(Dispatchers.IO) {
                if (isRoot) {
                    val zramPaths = listOf(
                        "/sys/block/zram0/mem_limit",
                        "/sys/block/zram0/comp_algorithm",
                        "/sys/block/zram0/backing_dev"
                    )
                    zram = rootShell.readNodes(zramPaths)
                    mmStat = rootShell.readNode("/sys/block/zram0/mm_stat")
                }
                vmSwappiness = runCatching { File("/proc/sys/vm/swappiness").readText().trim() }.getOrNull()
                vmOvercommit = runCatching { File("/proc/sys/vm/overcommit_memory").readText().trim() }.getOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep N/A fallback values
        }
    }

    val swapRatio = if (swapInfo != null && swapInfo.totalKb > 0) {
        (swapInfo.usedKb.toDouble() / swapInfo.totalKb.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("SWAP Control", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = if (isRoot) {
                    "Mode Root: menampilkan pembacaan swapfile, ZRAM, dan parameter VM."
                } else {
                    "Mode baca-saja: hanya nilai yang diizinkan sistem yang ditampilkan."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.tileSurface,
                    border = BorderStroke(BorderStrokeWidth, palette.borderSubtle)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VexelRingGauge(
                            progress = swapRatio,
                            label = "Swapfile",
                            valueText = if (swapInfo != null && swapInfo.totalKb > 0) "${(swapRatio * 100).toInt()}%" else "N/A",
                            accentColor = palette.success,
                            size = 76.dp
                        )
                        Text(
                            text = if (swapInfo != null && swapInfo.devices.isNotEmpty()) {
                                swapInfo.devices.first()
                            } else {
                                "Tidak aktif"
                            },
                            style = MaterialTheme.typography.labelSmall.monoTabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.tileSurface,
                    border = BorderStroke(BorderStrokeWidth, palette.borderSubtle)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VexelRingGauge(
                            progress = if (mmStat.isNotBlank()) 0.5f else 0f,
                            label = "ZRAM",
                            valueText = if (zram.isNotEmpty()) "Aktif" else "N/A",
                            accentColor = MaterialTheme.colorScheme.primary,
                            size = 76.dp
                        )
                        Text(
                            text = zram["/sys/block/zram0/comp_algorithm"] ?: "N/A",
                            style = MaterialTheme.typography.labelSmall.monoTabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.borderSubtle)

            Text("VM Parameters", style = MaterialTheme.typography.titleMedium)
            MonoKvRow("vm.swappiness", vmSwappiness ?: "N/A")
            MonoKvRow("vm.overcommit_memory", vmOvercommit ?: "N/A")
            MonoKvRow("zram.mem_limit", zram["/sys/block/zram0/mem_limit"] ?: "N/A")
            MonoKvRow("zram.mm_stat", mmStat.ifBlank { "N/A" })

            HorizontalDivider(color = palette.borderSubtle)

            Text("Memory Info", style = MaterialTheme.typography.titleMedium)
            val info = memInfo
            if (info == null) {
                Text("N/A", style = MaterialTheme.typography.bodySmall)
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.tileSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        MonoKvRow("MemTotal", "${info.totalKb} kB")
                        MonoKvRow("MemAvailable", "${info.availableKb} kB")
                        MonoKvRow("SwapTotal", "${info.swapTotalKb} kB")
                        MonoKvRow("SwapFree", "${info.swapFreeKb} kB")
                        MonoKvRow("SwapCached", "${info.swapCachedKb} kB")
                        MonoKvRow("Dirty", "${info.dirtyKb} kB")
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun TinyStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun MonoKvRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.monoTabular(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun fmtKb(kb: Long): String = when {
    kb >= 1024L * 1024L -> String.format(Locale.US, "%.2f GB", kb / 1024.0 / 1024.0)
    kb >= 1024L -> String.format(Locale.US, "%.0f MB", kb / 1024.0)
    else -> "$kb KB"
}

private fun fmtUptime(seconds: Double): String {
    val totalMinutes = (seconds / 60.0).toLong()
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return "${hours}j ${mins}m"
}
