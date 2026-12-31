package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.theme.LocalVexelPalette

@Composable
fun RootRiskDialog(
    visible: Boolean,
    probing: Boolean = false,
    error: String? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var accepted by remember(visible) { mutableStateOf(false) }
    val palette = LocalVexelPalette.current

    if (!visible) return

    VexelBlurredDialog(
        onDismissRequest = { if (!probing) onDismiss() },
        title = "Persetujuan Risiko Root",
        confirmText = if (probing) "Memeriksa..." else "Lanjutkan",
        onConfirm = onConfirm,
        confirmEnabled = accepted && !probing,
        dismissText = "Batal",
        onDismissButton = { if (!probing) onDismiss() }
    ) {
        Text(
            text = "Root memberi akses penuh ke sistem. Kesalahan dapat merusak perangkat, menghapus data, atau membuat perangkat tidak bisa boot. Gunakan hanya jika Anda memahami risikonya.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Mode Root memakai su langsung dan tidak akan memakai Shizuku.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.tileSurface,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = !probing) { accepted = !accepted }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Checkbox(
                    checked = accepted,
                    onCheckedChange = if (probing) null else { checked -> accepted = checked },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        checkmarkColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
                Text(
                    text = "Saya menerima risikonya",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        if (probing) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Memeriksa akses uid=0 dan izin tulis...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (error != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.tileSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = error,
                    color = palette.danger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}
