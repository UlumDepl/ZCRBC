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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.TweakEngine
import com.pikoforge.vexel.core.TweakPreset
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelLoadingDialog
import com.pikoforge.vexel.ui.components.VexelSquircleIcon
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TweaksScreen(
    tweakEngine: TweakEngine,
    privilegeManager: PrivilegeManager
) {
    val canWrite by privilegeManager.canWriteFlow.collectAsState()
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    var processing by remember { mutableStateOf(false) }
    var lastMessage by remember { mutableStateOf<String?>(null) }
    var lastIsError by remember { mutableStateOf(false) }

    fun executeAction(label: String, action: suspend () -> TweakResult) {
        if (processing || !canWrite) return
        processing = true
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { action() }
                val text = renderResult(res)
                lastMessage = text
                lastIsError = res !is TweakResult.Success
                showToast(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val text = "Gagal $label: ${e.message ?: "error"}"
                lastMessage = text
                lastIsError = true
                showToast(text)
            } finally {
                processing = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .vexelBackdropBlur(processing)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Tweaks",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Preset CPU, governor, dan I/O scheduler berbasis validasi node.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!canWrite) {
            VexelCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VexelSquircleIcon(size = 40.dp, gradient = false) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = palette.warning,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Akses tulis diperlukan",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Aktifkan mode Root atau Shizuku uid=0 di menu Pengaturan untuk menerapkan preset.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Text(
            text = "Profil Performa",
            style = MaterialTheme.typography.labelLarge,
            color = palette.primaryText,
            modifier = Modifier.padding(top = 4.dp)
        )

        TweakPreset.all.forEach { preset ->
            val icon = when (preset) {
                TweakPreset.Performance -> Icons.Rounded.Bolt
                TweakPreset.BatterySaver -> Icons.Rounded.BatterySaver
                else -> Icons.Rounded.Balance
            }
            val desc = when (preset) {
                TweakPreset.Performance -> "Fokus responsivitas frekuensi puncak cluster CPU."
                TweakPreset.BatterySaver -> "Prioritas efisiensi daya dengan frekuensi hemat."
                else -> "Penyesuaian seimbang untuk pemakaian harian."
            }
            TweakActionCard(
                icon = icon,
                title = preset.label,
                subtitle = desc,
                enabled = canWrite && !processing,
                onClick = { executeAction(preset.label) { tweakEngine.applyPreset(preset) } }
            )
        }

        Text(
            text = "Pemulihan",
            style = MaterialTheme.typography.labelLarge,
            color = palette.primaryText,
            modifier = Modifier.padding(top = 4.dp)
        )

        TweakActionCard(
            icon = Icons.Rounded.Restore,
            title = "Pulihkan Default",
            subtitle = "Kembalikan seluruh node sysfs dari snapshot baseline awal.",
            enabled = canWrite && !processing,
            gradient = false,
            onClick = { executeAction("restore") { tweakEngine.restoreDefaults() } }
        )

        if (lastMessage != null) {
            Surface(
                shape = CircleShape,
                color = palette.tileSurface
            ) {
                Text(
                    text = lastMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (lastIsError) palette.danger else palette.success,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        Spacer(
            modifier = Modifier
                .navigationBarsPadding()
                .height(92.dp)
        )
    }

    if (processing) {
        VexelLoadingDialog(message = "Memproses...")
    }
}

@Composable
private fun TweakActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    gradient: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    VexelCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (enabled) onClick else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VexelSquircleIcon(size = 40.dp, cornerRadius = 12.dp, gradient = gradient) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (gradient) MaterialTheme.colorScheme.onPrimary else palette.badgeFg,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun renderResult(result: TweakResult): String = when (result) {
    is TweakResult.Success -> "Berhasil: ${result.message}"
    is TweakResult.Unsupported -> "Tidak didukung: ${result.reason}"
    is TweakResult.PermissionDenied -> "Izin ditolak pada ${result.node}"
    TweakResult.RootUnavailable -> "Root tidak tersedia"
    is TweakResult.InvalidValue -> "Nilai tidak valid pada ${result.node}"
    is TweakResult.IoError -> "Error I/O pada ${result.node}: ${result.message}"
}
