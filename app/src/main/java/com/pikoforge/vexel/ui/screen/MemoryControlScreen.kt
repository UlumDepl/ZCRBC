package com.pikoforge.vexel.ui.screen

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.capability.WorkingMode
import com.pikoforge.vexel.core.memory.MemoryOverviewSnapshot
import com.pikoforge.vexel.core.memory.MemoryTuningController
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.DynamicThermometerIcon
import com.pikoforge.vexel.ui.components.KeyValueRow
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelConcentricMemoryRings
import com.pikoforge.vexel.ui.components.VexelLinearBar
import com.pikoforge.vexel.ui.components.VexelRingGauge
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.BorderStrokeWidth
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Locale

private fun formatTweakResult(res: TweakResult): String = TweakResult.toastMessageFor(res)

@Composable
private fun DarkAccentPillButton(
    text: String,
    onClick: () -> Unit,
    accentColor: androidx.compose.ui.graphics.Color? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    val fg = accentColor ?: palette.primaryText
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = palette.tileSurface,
        border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
        modifier = modifier.heightIn(min = 40.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun VmParamSlider(label: String, current: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    val palette = LocalVexelPalette.current
    var value by remember(current) { mutableFloatStateOf(current.toFloat()) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(value.toInt().toString(), style = MaterialTheme.typography.labelMedium.tabular(), fontWeight = FontWeight.SemiBold, color = palette.primaryText)
        }
        Slider(
            value = value,
            onValueChange = { value = it },
            valueRange = min.toFloat()..max.toFloat().coerceAtLeast(min.toFloat() + 1f),
            onValueChangeFinished = { onChange(value.toInt()) },
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            ),
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(min.toString(), style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(max.toString(), style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MemoryControlScreen(
    memoryTuningController: MemoryTuningController,
    capabilityRepository: CapabilityRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    val memory by memoryTuningController.sampleFlow.collectAsState()
    val caps by capabilityRepository.capabilitiesFlow.collectAsState()
    val canTune = caps.workingMode == WorkingMode.ROOT_SU || caps.workingMode == WorkingMode.SHIZUKU_ROOT
    val canSetOemRamExpand = caps.workingMode == WorkingMode.SHIZUKU_ADB || canTune

    var showSwapfileDialog by remember { mutableStateOf(false) }
    var swapfileSizeMb by remember { mutableFloatStateOf(2048f) }
    var showZramDialog by remember { mutableStateOf(false) }
    var zramSizeBytes by remember { mutableFloatStateOf(2147483648f) } // 2 GiB
    var zramAlgo by remember { mutableStateOf("lz4") }
    var showVmDialog by remember { mutableStateOf(false) }
    var showRamExpandDialog by remember { mutableStateOf(false) }
    var oemRamExpandMb by remember { mutableStateOf<Int?>(null) }
    var ramExpandSliderMb by remember { mutableFloatStateOf(2048f) }
    var confirmDropCache by remember { mutableStateOf(false) }
    var showRecheckDialog by remember { mutableStateOf(false) }

    val blurActive = showSwapfileDialog || showZramDialog || showVmDialog || showRamExpandDialog || confirmDropCache || showRecheckDialog

    LaunchedEffect(canSetOemRamExpand) {
        if (canSetOemRamExpand) {
            try {
                val mb = memoryTuningController.readOemRamExpandSizeMb()
                oemRamExpandMb = mb
                if (mb != null) ramExpandSliderMb = mb.toFloat()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Optional OEM setting
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val freeStorageBytes = remember {
        try {
            val sf = android.os.StatFs(android.os.Environment.getDataDirectory().absolutePath)
            sf.availableBytes
        } catch (_: Exception) {
            0L
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    memoryTuningController.refreshNow()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Retain last snapshot
                }
                delay(2000L)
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
            Text(text = stringResource(R.string.memory_tuning_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            IconButton(onClick = { showRecheckDialog = true }, modifier = Modifier.size(48.dp)) {
                Icon(imageVector = Icons.Filled.Info, contentDescription = stringResource(R.string.action_recheck), tint = palette.primaryText)
            }
        }

        // Hero 3-Ring Concentric Gauge
        memory?.let { mem ->
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("RAM · ZRAM · Swap", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        VexelConcentricMemoryRings(
                            ramRatio = mem.ramRatio,
                            zramRatio = mem.zramRatio,
                            swapRatio = if (mem.swapReadable) mem.swapRatio else 0f,
                            ramColor = palette.accentRam,
                            zramColor = palette.accentZram,
                            swapColor = palette.accentSwap,
                            size = 104.dp,
                            strokeWidth = 8.5.dp,
                            gap = 4.dp
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniLegendLine(
                                "RAM",
                                "${(mem.ramRatio * 100).toInt()}% · ${MemoryTuningController.formatBinaryKb(mem.ramUsedKb)}",
                                palette.accentRam
                            )
                            MiniLegendLine(
                                "ZRAM",
                                if (!mem.zram.configured) "Off" else if (!mem.zram.readable) "N/A" else "${(mem.zramRatio * 100).toInt()}% · ${MemoryTuningController.formatBinaryMiB(mem.zram.origDataBytes)}",
                                palette.accentZram
                            )
                            MiniLegendLine(
                                "Swap",
                                when {
                                    !mem.swapReadable -> "Restricted"
                                    mem.displayedSwapTotalKb > 0L -> "${(mem.swapRatio * 100).toInt()}% · ${MemoryTuningController.formatBinaryKb(mem.displayedSwapUsedKb)}"
                                    else -> "Off"
                                },
                                palette.accentSwap
                            )
                        }
                    }
                    HorizontalDivider(color = palette.borderSubtle)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Available", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(MemoryTuningController.formatBinaryKb(mem.memAvailableKb), style = MaterialTheme.typography.labelLarge.tabular(), fontWeight = FontWeight.SemiBold)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Cached", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(MemoryTuningController.formatBinaryKb(mem.cachedKb), style = MaterialTheme.typography.labelLarge.tabular(), fontWeight = FontWeight.SemiBold)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("SwapCached", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(MemoryTuningController.formatBinaryKb(mem.swapCachedKb), style = MaterialTheme.typography.labelLarge.tabular(), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Swapfile Card (compact layout, larger thicker ring, rich real metadata)
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            val swapfileEntry = memory?.swapEntries?.firstOrNull { !it.isZram && it.path == "/data/swapfile" }
            val isSwapfileActive = swapfileEntry != null
            val swapfileProgress = if (swapfileEntry != null && swapfileEntry.sizeKb > 0L) {
                (swapfileEntry.usedKb.toDouble() / swapfileEntry.sizeKb.toDouble()).coerceIn(0.0, 1.0).toFloat()
            } else {
                0f
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Swapfile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = if (swapfileEntry != null) {
                            "${MemoryTuningController.formatBinaryKb(swapfileEntry.usedKb)} / ${MemoryTuningController.formatBinaryKb(swapfileEntry.sizeKb)}"
                        } else {
                            "Not created"
                        },
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (swapfileEntry != null) {
                            "/data/swapfile · Priority ${swapfileEntry.priority}"
                        } else if (freeStorageBytes > 0L) {
                            "/data/swapfile · ${String.format(Locale.US, "%.1f GB free", freeStorageBytes / 1_000_000_000.0)}"
                        } else {
                            "/data/swapfile"
                        },
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DarkAccentPillButton(
                            text = if (isSwapfileActive) "ADJUST" else "CREATE",
                            onClick = {
                                if (canTune) {
                                    showSwapfileDialog = true
                                } else {
                                    TweakResult.showNotSupportToast(context)
                                }
                            }
                        )
                        if (isSwapfileActive && canTune) {
                            DarkAccentPillButton(
                                text = "REMOVE",
                                accentColor = palette.danger,
                                onClick = {
                                    scope.launch {
                                        val res = memoryTuningController.removeSwapfile()
                                        if (TweakResult.isUnsupported(res)) {
                                            TweakResult.showNotSupportToast(context)
                                        } else {
                                            showToast(formatTweakResult(res))
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
                VexelRingGauge(
                    progress = swapfileProgress,
                    label = "",
                    valueText = if (isSwapfileActive) "${(swapfileProgress * 100f).toInt()}%" else "--",
                    accentColor = palette.accentSwap,
                    size = 68.dp,
                    strokeWidth = 8.dp
                )
            }
        }

        // ZRAM Card (compact layout, larger thicker ring, rich real metadata)
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            val mem = memory
            if (mem != null) {
                val zramPriority = mem.swapEntries.firstOrNull { it.isZram }?.priority
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("ZRAM", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = when {
                                !mem.zram.configured -> "Disabled"
                                !mem.zram.readable -> "Unreadable"
                                else -> "${MemoryTuningController.formatBinaryMiB(mem.zram.origDataBytes)} / ${MemoryTuningController.formatBinaryMiB(mem.zram.diskSizeBytes)}"
                            },
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val metaParts = buildList {
                            mem.zram.activeAlgorithm?.let { add(it) }
                            mem.zram.compressionRatio?.let { add(String.format(Locale.US, "%.2fx", it)) }
                            zramPriority?.let { add("Prio $it") }
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Resets on reboot", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        DarkAccentPillButton(
                            text = "ADJUST",
                            onClick = {
                                if (canTune) {
                                    mem.zram.activeAlgorithm?.let { zramAlgo = it }
                                    if (mem.zram.diskSizeBytes > 0L) zramSizeBytes = mem.zram.diskSizeBytes.toFloat()
                                    showZramDialog = true
                                } else {
                                    TweakResult.showNotSupportToast(context)
                                }
                            }
                        )
                    }
                    VexelRingGauge(
                        progress = mem.zramRatio,
                        label = "",
                        valueText = when {
                            !mem.zram.configured -> "Off"
                            !mem.zram.readable -> "N/A"
                            else -> "${(mem.zramRatio * 100).toInt()}%"
                        },
                        accentColor = palette.accentZram,
                        size = 68.dp,
                        strokeWidth = 8.dp
                    )
                }
            }
        }

        // Optional OEM RAM Expansion card for Shizuku ADB / Root devices exposing ram_expand_size
        if (canSetOemRamExpand && oemRamExpandMb != null) {
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("RAM Expansion", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = if ((oemRamExpandMb ?: 0) <= 0) "Disabled · restart required" else "${oemRamExpandMb} MiB · restart required",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    DarkAccentPillButton(
                        text = "ADJUST",
                        onClick = {
                            ramExpandSliderMb = (oemRamExpandMb ?: 0).toFloat()
                            showRamExpandDialog = true
                        }
                    )
                }
            }
        }

        // VM Parameters Card (compact active summary + ADJUST pill opening modal slider dialog)
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!canTune) Icon(Icons.Filled.Lock, contentDescription = null, tint = palette.warning, modifier = Modifier.size(16.dp))
                    Text("VM Parameters", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val vm = memory?.vmParams
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "swappiness : ${vm?.swappiness ?: "--"}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "extra_free_kbytes : ${vm?.extraFreeKbytes ?: "--"}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "watermark_scale_factor : ${vm?.watermarkScaleFactor ?: "--"}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "vfs_cache_pressure : ${vm?.vfsCachePressure ?: "--"}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "dirty_ratio : ${vm?.dirtyRatio ?: "--"} · bg : ${vm?.dirtyBackgroundRatio ?: "--"}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    DarkAccentPillButton(
                        text = "ADJUST",
                        onClick = {
                            if (canTune) {
                                showVmDialog = true
                            } else {
                                TweakResult.showNotSupportToast(context)
                            }
                        }
                    )
                }
                HorizontalDivider(color = palette.borderSubtle)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(
                        onClick = {
                            if (canTune) {
                                confirmDropCache = true
                            } else {
                                TweakResult.showNotSupportToast(context)
                            }
                        },
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.drop_page_cache), maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Active Swap Card
        memory?.let { mem ->
            if (mem.swapEntries.isNotEmpty()) {
                VexelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Active Swap", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        mem.swapEntries.forEach { entry ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = palette.tileSurface,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(entry.path, style = MaterialTheme.typography.labelSmall.tabular(), fontWeight = FontWeight.Medium)
                                        Text(entry.type, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Size: ${MemoryTuningController.formatBinaryKb(entry.sizeKb)}", style = MaterialTheme.typography.bodySmall.tabular())
                                        Text("Used: ${MemoryTuningController.formatBinaryKb(entry.usedKb)}", style = MaterialTheme.typography.bodySmall.tabular())
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Priority: ${entry.priority}", style = MaterialTheme.typography.bodySmall.tabular())
                                        Text(if (entry.isZram) "ZRAM" else "File/Partition", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ZRAM Statistics Card
        memory?.let { mem ->
            if (mem.zram.configured && mem.zram.readable) {
                VexelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("ZRAM Statistics", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        KeyValueRow("Original Data", MemoryTuningController.formatBinaryMiB(mem.zram.origDataBytes), monospaced = true)
                        KeyValueRow("Compressed Data", MemoryTuningController.formatBinaryMiB(mem.zram.comprDataBytes), monospaced = true)
                        mem.zram.compressionRatio?.let { KeyValueRow("Compression Ratio", String.format(Locale.US, "%.2fx", it), monospaced = true) }
                        mem.zram.compressedPercent?.let { KeyValueRow("Compressed Size", String.format(Locale.US, "%.1f%%", it), monospaced = true) }
                        KeyValueRow("Mem Used", MemoryTuningController.formatBinaryMiB(mem.zram.memUsedBytes), monospaced = true)
                        KeyValueRow(
                            "Mem Limit",
                            if (mem.zram.memLimitBytes <= 0L) "Unlimited" else MemoryTuningController.formatBinaryMiB(mem.zram.memLimitBytes),
                            monospaced = true
                        )
                        KeyValueRow("Mem Used Max", MemoryTuningController.formatBinaryMiB(mem.zram.memUsedMaxBytes), monospaced = true)
                        KeyValueRow("Same Pages", mem.zram.samePages.toString(), monospaced = true)
                        KeyValueRow("Pages Compacted", mem.zram.pagesCompacted.toString(), monospaced = true)
                        KeyValueRow("Huge Pages", mem.zram.hugePages.toString(), monospaced = true)
                        mem.zram.backingDev?.let { KeyValueRow("Backing Device", it) }
                        if (mem.zram.bdCountBytes > 0) {
                            KeyValueRow("BD Count", MemoryTuningController.formatBinaryMiB(mem.zram.bdCountBytes), monospaced = true)
                            KeyValueRow("BD Reads", MemoryTuningController.formatBinaryMiB(mem.zram.bdReadsBytes), monospaced = true)
                            KeyValueRow("BD Writes", MemoryTuningController.formatBinaryMiB(mem.zram.bdWritesBytes), monospaced = true)
                        }
                    }
                }
            }
        }

        // Swap I/O Card
        memory?.let { mem ->
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Swap I/O", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    val pageSize = mem.swapIo.pageSizeBytes
                    KeyValueRow("Read from Swap", MemoryTuningController.formatBinaryMiB(mem.swapIo.readBytes), monospaced = true)
                    KeyValueRow("Written to Swap", MemoryTuningController.formatBinaryMiB(mem.swapIo.writeBytes), monospaced = true)
                    KeyValueRow("Page Size", "$pageSize bytes", monospaced = true)
                }
            }
        }

        // Full Meminfo Card
        memory?.let { mem ->
            if (mem.memInfoEntries.isNotEmpty()) {
                VexelCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Memory Info", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text("/proc/meminfo", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("${mem.memInfoEntries.size} entries", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            mem.memInfoEntries.forEach { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(entry.key, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    Text("${entry.valueKb} ${entry.rawUnit}", style = MaterialTheme.typography.bodySmall.tabular(), fontWeight = FontWeight.Medium, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    // Swapfile Dialog
    if (showSwapfileDialog) {
        VexelBlurredDialog(
            onDismissRequest = { showSwapfileDialog = false },
            title = "Swapfile",
            confirmText = stringResource(R.string.action_continue),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showSwapfileDialog = false },
            onConfirm = {
                showSwapfileDialog = false
                scope.launch {
                    val res = memoryTuningController.createSwapfile(swapfileSizeMb.toLong())
                    if (TweakResult.isUnsupported(res)) {
                        TweakResult.showNotSupportToast(context)
                    } else {
                        showToast(formatTweakResult(res))
                    }
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Swapfile Size", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = swapfileSizeMb,
                    onValueChange = { swapfileSizeMb = it },
                    valueRange = 64f..16384f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
                )
                Text("${swapfileSizeMb.toInt()} MiB", style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold)
                Text("Keep at least 2 GB of free storage above the selected size.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    // ZRAM Dialog
    if (showZramDialog) {
        var algoMenuOpen by remember { mutableStateOf(false) }
        val algoOptions = remember(memory?.zram?.availableAlgorithms) {
            memory?.zram?.availableAlgorithms?.takeIf { it.isNotEmpty() } ?: listOf("lz4", "zstd", "lzo")
        }
        VexelBlurredDialog(
            onDismissRequest = { showZramDialog = false },
            title = "ZRAM",
            confirmText = stringResource(R.string.action_continue),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showZramDialog = false },
            onConfirm = {
                showZramDialog = false
                scope.launch {
                    val res = memoryTuningController.applyZramConfig(zramSizeBytes.toLong(), zramAlgo.takeIf { it.isNotEmpty() })
                    if (TweakResult.isUnsupported(res)) {
                        TweakResult.showNotSupportToast(context)
                    } else {
                        showToast(if (res is TweakResult.Success) "ZRAM: ${res.message}" else formatTweakResult(res))
                    }
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("ZRAM Size", style = MaterialTheme.typography.bodyMedium)
                val maxZramBytes = ((memory?.memTotalKb ?: 8_388_608L) * 1024L).toFloat().coerceAtLeast(1024f * 1024f * 1024f)
                Slider(
                    value = zramSizeBytes.coerceIn(0f, maxZramBytes),
                    onValueChange = { zramSizeBytes = it },
                    valueRange = 0f..maxZramBytes,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
                )
                Text(if (zramSizeBytes <= 0f) "Disable" else MemoryTuningController.formatBinaryMiB(zramSizeBytes.toLong()), style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold)

                Text("Compression Algorithm", style = MaterialTheme.typography.bodyMedium)
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { algoMenuOpen = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(zramAlgo, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(
                        expanded = algoMenuOpen,
                        onDismissRequest = { algoMenuOpen = false },
                        containerColor = palette.cardSurface
                    ) {
                        algoOptions.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt) },
                                trailingIcon = {
                                    if (opt == zramAlgo) Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.primaryText, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    zramAlgo = opt
                                    algoMenuOpen = false
                                }
                            )
                        }
                    }
                }
                Text("Settings reset when the device reboots.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    // VM Parameters Modal Dialog with all sliders (dirty_ratio & dirty_background_ratio min=0 matching kernel)
    if (showVmDialog) {
        val vm = memory?.vmParams
        val extraFreeMax = ((memory?.memTotalKb ?: 0L) / 4L).toInt().coerceAtLeast(1)
        VexelBlurredDialog(
            onDismissRequest = { showVmDialog = false },
            title = "VM Parameters",
            confirmText = stringResource(R.string.action_close),
            onConfirm = { showVmDialog = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VmParamSlider("vm.swappiness", vm?.swappiness ?: 60, 0, 200) { v ->
                    scope.launch {
                        val res = memoryTuningController.writeVmInt("/proc/sys/vm/swappiness", v, 0, 200)
                        if (TweakResult.isUnsupported(res)) TweakResult.showNotSupportToast(context)
                        else showToast(if (res is TweakResult.Success) "swappiness: ${res.message}" else formatTweakResult(res))
                    }
                }
                VmParamSlider("vm.vfs_cache_pressure", vm?.vfsCachePressure ?: 100, 1, 500) { v ->
                    scope.launch {
                        val res = memoryTuningController.writeVmInt("/proc/sys/vm/vfs_cache_pressure", v, 1, 500)
                        if (TweakResult.isUnsupported(res)) TweakResult.showNotSupportToast(context)
                        else showToast(if (res is TweakResult.Success) "vfs_cache_pressure: ${res.message}" else formatTweakResult(res))
                    }
                }
                VmParamSlider("vm.watermark_scale_factor", vm?.watermarkScaleFactor ?: 10, 1, 1000) { v ->
                    scope.launch {
                        val res = memoryTuningController.writeVmInt("/proc/sys/vm/watermark_scale_factor", v, 1, 1000)
                        if (TweakResult.isUnsupported(res)) TweakResult.showNotSupportToast(context)
                        else showToast(if (res is TweakResult.Success) "watermark_scale_factor: ${res.message}" else formatTweakResult(res))
                    }
                }
                VmParamSlider("vm.dirty_ratio", vm?.dirtyRatio ?: 20, 0, 80) { v ->
                    scope.launch {
                        val res = memoryTuningController.writeVmInt("/proc/sys/vm/dirty_ratio", v, 0, 80)
                        if (TweakResult.isUnsupported(res)) TweakResult.showNotSupportToast(context)
                        else showToast(if (res is TweakResult.Success) "dirty_ratio: ${res.message}" else formatTweakResult(res))
                    }
                }
                VmParamSlider("vm.dirty_background_ratio", vm?.dirtyBackgroundRatio ?: 10, 0, 80) { v ->
                    scope.launch {
                        val res = memoryTuningController.writeVmInt("/proc/sys/vm/dirty_background_ratio", v, 0, 80)
                        if (TweakResult.isUnsupported(res)) TweakResult.showNotSupportToast(context)
                        else showToast(if (res is TweakResult.Success) "dirty_background_ratio: ${res.message}" else formatTweakResult(res))
                    }
                }
                VmParamSlider("vm.extra_free_kbytes", vm?.extraFreeKbytes ?: 0, 0, extraFreeMax) { v ->
                    scope.launch {
                        val res = memoryTuningController.writeVmInt("/proc/sys/vm/extra_free_kbytes", v, 0, extraFreeMax)
                        if (TweakResult.isUnsupported(res)) TweakResult.showNotSupportToast(context)
                        else showToast(if (res is TweakResult.Success) "extra_free_kbytes: ${res.message}" else formatTweakResult(res))
                    }
                }
            }
        }
    }

    // OEM RAM Expansion Dialog (Shizuku ADB / Root)
    if (showRamExpandDialog) {
        VexelBlurredDialog(
            onDismissRequest = { showRamExpandDialog = false },
            title = "RAM Expansion",
            confirmText = stringResource(R.string.action_continue),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showRamExpandDialog = false },
            onConfirm = {
                showRamExpandDialog = false
                val targetMb = ramExpandSliderMb.toInt()
                scope.launch {
                    val res = memoryTuningController.setOemRamExpandSizeMb(targetMb)
                    if (TweakResult.isUnsupported(res)) {
                        TweakResult.showNotSupportToast(context)
                    } else {
                        if (res is TweakResult.Success) oemRamExpandMb = targetMb
                        showToast(formatTweakResult(res))
                    }
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Virtual RAM size", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = ramExpandSliderMb.coerceIn(0f, 12288f),
                    onValueChange = { ramExpandSliderMb = it },
                    valueRange = 0f..12288f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                    )
                )
                Text(
                    text = if (ramExpandSliderMb <= 0f) "Disabled" else "${ramExpandSliderMb.toInt()} MiB",
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Requires a device reboot to take effect. Supported only on OEM builds with ram_expand_size.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // Drop Cache Confirm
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
                    if (TweakResult.isUnsupported(res)) {
                        TweakResult.showNotSupportToast(context)
                    } else {
                        showToast(formatTweakResult(res))
                    }
                }
            }
        ) {
            Text(stringResource(R.string.drop_page_cache_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    // Recheck Dialog
    if (showRecheckDialog) {
        VexelBlurredDialog(
            onDismissRequest = { showRecheckDialog = false },
            title = "Recheck",
            confirmText = stringResource(R.string.action_continue),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showRecheckDialog = false },
            onConfirm = {
                showRecheckDialog = false
                capabilityRepository.refresh()
            }
        ) {
            Text("This will re-run the Root/Shizuku probe and update Working Mode.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
