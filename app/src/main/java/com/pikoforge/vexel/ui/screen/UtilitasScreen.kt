package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.data.GameSessionStore
import com.pikoforge.vexel.data.GameSessionSummary
import com.pikoforge.vexel.data.GameSessionTracker
import com.pikoforge.vexel.data.SessionDelta
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelSquircleIcon
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun UtilitasScreen(
    gameSessionTracker: GameSessionTracker,
    gameSessionStore: GameSessionStore
) {
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    var lastSession by remember { mutableStateOf<Pair<GameSessionSummary, SessionDelta>?>(null) }
    var totalSessions by remember { mutableStateOf(0) }
    var showConfirmClear by remember { mutableStateOf(false) }

    fun reloadSessions() {
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val last = gameSessionTracker.getLastSessionWithDelta()
                    val count = gameSessionStore.loadSessions().size
                    last to count
                }
                lastSession = loaded.first
                totalSessions = loaded.second
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep existing state
            }
        }
    }

    LaunchedEffect(Unit) { reloadSessions() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .vexelBackdropBlur(showConfirmClear)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Utilitas",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )

        // Sesi Game Terakhir
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VexelSquircleIcon(size = 38.dp, gradient = true) {
                    Icon(
                        imageVector = Icons.Rounded.SportsEsports,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text("Sesi Game Terakhir", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "$totalSessions sesi tersimpan",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            val session = lastSession?.first
            if (session == null) {
                Text(
                    text = "Belum ada sesi game tercatat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = session.packageName,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.primaryText
                )
                Text(
                    text = "Durasi ${session.durationSeconds} dtk · FPS ${String.format(Locale.US, "%.1f", session.avgFps)}",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Daya ${String.format(Locale.US, "%.2f", session.avgPowerMw / 1000.0)} W · Puncak ${String.format(Locale.US, "%.1f", session.peakTempC)} °C",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = "Aksi Sesi",
            style = MaterialTheme.typography.labelLarge,
            color = palette.primaryText
        )

        // 2-column compact grid (Menu style, strictly real repo actions)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            UtilityGridTile(
                icon = Icons.Rounded.History,
                label = "Muat Ulang Riwayat",
                onClick = {
                    reloadSessions()
                    showToast("Riwayat sesi diperbarui")
                },
                modifier = Modifier.weight(1f)
            )
            UtilityGridTile(
                icon = Icons.Rounded.DeleteSweep,
                label = "Hapus Riwayat Sesi",
                enabled = totalSessions > 0,
                onClick = { showConfirmClear = true },
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = "Daya Perangkat",
            style = MaterialTheme.typography.labelLarge,
            color = palette.primaryText
        )

        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VexelSquircleIcon(size = 38.dp, gradient = false) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Kontrol Daya & Reboot",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Belum dihubungkan ke perintah daya terverifikasi agar perangkat tetap aman.",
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

    if (showConfirmClear) {
        VexelBlurredDialog(
            onDismissRequest = { showConfirmClear = false },
            title = "Hapus Riwayat Sesi",
            confirmText = "Hapus",
            dismissText = "Batal",
            onDismissButton = { showConfirmClear = false },
            onConfirm = {
                showConfirmClear = false
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            gameSessionStore.clearSessions()
                        }
                        lastSession = null
                        totalSessions = 0
                        showToast("Riwayat sesi dihapus")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        showToast("Gagal menghapus: ${e.message ?: "error"}")
                    }
                }
            }
        ) {
            Text(
                text = "Seluruh ringkasan sesi game tersimpan akan dihapus secara permanen dari perangkat.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun UtilityGridTile(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalVexelPalette.current
    VexelCard(
        modifier = modifier.height(84.dp),
        onClick = if (enabled) onClick else null
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) palette.primaryText else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2
            )
        }
    }
}
