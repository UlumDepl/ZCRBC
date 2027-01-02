package com.pikoforge.vexel.ui.screen

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.capability.WorkingMode
import com.pikoforge.vexel.core.telemetry.DiskIoSample
import com.pikoforge.vexel.core.telemetry.DiskIoStatus
import com.pikoforge.vexel.core.telemetry.TelemetryRepository
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.KeyValueRow
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelRingGauge
import com.pikoforge.vexel.ui.components.VexelSparkline
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun MiniStatColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun CategoryDot(label: String, bytes: Long, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.compose.foundation.layout.Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = formatBytes(bytes), style = MaterialTheme.typography.labelSmall.tabular(), fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun SegmentedStorageBar(
    appsBytes: Long,
    dataBytes: Long,
    cacheBytes: Long,
    otherBytes: Long,
    totalBytes: Long,
    palette: com.pikoforge.vexel.ui.theme.VexelPalette
) {
    val segments = listOf(
        appsBytes to palette.accentRam,
        dataBytes to palette.accentZram,
        cacheBytes to palette.accentSwap,
        otherBytes to palette.accentStorage
    ).filter { it.first > 0 }

    val safeTotal = totalBytes.coerceAtLeast(1L).toDouble()
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(CircleShape)
            .background(palette.track)
    ) {
        val w = size.width
        var x = 0f
        segments.forEach { (bytes, color) ->
            val segmentW = ((bytes.toDouble() / safeTotal) * w).toFloat().coerceAtLeast(2f)
            if (x < w) {
                drawRect(
                    color = color,
                    topLeft = androidx.compose.ui.geometry.Offset(x, 0f),
                    size = androidx.compose.ui.geometry.Size(segmentW.coerceAtMost(w - x), size.height)
                )
            }
            x += segmentW
        }
    }
}

private fun formatIoSpeed(mbPerSec: Double): String = if (mbPerSec >= 1.0) {
    String.format(Locale.US, "%.2f MB/s", mbPerSec)
} else {
    String.format(Locale.US, "%.0f KB/s", mbPerSec * 1024.0)
}

private fun formatIops(iops: Double): String = if (iops >= 100.0) {
    String.format(Locale.US, "%.0f", iops)
} else {
    String.format(Locale.US, "%.1f", iops)
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1_000_000_000L -> String.format(Locale.US, "%.1f GB", bytes.toDouble() / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / 1_000_000.0)
        bytes >= 1_000L -> String.format(Locale.US, "%.1f KB", bytes.toDouble() / 1_000.0)
        else -> "$bytes B"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StorageDetailScreen(
    telemetryRepository: TelemetryRepository,
    capabilityRepository: CapabilityRepository,
    rootShell: RootShell,
    shizukuBridge: ShizukuBridge,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    val storage by telemetryRepository.storageFlow.collectAsState()
    val caps by capabilityRepository.capabilitiesFlow.collectAsState()
    val diskIoStatus by telemetryRepository.diskIoStatusFlow.collectAsState()
    val diskIoHistory by telemetryRepository.diskIoHistoryFlow.collectAsState()
    val isElevated = caps.workingMode != WorkingMode.BASIC
    val canFstrim = isElevated
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings = com.pikoforge.vexel.VexelApplication.instance.settings
    val usagePromptDismissed by settings.usageAccessPromptDismissedFlow.collectAsState()

    var showFstrimDialog by remember { mutableStateOf(false) }
    var showUsageAccessDialog by remember { mutableStateOf(false) }
    var fstrimRunning by remember { mutableStateOf(false) }

    val blurActive = showFstrimDialog || showUsageAccessDialog

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        try {
                            telemetryRepository.refreshStorageSnapshot()
                            val cats = telemetryRepository.sampleStorageCategories()
                            if (cats.hasUsageAccess && settings.isUsageAccessPromptDismissed()) {
                                settings.setUsageAccessPromptDismissed(false)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Ignore
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Load categories, health & start lifecycle-bound disk I/O polling on IO dispatcher
    androidx.compose.runtime.LaunchedEffect(lifecycleOwner, isElevated) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.IO) {
                try {
                    telemetryRepository.refreshStorageSnapshot()
                    telemetryRepository.sampleStorageCategories()
                    if (isElevated) {
                        telemetryRepository.sampleStorageHealth()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // ignore
                }
            }
            if (!isElevated) return@repeatOnLifecycle
            try {
                withContext(Dispatchers.IO) {
                    telemetryRepository.sampleDiskIo()
                }
                delay(250L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // ignore
            }
            while (true) {
                try {
                    withContext(Dispatchers.IO) {
                        telemetryRepository.sampleDiskIo()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // ignore
                }
                delay(1500L)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .vexelBackdropBlur(blurActive)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // TopBar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onBackground)
            }
            Text(text = stringResource(R.string.detail_storage_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        }

        // Hero Ring Gauge
        storage?.let { s ->
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VexelRingGauge(
                            progress = s.usedPercent,
                            label = "",
                            valueText = "${(s.usedPercent * 100f).roundToInt()}%",
                            accentColor = palette.accentStorage,
                            size = 96.dp,
                            strokeWidth = 11.dp
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MiniStatColumn("Used", TelemetryRepository.formatDecimalGb(s.usedBytes), modifier = Modifier.weight(1f))
                        MiniStatColumn("Total", TelemetryRepository.formatDecimalGb(s.totalBytes), modifier = Modifier.weight(1f))
                        MiniStatColumn("Available", TelemetryRepository.formatDecimalGb(s.availableBytes), modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Storage Categories (StorageStatsManager)
        val categories by telemetryRepository.storageCategoriesFlow.collectAsState()
        if (categories.hasUsageAccess) {
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Category Breakdown", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    SegmentedStorageBar(
                        appsBytes = categories.appsBytes,
                        dataBytes = categories.dataBytes,
                        cacheBytes = categories.cacheBytes,
                        otherBytes = categories.otherBytes,
                        totalBytes = storage?.totalBytes ?: 0L,
                        palette = palette
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CategoryDot("Apps", categories.appsBytes, palette.accentRam)
                        CategoryDot("Data", categories.dataBytes, palette.accentZram)
                        CategoryDot("Cache", categories.cacheBytes, palette.accentSwap)
                        CategoryDot("Others", categories.otherBytes, palette.accentStorage)
                        CategoryDot("Available", storage?.availableBytes ?: 0L, palette.track)
                    }
                }
            }
        } else if (!usagePromptDismissed) {
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Category Breakdown", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Surface(shape = RoundedCornerShape(12.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Grant Usage Access to view storage breakdown by category.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                            ) {
                                OutlinedButton(
                                    onClick = { settings.setUsageAccessPromptDismissed(true) },
                                    modifier = Modifier.heightIn(min = 44.dp)
                                ) {
                                    Text("Skip", maxLines = 1, softWrap = false)
                                }
                                FilledTonalButton(
                                    onClick = {
                                        if (isElevated) {
                                            scope.launch {
                                                val granted = withContext(Dispatchers.IO) {
                                                    if (caps.workingMode == WorkingMode.ROOT_SU) {
                                                        rootShell.runTrustedBatchWithTimeout(
                                                            "appops set ${context.packageName} android:usage_stats allow",
                                                            3L
                                                        ) != null
                                                    } else {
                                                        val r = shizukuBridge.runAllowedDaemonCommandSuspend(
                                                            "grant_usage_stats",
                                                            context.packageName,
                                                            3_000L
                                                        )
                                                        r != null && !r.startsWith("error=")
                                                    }
                                                }
                                                val updated = withContext(Dispatchers.IO) {
                                                    telemetryRepository.sampleStorageCategories()
                                                }
                                                if (!granted && !updated.hasUsageAccess) {
                                                    showUsageAccessDialog = true
                                                }
                                            }
                                        } else {
                                            showUsageAccessDialog = true
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 44.dp)
                                ) {
                                    Text(stringResource(R.string.power_stats_grant_usage), maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }

        // I/O Activity and Disk Check are automatically hidden in Basic mode
        if (isElevated) {
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("I/O Activity", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        if (diskIoHistory.isNotEmpty()) {
                            val latest = diskIoHistory.last()
                            Text(
                                text = "Read: ${formatIoSpeed(latest.readMbPerSec)}  Write: ${formatIoSpeed(latest.writeMbPerSec)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = palette.accentStorage
                            )
                        }
                    }
                    if (diskIoHistory.size >= 2) {
                        VexelSparkline(
                            samples = diskIoHistory.map { it.readMbPerSec.toFloat() },
                            accentColor = palette.accentStorage,
                            minValue = 0f,
                            maxValue = (diskIoHistory.maxOfOrNull { it.readMbPerSec } ?: 10.0).toFloat().coerceAtLeast(10f),
                            strokeWidth = 2.dp,
                            modifier = Modifier.fillMaxWidth().height(60.dp)
                        )
                        VexelSparkline(
                            samples = diskIoHistory.map { it.writeMbPerSec.toFloat() },
                            accentColor = palette.accentSwap,
                            minValue = 0f,
                            maxValue = (diskIoHistory.maxOfOrNull { it.writeMbPerSec } ?: 10.0).toFloat().coerceAtLeast(10f),
                            strokeWidth = 2.dp,
                            modifier = Modifier.fillMaxWidth().height(60.dp)
                        )
                        diskIoHistory.lastOrNull()?.let { io ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                KeyValueRow("IOPS", formatIops(io.iops), monospaced = true)
                                KeyValueRow("Busy %", String.format(Locale.US, "%.1f%%", io.busyPercent), monospaced = true)
                                KeyValueRow("Device", io.deviceName)
                            }
                        }
                    } else {
                        val ioMsg = when (diskIoStatus) {
                            DiskIoStatus.NEEDS_PRIVILEGE -> "Root or Shizuku is required to read I/O stats."
                            DiskIoStatus.NODE_UNAVAILABLE -> "Node unavailable on this device."
                            DiskIoStatus.LOADING, DiskIoStatus.ACTIVE -> "Collecting I/O samples…"
                        }
                        Text(ioMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Disk Check
            val health by telemetryRepository.storageHealthFlow.collectAsState()
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Disk Check", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    KeyValueRow("Media Type", health.mediaType)
                    health.lifeTimeA?.let { KeyValueRow("Life Time Est A", TelemetryRepository.formatJedecLifeTime(it), monospaced = true) }
                    health.lifeTimeB?.let { KeyValueRow("Life Time Est B", TelemetryRepository.formatJedecLifeTime(it), monospaced = true) }
                    health.preEol?.let { KeyValueRow("Pre-EOL Info", TelemetryRepository.formatJedecPreEol(it), monospaced = true) }
                    if (!health.supported) {
                        Text("Health descriptors unavailable on this kernel.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("Health descriptors verified", style = MaterialTheme.typography.bodySmall, color = palette.success)
                    }
                }
            }
        }

        // FSTRIM Button (async IO with non-blocking loading indicator)
        if (canFstrim) {
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Maintenance", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text("Trim unused filesystem blocks.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(10.dp))
                    FilledTonalButton(
                        onClick = { showFstrimDialog = true },
                        enabled = !fstrimRunning,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        if (fstrimRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Running…", maxLines = 1, softWrap = false)
                        } else {
                            Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Run FSTRIM", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    // FSTRIM Dialog
    if (showFstrimDialog) {
        VexelBlurredDialog(
            onDismissRequest = { showFstrimDialog = false },
            title = "FSTRIM",
            confirmText = stringResource(R.string.action_continue),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showFstrimDialog = false },
            onConfirm = {
                showFstrimDialog = false
                fstrimRunning = true
                scope.launch {
                    try {
                        val res = withContext(Dispatchers.IO) {
                            telemetryRepository.runFstrimResult()
                        }
                        if (TweakResult.isUnsupported(res)) {
                            TweakResult.showNotSupportToast(context)
                        } else {
                            showToast(TweakResult.toastMessageFor(res))
                        }
                    } finally {
                        fstrimRunning = false
                    }
                }
            }
        ) {
            Text("This runs sm fstrim using Root or Shizuku to free unused blocks on the filesystem.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    // Usage Access Dialog
    if (showUsageAccessDialog) {
        VexelBlurredDialog(
            onDismissRequest = { showUsageAccessDialog = false },
            title = "Usage Access Permission",
            confirmText = stringResource(R.string.power_stats_grant_usage),
            dismissText = "Skip",
            onDismissButton = {
                showUsageAccessDialog = false
                settings.setUsageAccessPromptDismissed(true)
            },
            onConfirm = {
                showUsageAccessDialog = false
                try {
                    val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    try {
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        showToast("Unable to open settings")
                    }
                }
            }
        ) {
            Text("Grant Usage Access so Vexel can display storage breakdown for Apps, Data, Cache, and Others.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
