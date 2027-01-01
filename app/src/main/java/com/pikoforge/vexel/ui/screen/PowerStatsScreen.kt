package com.pikoforge.vexel.ui.screen

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInNew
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.power.AppPowerScene
import com.pikoforge.vexel.core.power.PowerFilter
import com.pikoforge.vexel.core.power.PowerSample
import com.pikoforge.vexel.core.power.PowerSort
import com.pikoforge.vexel.core.power.PowerStatsStore
import com.pikoforge.vexel.core.telemetry.BatterySnapshot
import com.pikoforge.vexel.core.telemetry.TelemetryRepository
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.KeyValueRow
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.BorderStrokeWidth
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PowerStatsScreen(
    powerStatsStore: PowerStatsStore,
    battery: BatterySnapshot?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val summary by powerStatsStore.summaryFlow.collectAsState()

    var filter by remember { mutableStateOf(PowerFilter.ALL) }
    var sort by remember { mutableStateOf(PowerSort.POWER) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    var showBatteryInfo by remember { mutableStateOf(false) }
    var showConfirmReset by remember { mutableStateOf(false) }
    var showChartHelp by remember { mutableStateOf(false) }
    var showAttributionHelp by remember { mutableStateOf(false) }
    var selectedApp by remember { mutableStateOf<AppPowerScene?>(null) }

    val resetDoneMsg = stringResource(R.string.power_stats_reset_done)
    val pkgCopiedMsg = stringResource(R.string.power_stats_pkg_copied)
    val settingsUnavailableMsg = stringResource(R.string.settings_open_failed)

    val iconCache = remember { LruCache<String, ImageBitmap>(96) }

    LaunchedEffect(Unit) {
        VexelLogManager.event("PowerStats", "Membuka halaman Statistik Daya")
        powerStatsStore.refreshFullSummary(battery)
    }

    DisposableEffect(lifecycleOwner, battery) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    powerStatsStore.refreshFullSummary(battery)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val displayedApps = remember(summary.appScenes, filter, sort) {
        val filtered = when (filter) {
            PowerFilter.ALL -> summary.appScenes
            PowerFilter.DISCHARGING -> summary.appScenes.filter { !it.predominantlyCharging }
            PowerFilter.CHARGING -> summary.appScenes.filter { it.predominantlyCharging }
        }
        when (sort) {
            PowerSort.POWER -> filtered.sortedWith(
                compareByDescending<AppPowerScene> { it.avgPowerWatts }
                    .thenByDescending { it.foregroundDurationMs }
            )
            PowerSort.TEMPERATURE -> filtered.sortedWith(
                compareByDescending<AppPowerScene> { it.maxTempC }
                    .thenByDescending { it.avgTempC }
            )
            PowerSort.DURATION -> filtered.sortedWith(
                compareByDescending<AppPowerScene> { it.foregroundDurationMs }
                    .thenByDescending { it.avgPowerWatts }
            )
        }
    }

    val blurActive = showConfirmReset || showChartHelp || showAttributionHelp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .vexelBackdropBlur(blurActive)
            .statusBarsPadding()
    ) {
        // TopBar clean
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = stringResource(R.string.power_stats_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showBatteryInfo = true }, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = stringResource(R.string.detail_battery_title),
                    tint = palette.primaryText
                )
            }
            IconButton(onClick = { showConfirmReset = true }, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.power_stats_reset),
                    tint = palette.danger
                )
            }
        }

        // Single LazyColumn scroll container (zero nested scrollables)
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Item 1: Statistik Grafik Baterai
            item(key = "power_chart_card") {
                val activeTemp = battery?.temperatureC ?: summary.latestTempC
                val activeVolt = battery?.voltageV ?: summary.latestVoltageV
                val activeLevel = battery?.levelPercent ?: summary.latestLevel
                val isChg = battery?.isCharging ?: (summary.samples.lastOrNull()?.isCharging == true)
                val statusText = battery?.statusLabel ?: summary.latestStatusLabel

                VexelCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.power_stats_chart_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                onClick = { showChartHelp = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HelpOutline,
                                    contentDescription = stringResource(R.string.power_stats_chart_help_title),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isChg) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                                contentDescription = null,
                                tint = palette.accentBattery,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "$activeLevel%",
                                style = MaterialTheme.typography.titleLarge.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = palette.accentBattery
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    BatteryHistoryChart(
                        samples = summary.samples,
                        dischargeColor = MaterialTheme.colorScheme.primary,
                        chargeColor = palette.accentBattery,
                        gapColor = palette.borderSubtle,
                        gridColor = palette.borderSubtle.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = palette.borderSubtle)
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricMiniColumn(
                            label = stringResource(R.string.power_stats_energy_label),
                            value = summary.latestWhRemaining?.let { String.format(Locale.US, "%.2f Wh", it) } ?: "-- Wh",
                            modifier = Modifier.weight(1f)
                        )
                        MetricMiniColumn(
                            label = stringResource(R.string.power_stats_temp_label),
                            value = if (activeTemp > 0.0) String.format(Locale.US, "%.1f °C", activeTemp) else "-- °C",
                            modifier = Modifier.weight(1f)
                        )
                        MetricMiniColumn(
                            label = stringResource(R.string.power_stats_volt_label),
                            value = if (activeVolt > 0.0) String.format(Locale.US, "%.2f V", activeVolt) else "-- V",
                            modifier = Modifier.weight(1f)
                        )
                        MetricMiniColumn(
                            label = stringResource(R.string.power_stats_status_label),
                            value = statusText,
                            accent = if (isChg) palette.accentBattery else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1.2f)
                        )
                    }
                }
            }

            // Item 2: Ringkasan 3 Kolom (Rata-rata, Terpakai, Estimasi)
            item(key = "power_summary_card") {
                VexelCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SummaryStatTile(
                            label = stringResource(R.string.power_stats_avg_label),
                            value = summary.avgPowerWatts?.let { String.format(Locale.US, "%.2f W", it) } ?: "-- W",
                            modifier = Modifier.weight(1f)
                        )
                        SummaryStatTile(
                            label = stringResource(R.string.power_stats_used_label),
                            value = if (summary.usedDurationMs > 0L) TelemetryRepository.formatDurationHm(summary.usedDurationMs) else "--",
                            modifier = Modifier.weight(1f)
                        )
                        SummaryStatTile(
                            label = stringResource(R.string.power_stats_est_label),
                            value = summary.estimatedRemainingMinutes?.let { TelemetryRepository.formatDurationHm(it * 60_000L) } ?: "--",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Item 3: Header Aktivitas Aplikasi + Filter & Sort + Banner Izin Usage Access
            item(key = "power_apps_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.power_stats_apps_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            IconButton(
                                onClick = { showAttributionHelp = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HelpOutline,
                                    contentDescription = stringResource(R.string.power_stats_attribution_title),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Filter dropdown
                            Box {
                                val filterText = when (filter) {
                                    PowerFilter.ALL -> stringResource(R.string.filter_all)
                                    PowerFilter.DISCHARGING -> stringResource(R.string.power_stats_filter_discharging)
                                    PowerFilter.CHARGING -> stringResource(R.string.power_stats_filter_charging)
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = palette.cardSurface,
                                    border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { filterMenuOpen = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(filterText, style = MaterialTheme.typography.labelMedium)
                                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = filterMenuOpen,
                                    onDismissRequest = { filterMenuOpen = false },
                                    containerColor = palette.cardSurface
                                ) {
                                    listOf(
                                        PowerFilter.ALL to stringResource(R.string.filter_all),
                                        PowerFilter.DISCHARGING to stringResource(R.string.power_stats_filter_discharging),
                                        PowerFilter.CHARGING to stringResource(R.string.power_stats_filter_charging)
                                    ).forEach { (option, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            trailingIcon = {
                                                if (filter == option) {
                                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accentBattery, modifier = Modifier.size(18.dp))
                                                }
                                            },
                                            onClick = {
                                                filter = option
                                                filterMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }

                            // Sort dropdown
                            Box {
                                val sortText = when (sort) {
                                    PowerSort.POWER -> stringResource(R.string.power_stats_sort_power)
                                    PowerSort.TEMPERATURE -> stringResource(R.string.power_stats_sort_temp)
                                    PowerSort.DURATION -> stringResource(R.string.power_stats_sort_duration)
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = palette.cardSurface,
                                    border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { sortMenuOpen = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(sortText, style = MaterialTheme.typography.labelMedium)
                                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = sortMenuOpen,
                                    onDismissRequest = { sortMenuOpen = false },
                                    containerColor = palette.cardSurface
                                ) {
                                    listOf(
                                        PowerSort.POWER to stringResource(R.string.power_stats_sort_power),
                                        PowerSort.TEMPERATURE to stringResource(R.string.power_stats_sort_temp),
                                        PowerSort.DURATION to stringResource(R.string.power_stats_sort_duration)
                                    ).forEach { (option, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            trailingIcon = {
                                                if (sort == option) {
                                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accentBattery, modifier = Modifier.size(18.dp))
                                                }
                                            },
                                            onClick = {
                                                sort = option
                                                sortMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!summary.hasUsagePermission) {
                        VexelCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.power_stats_usage_perm_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    try {
                                        val withPkg = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        context.startActivity(withPkg)
                                    } catch (_: ActivityNotFoundException) {
                                        try {
                                            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                        } catch (_: ActivityNotFoundException) {
                                            showToast(settingsUnavailableMsg)
                                        }
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.power_stats_grant_usage))
                            }
                        }
                    }
                }
            }

            if (summary.hasUsagePermission && displayedApps.isEmpty()) {
                item(key = "power_apps_empty") {
                    VexelCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.power_stats_apps_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(displayedApps, key = { it.packageName }) { scene ->
                    val icon = remember(scene.packageName) {
                        loadAppIconCached(context.packageManager, iconCache, scene.packageName)
                    }
                    AppPowerSceneRow(
                        scene = scene,
                        icon = icon,
                        onClick = { selectedApp = scene }
                    )
                }
            }
        }
    }

    if (showBatteryInfo) {
        BatteryDetailSheet(
            battery = battery,
            onDismiss = { showBatteryInfo = false }
        )
    }

    if (showConfirmReset) {
        VexelBlurredDialog(
            onDismissRequest = { showConfirmReset = false },
            title = stringResource(R.string.power_stats_reset),
            confirmText = stringResource(R.string.action_clear),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showConfirmReset = false },
            onConfirm = {
                showConfirmReset = false
                scope.launch {
                    try {
                        powerStatsStore.resetSession()
                        showToast(resetDoneMsg)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        VexelLogManager.warn("PowerStats", "Reset sesi daya gagal", e)
                    }
                }
            }
        ) {
            Text(
                text = stringResource(R.string.power_stats_reset_confirm),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showChartHelp) {
        VexelBlurredDialog(
            onDismissRequest = { showChartHelp = false },
            title = stringResource(R.string.power_stats_chart_help_title),
            confirmText = stringResource(R.string.action_close),
            onConfirm = { showChartHelp = false }
        ) {
            Text(
                text = stringResource(R.string.power_stats_chart_help_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showAttributionHelp) {
        VexelBlurredDialog(
            onDismissRequest = { showAttributionHelp = false },
            title = stringResource(R.string.power_stats_attribution_title),
            confirmText = stringResource(R.string.action_close),
            onConfirm = { showAttributionHelp = false }
        ) {
            Text(
                text = stringResource(R.string.power_stats_attribution_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    val picked = selectedApp
    if (picked != null) {
        AppPowerDetailSheet(
            scene = picked,
            icon = loadAppIconCached(context.packageManager, iconCache, picked.packageName),
            onCopyPackage = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Package", picked.packageName))
                showToast(pkgCopiedMsg)
            },
            onOpenAppInfo = {
                try {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", picked.packageName, null)
                    )
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    showToast(settingsUnavailableMsg)
                }
            },
            onDismiss = { selectedApp = null }
        )
    }
}

@Composable
private fun BatteryHistoryChart(
    samples: List<PowerSample>,
    dischargeColor: Color,
    chargeColor: Color,
    gapColor: Color,
    gridColor: Color,
    modifier: Modifier = Modifier
) {
    val labelStyle = MaterialTheme.typography.labelSmall.tabular()
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val palette = LocalVexelPalette.current

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                listOf("100%", "75%", "50%", "25%", "0%").forEach { tick ->
                    Text(tick, style = labelStyle, color = labelColor)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.tileSurface.copy(alpha = 0.55f))
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    if (w <= 0f || h <= 0f) return@Canvas

                    val gridStroke = 0.8.dp.toPx()
                    listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                        val y = h * frac
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = gridStroke
                        )
                    }

                    if (samples.size < 2) return@Canvas

                    val tMin = samples.first().timestampMs
                    val tMax = samples.last().timestampMs
                    val tSpan = (tMax - tMin).coerceAtLeast(1L).toFloat()
                    val strokePx = 2.4.dp.toPx()

                    fun toPoint(s: PowerSample): Offset {
                        val x = ((s.timestampMs - tMin).toFloat() / tSpan) * w
                        val y = h - (s.levelPercent.coerceIn(0, 100) / 100f) * (h - strokePx) - strokePx * 0.5f
                        return Offset(x, y)
                    }

                    for (i in 1 until samples.size) {
                        val prev = samples[i - 1]
                        val curr = samples[i]
                        val p1 = toPoint(prev)
                        val p2 = toPoint(curr)
                        val dt = curr.timestampMs - prev.timestampMs

                        if (dt > PowerStatsStore.GAP_THRESHOLD_MS) {
                            drawLine(
                                color = gapColor,
                                start = p1,
                                end = p2,
                                strokeWidth = 1.6.dp.toPx(),
                                pathEffect = dashEffect,
                                cap = StrokeCap.Round
                            )
                        } else {
                            val segColor = if (curr.isCharging) chargeColor else dischargeColor
                            val fillPath = Path().apply {
                                moveTo(p1.x, h)
                                lineTo(p1.x, p1.y)
                                lineTo(p2.x, p2.y)
                                lineTo(p2.x, h)
                                close()
                            }
                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        segColor.copy(alpha = 0.24f),
                                        segColor.copy(alpha = 0.02f)
                                    )
                                )
                            )
                            drawLine(
                                color = segColor,
                                start = p1,
                                end = p2,
                                strokeWidth = strokePx,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                if (samples.size < 2) {
                    Text(
                        text = stringResource(R.string.power_stats_waiting_samples),
                        style = MaterialTheme.typography.bodySmall,
                        color = labelColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }

        // Dynamic X-axis span
        val timeRangeRow = remember(samples) {
            if (samples.size < 2) {
                Triple("--", "--", "--")
            } else {
                val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                val first = samples.first().timestampMs
                val last = samples.last().timestampMs
                val durText = TelemetryRepository.formatDurationHm((last - first).coerceAtLeast(0L))
                Triple(fmt.format(Date(first)), durText, fmt.format(Date(last)))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 36.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(timeRangeRow.first, style = labelStyle, color = labelColor)
            Text(timeRangeRow.second, style = labelStyle, color = labelColor)
            Text(timeRangeRow.third, style = labelStyle, color = labelColor)
        }
    }
}

@Composable
private fun MetricMiniColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SummaryStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.tileSurface)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.tabular(),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AppPowerSceneRow(
    scene: AppPowerScene,
    icon: ImageBitmap?,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    val powerText = if (scene.sampleCount > 0 && scene.avgPowerWatts >= 0.05) {
        String.format(Locale.US, "%.2f W", scene.avgPowerWatts)
    } else {
        "-- W"
    }
    val avgTempText = if (scene.avgTempC > 0.0) {
        String.format(Locale.US, "%.1f°C", scene.avgTempC)
    } else {
        "--°C"
    }
    val maxTempText = if (scene.maxTempC > 0.0) {
        String.format(Locale.US, "Max %.1f°C", scene.maxTempC)
    } else {
        "Max --"
    }

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.cardSurface,
        border = BorderStroke(BorderStrokeWidth, palette.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.badgeBg)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = scene.appLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = scene.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "$powerText · $avgTempText",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = if (scene.predominantlyCharging) palette.accentBattery else palette.primaryText,
                    maxLines = 1
                )
                Text(
                    text = "$maxTempText · ${TelemetryRepository.formatDurationHm(scene.foregroundDurationMs)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPowerDetailSheet(
    scene: AppPowerScene,
    icon: ImageBitmap?,
    onCopyPackage: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (icon != null) {
                    Image(
                        bitmap = icon,
                        contentDescription = null,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(11.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(palette.badgeBg)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(scene.appLabel, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(scene.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            HorizontalDivider(color = palette.borderSubtle)

            KeyValueRow(
                stringResource(R.string.power_stats_avg_power_row),
                if (scene.sampleCount > 0) String.format(Locale.US, "%.2f W", scene.avgPowerWatts) else "N/A",
                monospaced = true
            )
            KeyValueRow(
                stringResource(R.string.power_stats_avg_temp_row),
                if (scene.sampleCount > 0) String.format(Locale.US, "%.1f °C", scene.avgTempC) else "N/A",
                monospaced = true
            )
            KeyValueRow(
                stringResource(R.string.power_stats_max_temp_row),
                if (scene.sampleCount > 0) String.format(Locale.US, "%.1f °C", scene.maxTempC) else "N/A",
                monospaced = true
            )
            KeyValueRow(
                stringResource(R.string.power_stats_fg_duration_row),
                TelemetryRepository.formatDurationHm(scene.foregroundDurationMs),
                monospaced = true
            )
            KeyValueRow(
                stringResource(R.string.power_stats_samples_row),
                scene.sampleCount.toString(),
                monospaced = true
            )

            Spacer(Modifier.height(4.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onCopyPackage, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.power_stats_copy_pkg), maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = onOpenAppInfo,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.power_stats_app_info), maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun loadAppIconCached(
    pm: PackageManager,
    cache: LruCache<String, ImageBitmap>,
    pkg: String
): ImageBitmap? {
    cache.get(pkg)?.let { return it }
    return try {
        val drawable: Drawable = pm.getApplicationIcon(pkg)
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        drawable.setBounds(0, 0, 96, 96)
        drawable.draw(canvas)
        val imageBitmap = bmp.asImageBitmap()
        cache.put(pkg, imageBitmap)
        imageBitmap
    } catch (_: Exception) {
        null
    }
}
