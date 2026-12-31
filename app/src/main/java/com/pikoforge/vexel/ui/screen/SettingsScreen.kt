package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.data.SettingsStore

@Composable
fun SettingsScreen() {
    val app = VexelApplication.instance
    val settings = app.settings

    val currentTheme by settings.themeModeFlow.collectAsState()
    val autoTweakEnabled by settings.autoTweakGameFlow.collectAsState()
    val monitoringEnabled by settings.monitoringEnabledFlow.collectAsState()
    val debounceMs by settings.debounceMillisFlow.collectAsState()
    val graceMs by settings.graceMillisFlow.collectAsState()
    val thermalLimitC by settings.thermalLimitCelsiusFlow.collectAsState()

    var themeMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = "Setelan", style = MaterialTheme.typography.titleLarge)

        // Tema.
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Tema",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                TextButton(
                    onClick = { themeMenuOpen = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = when (currentTheme) {
                            SettingsStore.ThemeMode.SYSTEM -> "Sistem"
                            SettingsStore.ThemeMode.LIGHT -> "Terang"
                            SettingsStore.ThemeMode.DARK -> "Gelap"
                        }
                    )
                }
                DropdownMenu(
                    expanded = themeMenuOpen,
                    onDismissRequest = { themeMenuOpen = false }
                ) {
                    SettingsStore.ThemeMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = when (mode) {
                                        SettingsStore.ThemeMode.SYSTEM -> "Sistem"
                                        SettingsStore.ThemeMode.LIGHT -> "Terang"
                                        SettingsStore.ThemeMode.DARK -> "Gelap"
                                    }
                                )
                            },
                            onClick = {
                                themeMenuOpen = false
                                settings.setThemeMode(mode)
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider()

        // Deteksi game.
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = "Deteksi Game", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Auto-tweak game saat aktif", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = autoTweakEnabled,
                        onCheckedChange = { settings.setAutoTweakGameEnabled(it) }
                    )
                }

                Text(text = "Debounce masuk", style = MaterialTheme.typography.labelMedium)
                Text(text = "$debounceMs ms", style = MaterialTheme.typography.bodyMedium)

                Text(text = "Grace keluar", style = MaterialTheme.typography.labelMedium)
                Text(text = "$graceMs ms", style = MaterialTheme.typography.bodyMedium)

                Text(text = "Batas aman termal", style = MaterialTheme.typography.labelMedium)
                Text(text = "$thermalLimitC C", style = MaterialTheme.typography.bodyMedium)
            }
        }

        HorizontalDivider()

        // Pemantauan.
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = "Pemantauan", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Aktifkan pemantauan foreground game", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = monitoringEnabled,
                        onCheckedChange = { enabled ->
                            settings.setMonitoringEnabled(enabled)
                            if (enabled) app.foregroundDetector.start()
                            else app.foregroundDetector.stop()
                        }
                    )
                }

                Text(
                    text = "Deteksi foreground adaptif tanpa polling berat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider()

        // Versi.
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Versi Aplikasi",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Text(text = BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Button(
            onClick = {
                settings.clearSnapshot()
                app.baselineStore.clearSnapshot()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Hapus Snapshot Tweak")
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Tentang",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Text(
                    text = "Vexel oleh PikoForge: aplikasi telemetri dan optimasi ARM64.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
