package com.pikoforge.vexel.ui.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.logging.CrashLogManager
import com.pikoforge.vexel.data.SettingsStore
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelSquircleIcon
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.monoTabular
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Halaman Pengaturan final (tanpa toggle tema & tanpa tombol Hak Akses):
 * 1. Bersihkan Cache (aman, tidak menyentuh preferensi, daftar game, profiles/game/, atau log crash)
 * 2. Bahasa (Sistem / Indonesia / English)
 * 3. Log Debug dan Laporan Crash (Lihat / Salin / Ekspor .txt / Hapus)
 * 4. Tentang Pengembang
 */
@Composable
fun PengaturanScreen(
    settings: SettingsStore,
    crashLogManager: CrashLogManager,
    onLanguageSelected: (SettingsStore.LanguageMode) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    val debugLogEnabled by settings.debugLogEnabledFlow.collectAsState()
    val currentLanguage by settings.languageModeFlow.collectAsState()

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var logCount by remember { mutableStateOf(0) }
    var logBytes by remember { mutableLongStateOf(0L) }
    var logPreviewText by remember { mutableStateOf<String?>(null) }
    var showConfirmClearCache by remember { mutableStateOf(false) }
    var showConfirmClearLogs by remember { mutableStateOf(false) }

    val cacheClearedMsg = stringResource(R.string.cache_cleared_toast)
    val logCopiedMsg = stringResource(R.string.log_copied_toast)
    val logClearedMsg = stringResource(R.string.log_cleared_toast)

    fun refreshSizes() {
        scope.launch {
            try {
                val stats = withContext(Dispatchers.IO) {
                    val cBytes = dirSize(context.cacheDir) + dirSize(context.codeCacheDir)
                    val lFiles = crashLogManager.listLogFiles()
                    Triple(cBytes, lFiles.size, crashLogManager.totalLogBytes())
                }
                cacheBytes = stats.first
                logCount = stats.second
                logBytes = stats.third
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep last size
            }
        }
    }

    LaunchedEffect(Unit) { refreshSizes() }

    val blurActive = logPreviewText != null || showConfirmClearCache || showConfirmClearLogs

    Column(
        modifier = Modifier
            .fillMaxSize()
            .vexelBackdropBlur(blurActive)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.nav_pengaturan),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )

        // 1. Bersihkan Cache
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VexelSquircleIcon(size = 40.dp, cornerRadius = 12.dp, gradient = false) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = palette.accentStorage, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.clear_cache_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${stringResource(R.string.cache_size_label)}: ${formatBytes(cacheBytes)}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.clear_cache_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { showConfirmClearCache = true },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.clear_cache_title))
            }
        }

        // 2. Bahasa / Language (3-segment single row)
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VexelSquircleIcon(size = 40.dp, cornerRadius = 12.dp, gradient = false) {
                    Icon(Icons.Rounded.Language, contentDescription = null, tint = palette.primaryText, modifier = Modifier.size(20.dp))
                }
                Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            Surface(shape = CircleShape, color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val items = listOf(
                        SettingsStore.LanguageMode.SYSTEM to stringResource(R.string.lang_system),
                        SettingsStore.LanguageMode.ID to stringResource(R.string.lang_id),
                        SettingsStore.LanguageMode.EN to stringResource(R.string.lang_en)
                    )
                    items.forEach { (mode, label) ->
                        val selected = currentLanguage == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .clip(CircleShape)
                                .background(if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable {
                                    if (!selected) onLanguageSelected(mode)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // 3. Log Debug dan Laporan Crash
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VexelSquircleIcon(size = 40.dp, cornerRadius = 12.dp, gradient = false) {
                    Icon(Icons.Rounded.BugReport, contentDescription = null, tint = palette.primaryText, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.debug_log_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (logCount > 0) "$logCount · ${formatBytes(logBytes)}" else stringResource(R.string.no_logs_saved),
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = palette.borderSubtle)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.enable_debug_log), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = debugLogEnabled,
                    onCheckedChange = { settings.setDebugLogEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedTrackColor = palette.track
                    )
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val text = withContext(Dispatchers.IO) { crashLogManager.readCombinedLogs() }
                            if (text.isNotBlank()) logPreviewText = text
                        }
                    },
                    enabled = logCount > 0,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.view_log), maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val text = withContext(Dispatchers.IO) { crashLogManager.readCombinedLogs() }
                            if (text.isNotBlank()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Vexel Log", text))
                                showToast(logCopiedMsg)
                            }
                        }
                    },
                    enabled = logCount > 0,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.copy_log), maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) { crashLogManager.createExportFile() } ?: return@launch
                                val uri = crashLogManager.createShareUri(file)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Vexel Log"))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                showToast("Error")
                            }
                        }
                    },
                    enabled = logCount > 0,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.export_log), maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { showConfirmClearLogs = true },
                    enabled = logCount > 0,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = palette.danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.delete_log), maxLines = 1, softWrap = false)
                }
            }
        }

        // 4. Tentang Pengembang
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Image(painter = painterResource(R.drawable.ic_vexel_logo_transparent), contentDescription = "Vexel", modifier = Modifier.size(52.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.developed_by), style = MaterialTheme.typography.bodyMedium, color = palette.primaryText)
                    Text(
                        text = "${BuildConfig.VERSION_NAME} · Build ${BuildConfig.VERSION_CODE}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.navigationBarsPadding().height(108.dp))
    }

    if (showConfirmClearCache) {
        VexelBlurredDialog(
            onDismissRequest = { showConfirmClearCache = false },
            title = stringResource(R.string.clear_cache_title),
            confirmText = stringResource(R.string.action_clear),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showConfirmClearCache = false },
            onConfirm = {
                showConfirmClearCache = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        clearDirContents(context.cacheDir)
                        clearDirContents(context.codeCacheDir)
                    }
                    refreshSizes()
                    showToast(cacheClearedMsg)
                }
            }
        ) {
            Text(stringResource(R.string.clear_cache_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (showConfirmClearLogs) {
        VexelBlurredDialog(
            onDismissRequest = { showConfirmClearLogs = false },
            title = stringResource(R.string.delete_log),
            confirmText = stringResource(R.string.action_clear),
            dismissText = stringResource(R.string.cancel),
            onDismissButton = { showConfirmClearLogs = false },
            onConfirm = {
                showConfirmClearLogs = false
                scope.launch {
                    withContext(Dispatchers.IO) { crashLogManager.clearLogs() }
                    refreshSizes()
                    showToast(logClearedMsg)
                }
            }
        ) {
            Text(stringResource(R.string.delete_log_confirm), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    val preview = logPreviewText
    if (preview != null) {
        VexelBlurredDialog(
            onDismissRequest = { logPreviewText = null },
            title = stringResource(R.string.view_log),
            confirmText = stringResource(R.string.action_close),
            onConfirm = { logPreviewText = null }
        ) {
            Surface(shape = RoundedCornerShape(12.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth().height(260.dp)) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.labelSmall.monoTabular(),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp)
                )
            }
        }
    }
}

private fun dirSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.listFiles()?.forEach { child -> total += if (child.isDirectory) dirSize(child) else child.length() }
    return total
}

private fun clearDirContents(dir: File?) {
    if (dir == null || !dir.exists()) return
    dir.listFiles()?.forEach { child -> runCatching { child.deleteRecursively() } }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000L -> String.format(Locale.US, "%.2f MB", bytes / 1_000_000.0)
    bytes >= 1_000L -> String.format(Locale.US, "%.1f KB", bytes / 1_000.0)
    else -> "$bytes B"
}
