package com.pikoforge.vexel.data

import android.content.Context
import com.pikoforge.vexel.core.PrivilegeMode
import com.pikoforge.vexel.core.TweakPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth untuk SharedPreferences("vexel_settings").
 * Terpisah dari cacheDir agar pembersihan cache tidak pernah menghapus preferensi,
 * flag onboarding hak akses, daftar game optimasi, maupun pengaturan log debug.
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    enum class ThemeMode { SYSTEM, LIGHT, DARK }
    enum class LanguageMode(val tag: String) { SYSTEM(""), ID("in"), EN("en") }
    enum class CpuCardDisplayMode { CORE_BARS, WAVEFORM_FREQ }

    private val _themeModeFlow = MutableStateFlow(getThemeMode())
    val themeModeFlow: StateFlow<ThemeMode> = _themeModeFlow.asStateFlow()

    private val _autoTweakGameFlow = MutableStateFlow(isAutoTweakGameEnabled())
    val autoTweakGameFlow: StateFlow<Boolean> = _autoTweakGameFlow.asStateFlow()

    private val _monitoringEnabledFlow = MutableStateFlow(isMonitoringEnabled())
    val monitoringEnabledFlow: StateFlow<Boolean> = _monitoringEnabledFlow.asStateFlow()

    private val _debounceMillisFlow = MutableStateFlow(getDebounceMillis())
    val debounceMillisFlow: StateFlow<Int> = _debounceMillisFlow.asStateFlow()

    private val _graceMillisFlow = MutableStateFlow(getGraceMillis())
    val graceMillisFlow: StateFlow<Int> = _graceMillisFlow.asStateFlow()

    private val _thermalLimitCelsiusFlow = MutableStateFlow(getThermalLimitCelsius())
    val thermalLimitCelsiusFlow: StateFlow<Int> = _thermalLimitCelsiusFlow.asStateFlow()

    private val _privilegeModeFlow = MutableStateFlow(getPrivilegeMode())
    val privilegeModeFlow: StateFlow<PrivilegeMode> = _privilegeModeFlow.asStateFlow()

    private val _rootRiskAcceptedFlow = MutableStateFlow(isRootRiskAccepted())
    val rootRiskAcceptedFlow: StateFlow<Boolean> = _rootRiskAcceptedFlow.asStateFlow()

    private val _onboardingCompleteFlow = MutableStateFlow(isOnboardingComplete())
    val onboardingCompleteFlow: StateFlow<Boolean> = _onboardingCompleteFlow.asStateFlow()

    private val _debugLogEnabledFlow = MutableStateFlow(isDebugLogEnabled())
    val debugLogEnabledFlow: StateFlow<Boolean> = _debugLogEnabledFlow.asStateFlow()

    private val _optimizedGamesFlow = MutableStateFlow(getOptimizedGamePackages())
    val optimizedGamesFlow: StateFlow<Set<String>> = _optimizedGamesFlow.asStateFlow()

    private val _languageModeFlow = MutableStateFlow(getLanguageMode())
    val languageModeFlow: StateFlow<LanguageMode> = _languageModeFlow.asStateFlow()

    private val _cpuCardModeFlow = MutableStateFlow(loadInitialCpuCardMode())
    val cpuCardModeFlow: StateFlow<CpuCardDisplayMode> = _cpuCardModeFlow.asStateFlow()

    private val _powerLoggerBannerDismissedFlow = MutableStateFlow(isPowerLoggerBannerDismissed())
    val powerLoggerBannerDismissedFlow: StateFlow<Boolean> = _powerLoggerBannerDismissedFlow.asStateFlow()

    private val _powerLoggerEnabledFlow = MutableStateFlow(isPowerLoggerEnabled())
    val powerLoggerEnabledFlow: StateFlow<Boolean> = _powerLoggerEnabledFlow.asStateFlow()

    private val _usageAccessPromptDismissedFlow = MutableStateFlow(isUsageAccessPromptDismissed())
    val usageAccessPromptDismissedFlow: StateFlow<Boolean> = _usageAccessPromptDismissedFlow.asStateFlow()

    // --- Language ---
    fun getLanguageMode(): LanguageMode {
        return when (prefs.getString(KEY_LANGUAGE_MODE, "system")) {
            "in", "id" -> LanguageMode.ID
            "en" -> LanguageMode.EN
            else -> LanguageMode.SYSTEM
        }
    }

    fun setLanguageMode(mode: LanguageMode) {
        val value = when (mode) {
            LanguageMode.ID -> "id"
            LanguageMode.EN -> "en"
            LanguageMode.SYSTEM -> "system"
        }
        prefs.edit().putString(KEY_LANGUAGE_MODE, value).apply()
        _languageModeFlow.value = mode
    }

    // --- CPU card display mode (default WAVEFORM_FREQ dengan migrasi sekali jalan) ---
    private fun loadInitialCpuCardMode(): CpuCardDisplayMode {
        if (!prefs.getBoolean(KEY_CPU_MODE_V2_MIGRATED, false)) {
            if (!prefs.getBoolean(KEY_CPU_MODE_EXPLICIT, false)) {
                prefs.edit()
                    .putString(KEY_CPU_CARD_MODE, "waveform_freq")
                    .putBoolean(KEY_CPU_MODE_V2_MIGRATED, true)
                    .apply()
            } else {
                prefs.edit().putBoolean(KEY_CPU_MODE_V2_MIGRATED, true).apply()
            }
        }
        return getCpuCardDisplayMode()
    }

    fun getCpuCardDisplayMode(): CpuCardDisplayMode {
        return when (prefs.getString(KEY_CPU_CARD_MODE, "waveform_freq")) {
            "core_bars" -> CpuCardDisplayMode.CORE_BARS
            else -> CpuCardDisplayMode.WAVEFORM_FREQ
        }
    }

    fun setCpuCardDisplayMode(mode: CpuCardDisplayMode) {
        val value = when (mode) {
            CpuCardDisplayMode.WAVEFORM_FREQ -> "waveform_freq"
            CpuCardDisplayMode.CORE_BARS -> "core_bars"
        }
        prefs.edit()
            .putString(KEY_CPU_CARD_MODE, value)
            .putBoolean(KEY_CPU_MODE_EXPLICIT, true)
            .putBoolean(KEY_CPU_MODE_V2_MIGRATED, true)
            .apply()
        _cpuCardModeFlow.value = mode
    }

    // --- Theme ---
    fun getThemeMode(): ThemeMode {
        return when (prefs.getString(KEY_THEME_MODE, "system")) {
            "light" -> ThemeMode.LIGHT
            "dark" -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        val value = when (mode) {
            ThemeMode.LIGHT -> "light"
            ThemeMode.DARK -> "dark"
            ThemeMode.SYSTEM -> "system"
        }
        prefs.edit().putString(KEY_THEME_MODE, value).apply()
        _themeModeFlow.value = mode
    }

    // --- Permission onboarding (sekali saat install pertama) ---
    fun isOnboardingComplete(): Boolean =
        prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false)

    fun hasCompletedPermissionOnboarding(): Boolean = isOnboardingComplete()

    fun setOnboardingComplete(complete: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, complete).apply()
        _onboardingCompleteFlow.value = complete
    }

    // --- Privilege mode (kompatibilitas backend internal) ---
    fun getPrivilegeMode(): PrivilegeMode {
        return when (prefs.getString(KEY_PRIVILEGE_MODE, "basic")) {
            "shizuku" -> PrivilegeMode.SHIZUKU
            "root" -> PrivilegeMode.ROOT
            else -> PrivilegeMode.BASIC
        }
    }

    fun setPrivilegeMode(mode: PrivilegeMode) {
        prefs.edit().putString(KEY_PRIVILEGE_MODE, mode.wireValue).apply()
        _privilegeModeFlow.value = mode
    }

    fun isRootRiskAccepted(): Boolean = prefs.getBoolean(KEY_ROOT_RISK_ACCEPTED, false)

    fun setRootRiskAccepted(accepted: Boolean) {
        prefs.edit().putBoolean(KEY_ROOT_RISK_ACCEPTED, accepted).apply()
        _rootRiskAcceptedFlow.value = accepted
    }

    // --- Debug log ---
    fun isDebugLogEnabled(): Boolean = prefs.getBoolean(KEY_DEBUG_LOG_ENABLED, false)

    fun setDebugLogEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEBUG_LOG_ENABLED, enabled).apply()
        _debugLogEnabledFlow.value = enabled
    }

    // --- Optimized game packages ---
    fun getOptimizedGamePackages(): Set<String> {
        return prefs.getStringSet(KEY_OPTIMIZED_GAMES, emptySet())?.toSet() ?: emptySet()
    }

    fun addOptimizedGame(packageName: String) {
        if (packageName.isBlank()) return
        val updated = getOptimizedGamePackages() + packageName
        prefs.edit().putStringSet(KEY_OPTIMIZED_GAMES, updated).apply()
        _optimizedGamesFlow.value = updated
    }

    fun removeOptimizedGame(packageName: String) {
        val updated = getOptimizedGamePackages() - packageName
        prefs.edit().putStringSet(KEY_OPTIMIZED_GAMES, updated).apply()
        _optimizedGamesFlow.value = updated
    }

    // --- Polling interval ---
    fun getPollingInterval(): Int = prefs.getInt(KEY_POLLING_INTERVAL, 1)

    fun setPollingInterval(seconds: Int) {
        prefs.edit().putInt(KEY_POLLING_INTERVAL, seconds.coerceIn(1, 30)).apply()
    }

    // --- Active preset ---
    fun getActivePreset(): TweakPreset {
        return TweakPreset.fromString(prefs.getString(KEY_ACTIVE_PRESET, "balanced").orEmpty())
    }

    fun setActivePreset(preset: TweakPreset) {
        prefs.edit().putString(KEY_ACTIVE_PRESET, preset.name).apply()
    }

    // --- Snapshot ---
    fun isSnapshotSaved(): Boolean = prefs.getBoolean(KEY_SNAPSHOT_SAVED, false)

    fun setSnapshotSaved(saved: Boolean) {
        prefs.edit().putBoolean(KEY_SNAPSHOT_SAVED, saved).apply()
    }

    fun getSnapshotData(): String? = prefs.getString(KEY_SNAPSHOT_DATA, null)

    fun setSnapshotData(data: String) {
        prefs.edit().putString(KEY_SNAPSHOT_DATA, data).apply()
    }

    fun clearSnapshot() {
        prefs.edit()
            .remove(KEY_SNAPSHOT_SAVED)
            .remove(KEY_SNAPSHOT_DATA)
            .apply()
    }

    // --- Deteksi game ---
    fun getDebounceMillis(): Int = prefs.getInt(KEY_DEBOUNCE_MILLIS, 300)

    fun setDebounceMillis(millis: Int) {
        val clamped = millis.coerceIn(100, 5000)
        prefs.edit().putInt(KEY_DEBOUNCE_MILLIS, clamped).apply()
        _debounceMillisFlow.value = clamped
    }

    fun getGraceMillis(): Int = prefs.getInt(KEY_GRACE_MILLIS, 2000)

    fun setGraceMillis(millis: Int) {
        val clamped = millis.coerceIn(500, 10_000)
        prefs.edit().putInt(KEY_GRACE_MILLIS, clamped).apply()
        _graceMillisFlow.value = clamped
    }

    fun getThermalLimitCelsius(): Int = prefs.getInt(KEY_THERMAL_LIMIT_C, 75)

    fun setThermalLimitCelsius(celsius: Int) {
        val clamped = celsius.coerceIn(60, 100)
        prefs.edit().putInt(KEY_THERMAL_LIMIT_C, clamped).apply()
        _thermalLimitCelsiusFlow.value = clamped
    }

    fun isAutoTweakGameEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_TWEAK_GAME, false)

    fun setAutoTweakGameEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_TWEAK_GAME, enabled).apply()
        _autoTweakGameFlow.value = enabled
    }

    fun isMonitoringEnabled(): Boolean = prefs.getBoolean(KEY_MONITORING_ENABLED, false)

    fun setMonitoringEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MONITORING_ENABLED, enabled).apply()
        _monitoringEnabledFlow.value = enabled
    }

    // --- One-time Power Logger banner & persistent logger toggle ---
    fun isPowerLoggerBannerDismissed(): Boolean =
        prefs.getBoolean(KEY_POWER_LOGGER_BANNER_DISMISSED, false)

    fun setPowerLoggerBannerDismissed(dismissed: Boolean) {
        prefs.edit().putBoolean(KEY_POWER_LOGGER_BANNER_DISMISSED, dismissed).apply()
        _powerLoggerBannerDismissedFlow.value = dismissed
    }

    fun isPowerLoggerEnabled(): Boolean =
        prefs.getBoolean(KEY_POWER_LOGGER_ENABLED, false)

    fun setPowerLoggerEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_POWER_LOGGER_ENABLED, enabled).apply()
        _powerLoggerEnabledFlow.value = enabled
    }

    // --- One-time Usage Access prompt dismissal ---
    fun isUsageAccessPromptDismissed(): Boolean =
        prefs.getBoolean(KEY_USAGE_ACCESS_PROMPT_DISMISSED, false)

    fun setUsageAccessPromptDismissed(dismissed: Boolean) {
        prefs.edit().putBoolean(KEY_USAGE_ACCESS_PROMPT_DISMISSED, dismissed).apply()
        _usageAccessPromptDismissedFlow.value = dismissed
    }

    companion object {
        const val PREFS_NAME = "vexel_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_POLLING_INTERVAL = "polling_interval_seconds"
        private const val KEY_ACTIVE_PRESET = "active_preset"
        private const val KEY_SNAPSHOT_SAVED = "snapshot_saved"
        private const val KEY_SNAPSHOT_DATA = "snapshot_data"
        private const val KEY_DEBOUNCE_MILLIS = "debounce_millis"
        private const val KEY_GRACE_MILLIS = "grace_millis"
        private const val KEY_THERMAL_LIMIT_C = "thermal_limit_celsius"
        private const val KEY_AUTO_TWEAK_GAME = "auto_tweak_game"
        private const val KEY_PRIVILEGE_MODE = "privilege_mode"
        private const val KEY_ROOT_RISK_ACCEPTED = "root_risk_accepted"
        private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
        private const val KEY_MONITORING_ENABLED = "monitoring_enabled"
        private const val KEY_DEBUG_LOG_ENABLED = "debug_log_enabled"
        private const val KEY_OPTIMIZED_GAMES = "optimized_game_packages"
        private const val KEY_LANGUAGE_MODE = "language_mode"
        private const val KEY_CPU_CARD_MODE = "cpu_card_mode"
        private const val KEY_CPU_MODE_V2_MIGRATED = "cpu_mode_default_v2_migrated"
        private const val KEY_CPU_MODE_EXPLICIT = "cpu_card_mode_user_explicit"
        private const val KEY_POWER_LOGGER_BANNER_DISMISSED = "power_logger_banner_dismissed"
        private const val KEY_POWER_LOGGER_ENABLED = "power_logger_enabled"
        private const val KEY_USAGE_ACCESS_PROMPT_DISMISSED = "usage_access_prompt_dismissed"
    }
}
