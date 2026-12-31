package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.core.DeviceSnapshot
import com.pikoforge.vexel.core.NativeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun SystemInfoScreen(nativeEngine: NativeEngine) {
    var snapshot by remember { mutableStateOf<DeviceSnapshot?>(null) }
    var nativeMissing by remember { mutableStateOf(false) }

    LaunchedEffect(nativeEngine) {
        if (NativeEngine.isAvailable) {
            snapshot = withContext(Dispatchers.IO) { nativeEngine.getDeviceSnapshot() }
        } else {
            nativeMissing = true
        }
    }

    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = "Sistem", style = MaterialTheme.typography.titleLarge)

        if (nativeMissing) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(
                    text = "Modul native tidak tersedia.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp)
                )
            }
            return@Column
        }

        val snap = snapshot
        if (snap == null) {
            Text(text = "Memuat informasi sistem…", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Kernel", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                Text(text = snap.kernelRelease, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Memori", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    InfoRow(label = "MemTotal", value = "${snap.memTotalKb / 1024L} MB", modifier = Modifier.weight(1f))
                    InfoRow(label = "MemAvailable", value = "${snap.memAvailableKb / 1024L} MB", modifier = Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    InfoRow(label = "SwapTotal", value = "${snap.swapTotalKb / 1024L} MB", modifier = Modifier.weight(1f))
                    InfoRow(label = "SwapFree", value = "${snap.swapFreeKb / 1024L} MB", modifier = Modifier.weight(1f))
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Beban Sistem", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    InfoRow(label = "1 menit", value = String.format(Locale.US, "%.2f", snap.loadAvg1Min), modifier = Modifier.weight(1f))
                    InfoRow(label = "5 menit", value = String.format(Locale.US, "%.2f", snap.loadAvg5Min), modifier = Modifier.weight(1f))
                    InfoRow(label = "15 menit", value = String.format(Locale.US, "%.2f", snap.loadAvg15Min), modifier = Modifier.weight(1f))
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "GPU", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                if (snap.gpuDetected && snap.gpuDevice.isNotEmpty()) {
                    Text(text = snap.gpuDevice, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        text = "Tidak terdeteksi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Cluster CPU: ${snap.cpuClusters.size}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                snap.cpuClusters.forEach { cluster ->
                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                        Text(text = "CPU ${cluster.cpus.joinToString(",")}", style = MaterialTheme.typography.bodyMedium)
                        Row(modifier = Modifier.fillMaxWidth()) {
                            InfoRow(label = "Governor", value = cluster.governor, modifier = Modifier.weight(1f))
                            InfoRow(label = "Cur", value = "${cluster.curFreqKhz / 1000L} MHz", modifier = Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            InfoRow(label = "Min", value = "${cluster.minFreqKhz / 1000L} MHz", modifier = Modifier.weight(1f))
                            InfoRow(label = "Max", value = "${cluster.maxFreqKhz / 1000L} MHz", modifier = Modifier.weight(1f))
                        }
                        if (cluster.availableGovernors.isNotEmpty()) {
                            Text(
                                text = "Governors: ${cluster.availableGovernors.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Zona Thermal: ${snap.thermalZones.size}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                if (snap.thermalZones.isNotEmpty()) {
                    snap.thermalZones.forEach { zone ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(text = zone.type.ifEmpty { "zone_${zone.id}" }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                text = if (zone.hasTemp) String.format(Locale.US, "%.1f C", zone.tempMillic / 1000.0) else "N/A",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Tidak ada zona thermal terdeteksi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "I/O Scheduler: ${snap.ioSchedulers.size}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                if (snap.ioSchedulers.isNotEmpty()) {
                    snap.ioSchedulers.forEach { io ->
                        Column(modifier = Modifier.padding(bottom = 8.dp)) {
                            Text(text = io.device, style = MaterialTheme.typography.bodyMedium)
                            Row(modifier = Modifier.fillMaxWidth()) {
                                InfoRow(label = "Current", value = io.currentScheduler, modifier = Modifier.weight(1f))
                            }
                            if (io.availableSchedulers.isNotEmpty()) {
                                Text(
                                    text = "Available: ${io.availableSchedulers.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Tidak ada I/O scheduler terdeteksi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    }
}
