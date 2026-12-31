package com.pikoforge.vexel.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.TweakPreset
import com.pikoforge.vexel.core.detector.InstalledAppsRepository
import com.pikoforge.vexel.data.AppProfile
import com.pikoforge.vexel.data.AppProfileStore
import com.pikoforge.vexel.data.OverrideStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GamesScreen(
    repository: InstalledAppsRepository,
    profileStore: AppProfileStore,
    privilegeManager: PrivilegeManager,
    onPermissionRequired: () -> Unit
) {
    val showPermissionBanner = !privilegeManager.isFullAccess() && !privilegeManager.isLiteShizuku()

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf<OverrideStatus?>(null) }
    var showSheet by remember { mutableStateOf(false) }
    var selectedApp by remember { mutableStateOf<InstalledAppsRepository.AppInfo?>(null) }

    val apps by repository.appsFlow.collectAsState()
    val filteredApps = remember(apps, searchQuery, selectedFilter) {
        val q = searchQuery.lowercase()
        apps.filter { appInfo ->
            val matchesQuery = q.isEmpty() ||
                appInfo.packageName.lowercase().contains(q) ||
                appInfo.label.lowercase().contains(q)
            val matchesFilter = selectedFilter == null || appInfo.overrideStatus == selectedFilter
            matchesQuery && matchesFilter
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Game",
            style = MaterialTheme.typography.titleLarge
        )

        if (showPermissionBanner) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Akses deteksi game belum aktif. Berikan akses Root atau Shizuku.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    TextButton(onClick = onPermissionRequired) {
                        Text(text = "Aktifkan Akses")
                    }
                }
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text(text = "Cari aplikasi") },
            leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { selectedFilter = null },
                label = { Text(text = "Semua") }
            )
            FilterChip(
                selected = selectedFilter == OverrideStatus.USER_ADDED,
                onClick = {
                    selectedFilter = if (selectedFilter == OverrideStatus.USER_ADDED) null else OverrideStatus.USER_ADDED
                },
                label = { Text(text = "Ditambahkan") }
            )
            FilterChip(
                selected = selectedFilter == OverrideStatus.USER_EXCLUDED,
                onClick = {
                    selectedFilter = if (selectedFilter == OverrideStatus.USER_EXCLUDED) null else OverrideStatus.USER_EXCLUDED
                },
                label = { Text(text = "Dikeluarkan") }
            )
        }

        if (filteredApps.isEmpty()) {
            Text(
                text = if (searchQuery.isNotEmpty()) "Tidak ditemukan aplikasi yang cocok." else "Belum ada aplikasi terbaca.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 16.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(filteredApps, key = { it.packageName }) { appInfo ->
                    GameAppRow(
                        app = appInfo,
                        onOpenProfile = {
                            selectedApp = appInfo
                            showSheet = true
                        },
                        onRemove = {
                            repository.removeOverride(appInfo.packageName)
                        }
                    )
                }
            }
        }
    }

    val activeApp = selectedApp
    if (showSheet && activeApp != null) {
        ModalBottomSheet(
            onDismissRequest = {
                showSheet = false
                selectedApp = null
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = activeApp.label, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = activeApp.packageName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider()

                Text(text = "Status override", style = MaterialTheme.typography.titleMedium)

                OverrideStatus.entries.forEach { status ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(role = Role.RadioButton) {
                                when (status) {
                                    OverrideStatus.USER_ADDED -> repository.addAsGame(activeApp.packageName)
                                    OverrideStatus.USER_EXCLUDED -> repository.excludeAsGame(activeApp.packageName)
                                    OverrideStatus.AUTO_DETECTED -> repository.removeOverride(activeApp.packageName)
                                }
                                showSheet = false
                                selectedApp = null
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = activeApp.overrideStatus == status,
                            onClick = null
                        )
                        Text(
                            text = when (status) {
                                OverrideStatus.AUTO_DETECTED -> "Deteksi Otomatis"
                                OverrideStatus.USER_ADDED -> "Ditambahkan"
                                OverrideStatus.USER_EXCLUDED -> "Dikeluarkan"
                            },
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }

                HorizontalDivider()

                Text(text = "Preset tweak", style = MaterialTheme.typography.titleMedium)

                TweakPreset.all.forEach { preset ->
                    Button(
                        onClick = {
                            val existing = profileStore.loadProfiles()[activeApp.packageName]
                            profileStore.saveProfile(
                                AppProfile(
                                    packageName = activeApp.packageName,
                                    overrideStatus = existing?.overrideStatus ?: activeApp.overrideStatus,
                                    preset = preset.name,
                                    autoTweak = existing?.autoTweak ?: false,
                                    autoMonitor = existing?.autoMonitor ?: true,
                                    lastUpdatedMillis = System.currentTimeMillis()
                                )
                            )
                            showSheet = false
                            selectedApp = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(text = preset.label)
                    }
                }
            }
        }
    }
}

@Composable
private fun GameAppRow(
    app: InstalledAppsRepository.AppInfo,
    onOpenProfile: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onOpenProfile)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Gamepad,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(text = app.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            when (app.overrideStatus) {
                OverrideStatus.USER_ADDED -> {
                    AssistChip(
                        onClick = onOpenProfile,
                        label = { Text(text = "Ditambahkan") },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
                OverrideStatus.USER_EXCLUDED -> {
                    AssistChip(
                        onClick = onOpenProfile,
                        label = { Text(text = "Dikeluarkan") },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    )
                }
                OverrideStatus.AUTO_DETECTED -> {
                    IconButton(
                        onClick = onOpenProfile,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                    }
                }
            }

            if (app.overrideStatus != OverrideStatus.AUTO_DETECTED) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(imageVector = Icons.Filled.Delete, contentDescription = null)
                }
            }
        }
    }
}
