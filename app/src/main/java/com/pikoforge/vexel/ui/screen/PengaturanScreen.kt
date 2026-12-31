package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.R
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.PrivilegeMode
import com.pikoforge.vexel.data.SettingsStore
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelLoadingDialog
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PengaturanScreen(
    settings: SettingsStore,
    privilegeManager: PrivilegeManager
) {
    val app = VexelApplication.instance
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    val mode by privilegeManager.modeFlow.collectAsState()
    val canWrite by privilegeManager.canWriteFlow.collectAsState()
    val status by privilegeManager.statusFlow.collectAsState()
    val theme by settings.themeModeFlow.collectAsState()
    val autoTweak by settings.autoTweakGameFlow.collectAsState()
    val monitoring by settings.monitoringEnabledFlow.collectAsState()

    var showRootDialog by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val probeFailedText = stringResource(R.string.risk_probe_failed)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .vexelBackdropBlur(showRootDialog || probing)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Pengaturan",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )

        // Mode Kerja
        Text(
            text = "Backend Hak Akses",
            style = MaterialTheme.typography.labelLarge,
            color = palette.primaryText
        )
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Mode Aktif", style = MaterialTheme.typography.titleMedium)
                Surface(shape = CircleShape, color = palette.badgeBg) {
                    Text(
                        text = "${privilegeManager.modeName()} · ${if (canWrite) "Baca-Tulis" else "Baca-Saja"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.badgeFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
            )
            HorizontalDivider(color = palette.borderSubtle)
            SettingsRadioRow(
                title = "Dasar",
                description = "Membaca data yang diizinkan sistem tanpa su atau Shizuku.",
                selected = mode == PrivilegeMode.BASIC,
                onClick = {
                    settings.setPrivilegeMode(PrivilegeMode.BASIC)
                    privilegeManager.refresh()
                    showToast("Mode Dasar aktif")
                }
            )
            HorizontalDivider(color = palette.borderSubtle)
            SettingsRadioRow(
                title = "Shizuku",
                description = "Hanya binder Shizuku, tanpa su.",
                selected = mode == PrivilegeMode.SHIZUKU,
                onClick = {
                    settings.setPrivilegeMode(PrivilegeMode.SHIZUKU)
                    privilegeManager.refresh()
                    app.shizukuBridge.requestPermission()
                    showToast("Mode Shizuku dipilih")
                }
            )
            HorizontalDivider(color = palette.borderSubtle)
            SettingsRadioRow(
                title = "Root",
                description = "Su langsung, verifikasi uid=0 dan izin tulis.",
                selected = mode == PrivilegeMode.ROOT,
                onClick = {
                    error = null
                    showRootDialog = true
                }
            )
        }

        // Tampilan
        Text(
            text = "Tampilan",
            style = MaterialTheme.typography.labelLarge,
            color = palette.primaryText
        )
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            SettingsRadioRow(
                title = "Tema Gelap",
                description = null,
                selected = theme == SettingsStore.ThemeMode.DARK,
                onClick = { settings.setThemeMode(SettingsStore.ThemeMode.DARK) }
            )
            HorizontalDivider(color = palette.borderSubtle)
            SettingsRadioRow(
                title = "Tema Terang",
                description = null,
                selected = theme == SettingsStore.ThemeMode.LIGHT,
                onClick = { settings.setThemeMode(SettingsStore.ThemeMode.LIGHT) }
            )
            HorizontalDivider(color = palette.borderSubtle)
            SettingsRadioRow(
                title = "Ikuti Sistem",
                description = null,
                selected = theme == SettingsStore.ThemeMode.SYSTEM,
                onClick = { settings.setThemeMode(SettingsStore.ThemeMode.SYSTEM) }
            )
        }

        // Deteksi Game
        Text(
            text = "Pemantauan & Otomatisasi",
            style = MaterialTheme.typography.labelLarge,
            color = palette.primaryText
        )
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            SettingsSwitchRow(
                title = "Auto-tweak game aktif",
                description = "Terapkan profil preset otomatis saat game terdeteksi foreground.",
                checked = autoTweak,
                onCheckedChange = { settings.setAutoTweakGameEnabled(it) }
            )
            HorizontalDivider(color = palette.borderSubtle)
            SettingsSwitchRow(
                title = "Deteksi foreground",
                description = "Pantau perpindahan aplikasi game secara adaptif.",
                checked = monitoring,
                onCheckedChange = { enabled ->
                    settings.setMonitoringEnabled(enabled)
                    if (enabled) app.foregroundDetector.start()
                    else app.foregroundDetector.stop()
                }
            )
        }

        // Snapshot & Info
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        settings.clearSnapshot()
                        app.baselineStore.clearSnapshot()
                        showToast("Snapshot tweak dihapus")
                    }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = palette.danger,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hapus Snapshot Tweak", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Bersihkan baseline tersimpan untuk perangkat ini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = palette.borderSubtle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = palette.primaryText,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Vexel oleh PikoForge", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Versi ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(
            modifier = Modifier
                .navigationBarsPadding()
                .height(92.dp)
        )
    }

    RootRiskDialog(
        visible = showRootDialog,
        probing = probing,
        error = error,
        onDismiss = {
            if (!probing) {
                showRootDialog = false
                error = null
            }
        },
        onConfirm = {
            if (probing) return@RootRiskDialog
            probing = true
            error = null
            scope.launch {
                try {
                    val probe = withContext(Dispatchers.IO) {
                        app.rootShell.probeRoot()
                    }
                    if (probe.granted && probe.writable) {
                        settings.setRootRiskAccepted(true)
                        settings.setPrivilegeMode(PrivilegeMode.ROOT)
                        privilegeManager.refresh()
                        showRootDialog = false
                        showToast("Mode Root terverifikasi")
                    } else {
                        error = probeFailedText
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = "$probeFailedText ${e.message.orEmpty()}".trim()
                } finally {
                    probing = false
                }
            }
        }
    )

    if (probing && !showRootDialog) {
        VexelLoadingDialog("Memproses...")
    }
}

@Composable
private fun SettingsRadioRow(
    title: String,
    description: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Aktif",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalVexelPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedTrackColor = palette.track
            )
        )
    }
}
