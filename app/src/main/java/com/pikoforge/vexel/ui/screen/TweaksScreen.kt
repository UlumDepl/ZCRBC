package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.core.CpuClusterInfo
import com.pikoforge.vexel.core.IoSchedulerInfo
import com.pikoforge.vexel.core.NativeEngine
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.TweakEngine
import com.pikoforge.vexel.core.TweakPreset
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.ui.theme.VexelSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TweaksScreen(
    nativeEngine: NativeEngine,
    tweakEngine: TweakEngine,
    privilegeManager: PrivilegeManager
) {
    val scope = rememberCoroutineScope()
    val isDark = isSystemInDarkTheme()
    val settings = VexelApplication.instance.settings

    var clusters by remember { mutableStateOf<List<CpuClusterInfo>>(emptyList()) }
    var schedulers by remember { mutableStateOf<List<IoSchedulerInfo>>(emptyList()) }
    var selectedPreset by remember { mutableStateOf(settings.getActivePreset()) }
    var presetMenuOpen by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf("") }
    var resultType by remember { mutableStateOf("") }
    var showConfirmDialog by remember { mutableStateOf(false) }
    var presetToApply by remember { mutableStateOf<TweakPreset?>(null) }

    LaunchedEffect(nativeEngine) {
        if (NativeEngine.isAvailable) {
            val loadedClusters = withContext(Dispatchers.IO) { nativeEngine.getCpuClusters() }
            val loadedSchedulers = withContext(Dispatchers.IO) { nativeEngine.getIoSchedulers() }
            clusters = loadedClusters
            schedulers = loadedSchedulers
        }
    }

    fun showResult(result: TweakResult) {
        when (result) {
            is TweakResult.Success -> {
                resultMessage = "Berhasil: ${result.message}"
                resultType = "success"
            }
            is TweakResult.RootUnavailable -> {
                resultMessage = "Gagal: Akses root tidak tersedia"
                resultType = "error"
            }
            is TweakResult.PermissionDenied -> {
                resultMessage = "Gagal: Izin ditolak pada ${result.node}"
                resultType = "error"
            }
            is TweakResult.Unsupported -> {
                resultMessage = "Tidak didukung: ${result.reason}"
                resultType = "warning"
            }
            is TweakResult.InvalidValue -> {
                resultMessage = "Nilai tidak valid: ${result.reason}"
                resultType = "error"
            }
            is TweakResult.IoError -> {
                resultMessage = "Gagal I/O: ${result.message}"
                resultType = "error"
            }
        }
    }

    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = "Tweak", style = MaterialTheme.typography.titleLarge)

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Preset",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                TextButton(
                    onClick = { presetMenuOpen = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Pilih: ${selectedPreset.label}")
                }
                DropdownMenu(
                    expanded = presetMenuOpen,
                    onDismissRequest = { presetMenuOpen = false }
                ) {
                    TweakPreset.all.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(text = preset.label) },
                            onClick = {
                                presetMenuOpen = false
                                selectedPreset = preset
                                presetToApply = preset
                                showConfirmDialog = true
                            }
                        )
                    }
                }
            }
        }

        if (!privilegeManager.isFullAccess()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(
                    text = "Akses root tidak tersedia. Fitur tweak memerlukan hak akses penuh.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        if (clusters.isNotEmpty()) {
            Text(text = "Governor per Cluster", style = MaterialTheme.typography.titleMedium)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                clusters.forEach { cluster ->
                    ClusterGovernorRow(
                        cluster = cluster,
                        onGovernorChanged = { governor ->
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    tweakEngine.applyGovernor(
                                        "/sys/devices/system/cpu/cpu${cluster.cpus.firstOrNull() ?: 0}/cpufreq/scaling_governor",
                                        governor,
                                        cluster.availableGovernors
                                    )
                                }
                                showResult(result)
                            }
                        }
                    )
                }
            }
        }

        if (schedulers.isNotEmpty()) {
            Text(text = "I/O Scheduler", style = MaterialTheme.typography.titleMedium)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                schedulers.forEach { io ->
                    SchedulerRow(
                        io = io,
                        onSchedulerChanged = { sched ->
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    tweakEngine.applyIoScheduler(io.device, sched, io.availableSchedulers)
                                }
                                showResult(result)
                            }
                        }
                    )
                }
            }
        }

        if (resultMessage.isNotEmpty()) {
            val containerColor = when (resultType) {
                "success" -> if (isDark) VexelSemanticColors.SuccessContainerDark else VexelSemanticColors.SuccessContainerLight
                "error" -> MaterialTheme.colorScheme.errorContainer
                else -> if (isDark) VexelSemanticColors.WarningContainerDark else VexelSemanticColors.WarningContainerLight
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(containerColor = containerColor)
            ) {
                Text(
                    text = resultMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Button(
            onClick = {
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        tweakEngine.restoreDefaults()
                    }
                    showResult(result)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Pulihkan Default")
        }
    }

    val pendingPreset = presetToApply
    if (showConfirmDialog && pendingPreset != null) {
        AlertDialog(
            onDismissRequest = {
                showConfirmDialog = false
                presetToApply = null
            },
            title = { Text(text = "Konfirmasi Preset") },
            text = { Text(text = "Terapkan preset ${pendingPreset.label}? Ini akan mengubah governor dan frekuensi CPU.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmDialog = false
                        presetToApply = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                tweakEngine.applyPreset(pendingPreset)
                            }
                            showResult(result)
                        }
                    }
                ) {
                    Text(text = "Terapkan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showConfirmDialog = false
                        presetToApply = null
                    }
                ) {
                    Text(text = "Batal")
                }
            }
        )
    }
}

@Composable
private fun ClusterGovernorRow(
    cluster: CpuClusterInfo,
    onGovernorChanged: (String) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var selectedGov by remember(cluster.governor) { mutableStateOf(cluster.governor) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "CPU ${cluster.cpus.joinToString(",")}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = { menuOpen = true },
            modifier = Modifier.wrapContentSize()
        ) {
            Text(text = selectedGov)
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false }
        ) {
            cluster.availableGovernors.forEach { gov ->
                DropdownMenuItem(
                    text = { Text(text = gov) },
                    onClick = {
                        menuOpen = false
                        selectedGov = gov
                        onGovernorChanged(gov)
                    }
                )
            }
        }
    }
}

@Composable
private fun SchedulerRow(
    io: IoSchedulerInfo,
    onSchedulerChanged: (String) -> Unit
) {
    var schedulerMenuOpen by remember { mutableStateOf(false) }
    var currentSched by remember(io.currentScheduler) { mutableStateOf(io.currentScheduler) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = io.device,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = { schedulerMenuOpen = true },
            modifier = Modifier.wrapContentSize()
        ) {
            Text(text = currentSched)
        }
        DropdownMenu(
            expanded = schedulerMenuOpen,
            onDismissRequest = { schedulerMenuOpen = false }
        ) {
            io.availableSchedulers.forEach { sched ->
                DropdownMenuItem(
                    text = { Text(text = sched) },
                    onClick = {
                        schedulerMenuOpen = false
                        currentSched = sched
                        onSchedulerChanged(sched)
                    }
                )
            }
        }
    }
}
