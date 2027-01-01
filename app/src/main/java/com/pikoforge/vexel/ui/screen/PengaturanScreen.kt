package com.pikoforge.vexel.ui.screen

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.South
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.core.content.FileProvider
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.logging.LogFilter
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.data.SettingsStore
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.VexelBlurredDialog
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelSquircleIcon
import com.pikoforge.vexel.ui.components.vexelBackdropBlur
import com.pikoforge.vexel.ui.theme.BorderStrokeWidth
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import com.pikoforge.vexel.ui.theme.monoTabular
import com.pikoforge.vexel.ui.theme.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Halaman Pengaturan final (tanpa toggle tema & tanpa tombol Hak Akses):
 * 1. Bersihkan Cache
 * 2. Bahasa (Dropdown kompak membulat: Ikuti Sistem / Indonesia / English)
 * 3. Log Debug dan Laporan Crash (VexelLogManager: sheet filter, SelectionContainer, jump-to-latest, Salin, Ekspor, Hapus)
 * 4. Tentang Pengembang
 */
@Composable
fun PengaturanScreen(
    settings: SettingsStore,
    onLanguageSelected: (SettingsStore.LanguageMode) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    val debugLogEnabled by settings.debugLogEnabledFlow.collectAsState()
    val currentLanguage by settings.languageModeFlow.collectAsState()
    val logStats by VexelLogManager.statsFlow.collectAsState()

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var langMenuOpen by remember { mutableStateOf(false) }
    var showLogSheet by remember { mutableStateOf(false) }
    var logFilter by remember { mutableStateOf(LogFilter.ALL) }
    var logPreviewText by remember { mutableStateOf("") }
    var showConfirmClearCache by remember { mutableStateOf(false) }
    var showConfirmClearLogs by remember { mutableStateOf(false) }

    val cacheClearedMsg = stringResource(R.string.cache_cleared_toast)
    val logCopiedMsg = stringResource(R.string.log_copied_toast)
    val logClearedMsg = stringResource(R.string.log_cleared_toast)
    val noExportAppMsg = stringResource(R.string.no_export_app)

    fun refreshCacheSize() {
        scope.launch {
            try {
                val cBytes = withContext(Dispatchers.IO) {
                    dirSize(context.cacheDir) + dirSize(context.codeCacheDir)
                }
                cacheBytes = cBytes
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep last size
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshCacheSize()
        VexelLogManager.refreshStatsAsync()
    }

    LaunchedEffect(showLogSheet, logFilter) {
        if (showLogSheet) {
            logPreviewText = withContext(Dispatchers.IO) {
                VexelLogManager.readLogs(logFilter)
            }
        }
    }

    val blurActive = showConfirmClearCache || showConfirmClearLogs
    val hasAnyLogs = logStats.totalFileCount > 0 || logStats.totalBytes > 0L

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

        // 2. Bahasa (Dropdown kompak membulat)
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VexelSquircleIcon(size = 40.dp, cornerRadius = 12.dp, gradient = false) {
                    Icon(Icons.Rounded.Language, contentDescription = null, tint = palette.primaryText, modifier = Modifier.size(20.dp))
                }
                Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            val currentLangLabel = when (currentLanguage) {
                SettingsStore.LanguageMode.SYSTEM -> stringResource(R.string.follow_system)
                SettingsStore.LanguageMode.ID -> stringResource(R.string.lang_id)
                SettingsStore.LanguageMode.EN -> stringResource(R.string.lang_en)
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.tileSurface,
                    border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { langMenuOpen = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = currentLangLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = langMenuOpen,
                    onDismissRequest = { langMenuOpen = false },
                    containerColor = palette.cardSurface
                ) {
                    val items = listOf(
                        SettingsStore.LanguageMode.SYSTEM to stringResource(R.string.follow_system),
                        SettingsStore.LanguageMode.ID to stringResource(R.string.lang_id),
                        SettingsStore.LanguageMode.EN to stringResource(R.string.lang_en)
                    )
                    items.forEach { (mode, label) ->
                        val selected = currentLanguage == mode
                        DropdownMenuItem(
                            modifier = Modifier.heightIn(min = 48.dp),
                            text = {
                                Text(
                                    text = label,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) palette.primaryText else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            trailingIcon = {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = palette.primaryText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onClick = {
                                langMenuOpen = false
                                if (!selected) onLanguageSelected(mode)
                            }
                        )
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
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.debug_log_title), style = MaterialTheme.typography.titleMedium)
                    val crashPart = stringResource(R.string.crash_count_label, logStats.crashCount)
                    val statsText = if (hasAnyLogs) {
                        "$crashPart · ${formatBytes(logStats.totalBytes)}"
                    } else {
                        stringResource(R.string.no_logs_saved)
                    }
                    Text(
                        text = statsText,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    logStats.lastCrashTimestampMs?.let { ts ->
                        val dateText = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(ts))
                        Text(
                            text = stringResource(R.string.last_crash_label, dateText),
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = palette.warning
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = palette.borderSubtle)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.enable_debug_log), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = debugLogEnabled,
                    onCheckedChange = {
                        settings.setDebugLogEnabled(it)
                        VexelLogManager.event("Settings", "Log debug enabled=$it")
                    },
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
                    onClick = { showLogSheet = true },
                    enabled = hasAnyLogs,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.view_log), maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            try {
                                val text = withContext(Dispatchers.IO) { VexelLogManager.buildClipboardText() }
                                if (text.isNotBlank()) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Vexel Log", text))
                                    showToast(logCopiedMsg)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                VexelLogManager.warn("Settings", "Salin log gagal", e)
                            }
                        }
                    },
                    enabled = hasAnyLogs,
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
                                val file = withContext(Dispatchers.IO) { VexelLogManager.createExportFile() } ?: return@launch
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Vexel Log"))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: ActivityNotFoundException) {
                                showToast(noExportAppMsg)
                            } catch (e: Exception) {
                                VexelLogManager.warn("Settings", "Ekspor log gagal", e)
                                showToast(noExportAppMsg)
                            }
                        }
                    },
                    enabled = hasAnyLogs,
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
                    enabled = hasAnyLogs,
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
                    VexelLogManager.event("Settings", "Cache aplikasi dibersihkan")
                    refreshCacheSize()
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
                    withContext(Dispatchers.IO) { VexelLogManager.clearAllLogs() }
                    showToast(logClearedMsg)
                }
            }
        ) {
            Text(stringResource(R.string.delete_log_confirm), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (showLogSheet) {
        LogViewerBottomSheet(
            filter = logFilter,
            logText = logPreviewText,
            onFilterChange = { logFilter = it },
            onDismiss = { showLogSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogViewerBottomSheet(
    filter: LogFilter,
    logText: String,
    onFilterChange: (LogFilter) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.debug_log_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = filter == LogFilter.ALL,
                        onClick = { onFilterChange(LogFilter.ALL) },
                        label = { Text(stringResource(R.string.log_filter_all)) }
                    )
                    FilterChip(
                        selected = filter == LogFilter.CRASH,
                        onClick = { onFilterChange(LogFilter.CRASH) },
                        label = { Text(stringResource(R.string.log_filter_crash)) }
                    )
                    FilterChip(
                        selected = filter == LogFilter.RUNTIME,
                        onClick = { onFilterChange(LogFilter.RUNTIME) },
                        label = { Text(stringResource(R.string.log_filter_runtime)) }
                    )
                }
                if (logText.isNotBlank()) {
                    TextButton(
                        onClick = {
                            scope.launch { vScroll.animateScrollTo(vScroll.maxValue) }
                        }
                    ) {
                        Icon(Icons.Rounded.South, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.jump_to_latest), maxLines = 1, softWrap = false)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.tileSurface,
                border = BorderStroke(BorderStrokeWidth, palette.borderSubtle),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (logText.isBlank()) {
                    Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.log_empty_filter),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    SelectionContainer {
                        Text(
                            text = logText,
                            style = MaterialTheme.typography.labelSmall.monoTabular(),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(vScroll)
                                .horizontalScroll(hScroll)
                                .padding(12.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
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
    dir.listFiles()?.forEach { child ->
        try {
            child.deleteRecursively()
        } catch (_: Exception) {
            // Skip locked cache child
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000L -> String.format(Locale.US, "%.2f MB", bytes / 1_000_000.0)
    bytes >= 1_000L -> String.format(Locale.US, "%.1f KB", bytes / 1_000.0)
    else -> "$bytes B"
}
