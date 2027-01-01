package com.pikoforge.vexel.ui.screen

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.R
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.profile.GameProfilerConfig
import com.pikoforge.vexel.core.profile.ProfilerConfigStore
import com.pikoforge.vexel.core.telemetry.TelemetryRepository
import com.pikoforge.vexel.data.SettingsStore
import com.pikoforge.vexel.ui.LocalVexelToast
import com.pikoforge.vexel.ui.components.VexelCard
import com.pikoforge.vexel.ui.components.VexelSquircleIcon
import com.pikoforge.vexel.ui.theme.LocalVexelPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LaunchableApp(
    val packageName: String,
    val label: String,
    val isGame: Boolean
)

/**
 * Halaman Utilitas:
 * 1. Optimasi Game (+ Tambah -> sheet Pilih Game dengan queryIntentActivities API 33+, LruCache ikon, pill SearchBar).
 * 2. Profil Tuning Game (simpan atomik ke ProfilerConfigStore, TIDAK menulis /sys/ langsung).
 * 3. Tweak Lanjutan placeholder bersih.
 */
@Composable
fun UtilitasScreen(
    settings: SettingsStore,
    profilerConfigStore: ProfilerConfigStore,
    telemetryRepository: TelemetryRepository
) {
    val context = LocalContext.current
    val palette = LocalVexelPalette.current
    val showToast = LocalVexelToast.current
    val scope = rememberCoroutineScope()

    val gamePackages by settings.optimizedGamesFlow.collectAsState()
    val followSystemText = stringResource(R.string.follow_system)

    var showAppPicker by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }
    var appsLoading by remember { mutableStateOf(false) }
    var appsError by remember { mutableStateOf<String?>(null) }

    var profilerConfig by remember { mutableStateOf(GameProfilerConfig()) }
    var govOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var ioOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showGovPicker by remember { mutableStateOf(false) }
    var showIoPicker by remember { mutableStateOf(false) }

    val iconCache = remember { LruCache<String, ImageBitmap>(96) }

    fun loadLaunchableApps() {
        appsLoading = true
        appsError = null
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.queryIntentActivities(intent, 0)
                    }
                    resolved
                        .mapNotNull { ri ->
                            val ai = ri.activityInfo?.applicationInfo ?: return@mapNotNull null
                            val pkg = ai.packageName
                            if (pkg == context.packageName) return@mapNotNull null
                            val label = try {
                                ri.loadLabel(pm).toString()
                            } catch (_: Exception) {
                                pkg
                            }
                            @Suppress("DEPRECATION")
                            val isGame = ai.category == ApplicationInfo.CATEGORY_GAME ||
                                (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                            LaunchableApp(pkg, label, isGame)
                        }
                        .distinctBy { it.packageName }
                        .sortedBy { it.label.lowercase() }
                }
                apps = loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                VexelLogManager.warn("Utilitas", "Gagal memuat daftar aplikasi launcher", e)
                appsError = e.message ?: "Error"
            } finally {
                appsLoading = false
            }
        }
    }

    fun loadTuningOptions() {
        scope.launch {
            try {
                val (cfg, govs, ios) = withContext(Dispatchers.IO) {
                    Triple(
                        profilerConfigStore.load(),
                        telemetryRepository.sampleAvailableGovernors(),
                        telemetryRepository.sampleAvailableIoSchedulers()
                    )
                }
                profilerConfig = cfg
                govOptions = govs
                ioOptions = ios
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Retain existing options
            }
        }
    }

    LaunchedEffect(Unit) {
        loadLaunchableApps()
        loadTuningOptions()
    }

    val labelMap = remember(apps) { apps.associateBy({ it.packageName }, { it.label }) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.nav_utilitas),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )

        // 1. Optimasi Game
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    VexelSquircleIcon(size = 40.dp, cornerRadius = 12.dp, gradient = true) {
                        Icon(Icons.Rounded.SportsEsports, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.game_optimization_title),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${gamePackages.size} ${stringResource(R.string.games_selected_suffix)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = {
                        VexelLogManager.event("Utilitas", "Membuka pemilih game")
                        showAppPicker = true
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_add), maxLines = 1, softWrap = false)
                }
            }

            Spacer(Modifier.height(12.dp))

            if (gamePackages.isEmpty()) {
                Surface(shape = RoundedCornerShape(12.dp), color = palette.tileSurface, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.empty_games_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    gamePackages.sorted().forEach { pkg ->
                        val icon = remember(pkg) { loadCachedIcon(context.packageManager, iconCache, pkg) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.tileSurface)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (icon != null) {
                                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)))
                            } else {
                                Box(modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(palette.badgeBg))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(labelMap[pkg] ?: pkg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { settings.removeOptimizedGame(pkg) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.action_remove), tint = palette.danger, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }

        // 2. Profil Tuning Game (atomic ProfilerConfigStore, NO direct /sys writes)
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VexelSquircleIcon(size = 40.dp, cornerRadius = 12.dp, gradient = false) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = palette.accentCpu, modifier = Modifier.size(20.dp))
                    }
                    Text(stringResource(R.string.game_tuning_profile), style = MaterialTheme.typography.titleMedium)
                }
                if (govOptions.isEmpty() || ioOptions.isEmpty()) {
                    IconButton(onClick = { loadTuningOptions() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_reload), tint = palette.primaryText, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = palette.borderSubtle)

            SelectorRow(
                title = stringResource(R.string.label_cpu_governor),
                value = profilerConfig.governorCpu ?: followSystemText,
                onClick = { showGovPicker = true }
            )
            HorizontalDivider(color = palette.borderSubtle)
            SelectorRow(
                title = stringResource(R.string.label_io_scheduler),
                value = profilerConfig.ioScheduler ?: followSystemText,
                onClick = { showIoPicker = true }
            )
        }

        // 3. Tweak Lanjutan placeholder
        VexelCard(modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.advanced_tweaks_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.advanced_tweaks_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.navigationBarsPadding().height(108.dp))
    }

    if (showAppPicker) {
        GamePickerBottomSheet(
            apps = apps,
            loading = appsLoading,
            error = appsError,
            selectedPackages = gamePackages,
            iconCache = iconCache,
            onRetry = { loadLaunchableApps() },
            onToggle = { pkg, selected ->
                if (selected) settings.removeOptimizedGame(pkg) else settings.addOptimizedGame(pkg)
            },
            onDismiss = { showAppPicker = false }
        )
    }

    if (showGovPicker) {
        OptionPickerSheet(
            title = stringResource(R.string.label_cpu_governor),
            options = listOf(followSystemText) + govOptions,
            selected = profilerConfig.governorCpu ?: followSystemText,
            onSelect = { pick ->
                showGovPicker = false
                val v = if (pick == followSystemText) null else pick
                scope.launch {
                    profilerConfigStore.saveGovernorCpu(v)
                    profilerConfig = profilerConfig.copy(governorCpu = v, updatedAtMs = System.currentTimeMillis())
                    VexelLogManager.event("Utilitas", "Profil governor CPU disimpan: ${v ?: "SYSTEM"}")
                    showToast("${pick}")
                }
            },
            onDismiss = { showGovPicker = false }
        )
    }

    if (showIoPicker) {
        OptionPickerSheet(
            title = stringResource(R.string.label_io_scheduler),
            options = listOf(followSystemText) + ioOptions,
            selected = profilerConfig.ioScheduler ?: followSystemText,
            onSelect = { pick ->
                showIoPicker = false
                val v = if (pick == followSystemText) null else pick
                scope.launch {
                    profilerConfigStore.saveIoScheduler(v)
                    profilerConfig = profilerConfig.copy(ioScheduler = v, updatedAtMs = System.currentTimeMillis())
                    VexelLogManager.event("Utilitas", "Profil I/O scheduler disimpan: ${v ?: "SYSTEM"}")
                    showToast("${pick}")
                }
            },
            onDismiss = { showIoPicker = false }
        )
    }
}

@Composable
private fun SelectorRow(
    title: String,
    value: String,
    onClick: () -> Unit
) {
    val palette = LocalVexelPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, color = palette.primaryText, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionPickerSheet(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalVexelPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            options.forEach { opt ->
                val isSel = opt == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSel) palette.badgeBg else palette.tileSurface)
                        .clickable { onSelect(opt) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(opt, style = MaterialTheme.typography.bodyMedium, color = if (isSel) palette.badgeFg else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    if (isSel) Text(stringResource(R.string.label_active), style = MaterialTheme.typography.labelSmall, color = palette.badgeFg)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GamePickerBottomSheet(
    apps: List<LaunchableApp>,
    loading: Boolean,
    error: String?,
    selectedPackages: Set<String>,
    iconCache: LruCache<String, ImageBitmap>,
    onRetry: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalVexelPalette.current
    var query by remember { mutableStateOf("") }
    var onlyGames by remember { mutableStateOf(false) }

    val filtered = remember(apps, query, onlyGames) {
        val q = query.trim().lowercase()
        apps.filter { app ->
            val gameOk = !onlyGames || app.isGame
            val qOk = q.isEmpty() || app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q)
            gameOk && qOk
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.cardSurface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.pick_game_title), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close)) }
            }

            // Soft tonal pill SearchBar (no harsh unfocused purple border)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = palette.tileSurface,
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(stringResource(R.string.search_apps_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_clear), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !onlyGames, onClick = { onlyGames = false }, label = { Text(stringResource(R.string.filter_all)) })
                FilterChip(selected = onlyGames, onClick = { onlyGames = true }, label = { Text(stringResource(R.string.filter_game)) })
            }

            when {
                loading -> Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                error != null -> Column(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = palette.danger)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
                filtered.isEmpty() -> Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.empty_apps_list), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.packageName }) { item ->
                        val isSelected = item.packageName in selectedPackages
                        val icon = remember(item.packageName) { loadCachedIcon(context.packageManager, iconCache, item.packageName) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) palette.badgeBg else palette.tileSurface)
                                .clickable { onToggle(item.packageName, isSelected) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (icon != null) {
                                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                            } else {
                                Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(palette.badgeBg))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                text = if (isSelected) stringResource(R.string.label_selected) else stringResource(R.string.action_add),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) palette.badgeFg else palette.primaryText
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun loadCachedIcon(
    pm: PackageManager,
    cache: LruCache<String, ImageBitmap>,
    pkg: String
): ImageBitmap? {
    cache.get(pkg)?.let { return it }
    return try {
        val d: Drawable = pm.getApplicationIcon(pkg)
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, 96, 96)
        d.draw(c)
        val ib = bmp.asImageBitmap()
        cache.put(pkg, ib)
        ib
    } catch (_: Exception) {
        null
    }
}
