package com.pikoforge.vexel.core.detector

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.pikoforge.vexel.core.TweakPreset
import com.pikoforge.vexel.data.AppProfile
import com.pikoforge.vexel.data.AppProfileStore
import com.pikoforge.vexel.data.OverrideStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Repositori aplikasi terinstal dengan klasifikasi game.
 * Memuat paket secara asinkron di Dispatchers.IO dan mengekspos hasil lewat StateFlow.
 */
class InstalledAppsRepository(
    private val context: Context,
    private val profileStore: AppProfileStore
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var cache: Map<String, AppInfo> = emptyMap()
    private val _appsFlow = MutableStateFlow<List<AppInfo>>(emptyList())
    val appsFlow: StateFlow<List<AppInfo>> = _appsFlow.asStateFlow()

    data class AppInfo(
        val packageName: String,
        val label: String,
        val icon: String?,
        val isSystem: Boolean,
        val isGame: Boolean,
        val overrideStatus: OverrideStatus
    )

    /** Muat semua aplikasi secara asinkron. */
    fun loadApps(callback: ((List<AppInfo>) -> Unit)? = null) {
        scope.launch {
            val apps = withContext(Dispatchers.IO) {
                buildAppList()
            }
            cache = apps.associateBy { it.packageName }
            _appsFlow.value = apps
            callback?.invoke(apps)
        }
    }

    /** Dapatkan profil override untuk paket. */
    fun getOverrideStatus(packageName: String): OverrideStatus {
        return profileStore.loadProfiles()[packageName]?.overrideStatus ?: OverrideStatus.AUTO_DETECTED
    }

    /** Tandai paket sebagai game dengan status USER_ADDED. */
    fun addAsGame(packageName: String) {
        val profile = AppProfile(
            packageName = packageName,
            overrideStatus = OverrideStatus.USER_ADDED,
            preset = TweakPreset.Balanced.name,
            autoTweak = false,
            autoMonitor = true,
            lastUpdatedMillis = System.currentTimeMillis()
        )
        profileStore.saveProfile(profile)
        updateCacheEntry(packageName, OverrideStatus.USER_ADDED, isGame = true)
    }

    /** Tandai paket sebagai bukan game dengan status USER_EXCLUDED. */
    fun excludeAsGame(packageName: String) {
        val profile = AppProfile(
            packageName = packageName,
            overrideStatus = OverrideStatus.USER_EXCLUDED,
            preset = TweakPreset.Balanced.name,
            autoTweak = false,
            autoMonitor = false,
            lastUpdatedMillis = System.currentTimeMillis()
        )
        profileStore.saveProfile(profile)
        updateCacheEntry(packageName, OverrideStatus.USER_EXCLUDED, isGame = false)
    }

    /** Hapus override, kembali ke AUTO_DETECTED. */
    fun removeOverride(packageName: String) {
        profileStore.removeProfile(packageName)
        val existing = cache[packageName]
        if (existing != null) {
            updateCacheEntry(packageName, OverrideStatus.AUTO_DETECTED, isGame = existing.isGame)
        }
    }

    private fun updateCacheEntry(packageName: String, status: OverrideStatus, isGame: Boolean) {
        val current = cache[packageName] ?: AppInfo(
            packageName = packageName,
            label = packageName,
            icon = null,
            isSystem = false,
            isGame = isGame,
            overrideStatus = status
        )
        cache = cache + (packageName to current.copy(overrideStatus = status, isGame = isGame))
        _appsFlow.value = cache.values.sortedBy { it.label }
    }

    fun searchApps(query: String): List<AppInfo> {
        val q = query.lowercase()
        return cache.values.filter {
            it.packageName.lowercase().contains(q) || it.label.lowercase().contains(q)
        }
    }

    fun filterByOverride(status: OverrideStatus): List<AppInfo> {
        return cache.values.filter { it.overrideStatus == status }
    }

    private fun buildAppList(): List<AppInfo> {
        val pm = context.packageManager
        val apps = mutableListOf<AppInfo>()
        val profiles = profileStore.loadProfiles()

        try {
            val installedApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            for (appInfo in installedApps) {
                val pkg = appInfo.packageName
                val label = pm.getApplicationLabel(appInfo).toString()
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

                var isGame = appInfo.category == ApplicationInfo.CATEGORY_GAME
                if (!isGame && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    @Suppress("DEPRECATION")
                    isGame = (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                }

                val overrideStatus = profiles[pkg]?.overrideStatus ?: OverrideStatus.AUTO_DETECTED
                val finalIsGame = when (overrideStatus) {
                    OverrideStatus.USER_EXCLUDED -> false
                    OverrideStatus.USER_ADDED -> true
                    OverrideStatus.AUTO_DETECTED -> isGame
                }

                apps.add(
                    AppInfo(
                        packageName = pkg,
                        label = label,
                        icon = null,
                        isSystem = isSystem,
                        isGame = finalIsGame,
                        overrideStatus = overrideStatus
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to enumerate installed applications", e)
        }

        return apps.sortedBy { it.label }
    }

    fun release() {
        scope.cancel()
    }

    companion object {
        private const val TAG = "InstalledAppsRepo"
    }
}
