package com.pikoforge.vexel.core

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.RemoteException
import android.util.Log
import android.view.Display
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.data.GameSessionTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Orkestrator hemat daya untuk telemetri. Memilih jalur tercepat berdasarkan [AccessLevel].
 * Berhenti otomatis saat ACTION_SCREEN_OFF dan mematikan --timestats saat idle.
 */
class TelemetryCoordinator(
    private val context: Context,
    private val shizukuBridge: ShizukuBridge,
    private val nativeEngine: NativeEngine,
    private val privilegeManager: PrivilegeManager,
    private val gameSessionTracker: GameSessionTracker?,
    private val onTelemetrySample: (FastTelemetrySnapshot) -> Unit = {}
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private var receiverRegistered = false
    private var screenOn = true
    private var gameInForeground = false
    private var isShutdown = false
    private var pollingIntervalMs = DEFAULT_POLLING_INTERVAL_MS

    private val _telemetryFlow = MutableStateFlow<FastTelemetrySnapshot?>(null)
    val telemetryFlow: StateFlow<FastTelemetrySnapshot?> = _telemetryFlow.asStateFlow()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    pausePolling()
                    setTimestatsSafe(false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    resumePolling()
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        try {
            context.registerReceiver(screenReceiver, filter)
            receiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register screen state receiver", e)
        }
    }

    fun start(intervalMillis: Long = DEFAULT_POLLING_INTERVAL_MS) {
        if (isShutdown) return
        pollingIntervalMs = intervalMillis.coerceIn(1000L, 30_000L)
        if (pollingJob?.isActive == true) return
        resumePolling()
    }

    fun pause() {
        pausePolling()
        setTimestatsSafe(false)
    }

    fun stop() {
        isShutdown = true
        pausePolling()
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(screenReceiver)
            } catch (e: IllegalArgumentException) {
                Log.d(TAG, "Screen receiver already unregistered: ${e.message}")
            }
            receiverRegistered = false
        }
        setTimestatsSafe(false)
        scope.cancel()
    }

    fun setGameInForeground(foreground: Boolean) {
        gameInForeground = foreground
        if (!foreground) {
            setTimestatsSafe(false)
        }
        if (screenOn && foreground && !isShutdown) {
            resumePolling()
        }
    }

    fun refreshNow() {
        if (isShutdown) return
        scope.launch {
            val snap = captureSnapshot()
            _telemetryFlow.value = snap
            onTelemetrySample(snap)
        }
    }

    private fun pausePolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun resumePolling() {
        if (!screenOn || isShutdown || pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive && screenOn && !isShutdown) {
                val snapshot = captureSnapshot()
                _telemetryFlow.value = snapshot
                onTelemetrySample(snapshot)
                delay(pollingIntervalMs)
            }
        }
    }

    private fun setTimestatsSafe(enabled: Boolean) {
        try {
            shizukuBridge.getDaemonService()?.setTimestatsEnabled(enabled)
        } catch (e: RemoteException) {
            Log.d(TAG, "setTimestatsEnabled failed: ${e.message}")
        }
    }

    fun captureSnapshot(): FastTelemetrySnapshot {
        val level = privilegeManager.getLevel()
        val displayHz = readDisplayRefreshHz(context)
        val baseSnapshot = when {
            level == AccessLevel.FULL_ACCESS && shizukuBridge.isDaemonBound() -> {
                val raw = try {
                    shizukuBridge.getDaemonService()?.sampleTelemetryJson().orEmpty()
                } catch (e: RemoteException) {
                    Log.w(TAG, "Daemon sampleTelemetryJson failed", e)
                    ""
                }
                if (raw.isNotEmpty() && !raw.startsWith("error=")) {
                    FastTelemetrySnapshot.fromCsv(raw, mode = TelemetryMode.SHIZUKU, level = level)
                } else {
                    FastTelemetrySnapshot.fromAndroidFallback(context, mode = TelemetryMode.READ_ONLY, level = level)
                }
            }
            NativeEngine.isAvailable -> {
                val raw = nativeEngine.nativeSampleFastTelemetry()
                FastTelemetrySnapshot.fromCsv(
                    raw,
                    mode = if (level == AccessLevel.FULL_ACCESS) TelemetryMode.ROOT else TelemetryMode.READ_ONLY,
                    level = level
                )
            }
            else -> FastTelemetrySnapshot.fromAndroidFallback(
                context,
                mode = TelemetryMode.READ_ONLY,
                level = level
            )
        }

        val liveFps = gameSessionTracker?.currentFpsMetrics()
        return baseSnapshot.copy(
            displayRefreshHz = displayHz,
            contentFps = liveFps?.avgFps ?: 0.0,
            low1PercentFps = liveFps?.low1PercentFps ?: 0.0,
            frameTimeMs = liveFps?.frameTimeMs ?: 0.0,
            fpsMethod = if (gameInForeground && liveFps != null) liveFps.fpsMethod else "IDLE"
        )
    }

    fun shutdown() {
        stop()
    }

    companion object {
        const val TAG = "TelemetryCoordinator"
        const val DEFAULT_POLLING_INTERVAL_MS = 2000L

        fun readDisplayRefreshHz(context: Context): Double {
            return try {
                val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
                display?.refreshRate?.toDouble() ?: 0.0
            } catch (e: Exception) {
                Log.w(TAG, "Unable to read display refresh rate", e)
                VexelLogManager.warn(TAG, "Gagal membaca refresh rate layar", e)
                0.0
            }
        }
    }
}

/**
 * Hasil satu sampel telemetri dengan mode akses dan level yang terdeteksi.
 */
data class FastTelemetrySnapshot(
    val timestampMs: Long = 0L,
    val cpuLoadPercent: Double = 0.0,
    val cpuLoadStatus: String = "io_error",
    val cpuClusters: List<CpuClusterSnapshot> = emptyList(),
    val gpuBusyPercent: Double = 0.0,
    val gpuClockMhz: Double = 0.0,
    val gpuSource: String = "none",
    val gpuUtilStatus: String = "io_error",
    val gpuFreqStatus: String = "io_error",
    val batteryPowerMw: Double = 0.0,
    val batteryCapacityPercent: Int = 0,
    val batteryTempTenthsC: Int = 0,
    val batteryStatus: String = "Unknown",
    val thermalZones: List<ThermalZoneSnapshot> = emptyList(),
    val thermalStatus: String = "io_error",
    val memTotalKb: Long = 0L,
    val memAvailableKb: Long = 0L,
    val memUsedKb: Long = 0L,
    val contentFps: Double = 0.0,
    val low1PercentFps: Double = 0.0,
    val frameTimeMs: Double = 0.0,
    val displayRefreshHz: Double = 0.0,
    val mode: TelemetryMode = TelemetryMode.READ_ONLY,
    val accessLevel: String = "READ_ONLY",
    val fpsMethod: String = "IDLE"
) {
    companion object {
        fun fromJson(json: String, mode: TelemetryMode, level: AccessLevel): FastTelemetrySnapshot {
            return fromCsv(json, mode, level)
        }

        fun fromCsv(csv: String, mode: TelemetryMode, level: AccessLevel): FastTelemetrySnapshot {
            val map = mutableMapOf<String, String>()
            for (line in csv.lines()) {
                val eqIdx = line.indexOf('=')
                if (eqIdx > 0) {
                    map[line.substring(0, eqIdx)] = line.substring(eqIdx + 1)
                }
            }

            val clusters = mutableListOf<CpuClusterSnapshot>()
            var clusterIdx = 0
            while (true) {
                val prefix = "cluster_${clusterIdx}_"
                val gov = map["${prefix}governor"] ?: break
                clusters.add(
                    CpuClusterSnapshot(
                        governor = gov,
                        curFreqKhz = map["${prefix}cur_freq_khz"]?.toLongOrNull() ?: 0L,
                        minFreqKhz = map["${prefix}min_freq_khz"]?.toLongOrNull() ?: 0L,
                        maxFreqKhz = map["${prefix}max_freq_khz"]?.toLongOrNull() ?: 0L,
                        cpus = map["${prefix}cpus"]?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList(),
                        availableGovernors = map["${prefix}available_governors"]?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
                    )
                )
                clusterIdx++
            }

            val zones = mutableListOf<ThermalZoneSnapshot>()
            var zoneIdx = 0
            while (true) {
                val prefix = "thermal_${zoneIdx}_"
                val type = map["${prefix}type"] ?: break
                zones.add(
                    ThermalZoneSnapshot(
                        type = type,
                        maxTempMillic = map["${prefix}max_temp_millic"]?.toLongOrNull() ?: 0L,
                        zoneCount = map["${prefix}zone_count"]?.toIntOrNull() ?: 0
                    )
                )
                zoneIdx++
            }

            return FastTelemetrySnapshot(
                timestampMs = map["timestamp_ms"]?.toLongOrNull() ?: 0L,
                cpuLoadPercent = map["cpu_load_total_percent"]?.toDoubleOrNull() ?: 0.0,
                cpuLoadStatus = map["cpu_load_status"] ?: "io_error",
                cpuClusters = clusters,
                gpuBusyPercent = map["gpu_busy_percent"]?.toDoubleOrNull() ?: 0.0,
                gpuClockMhz = map["gpu_clock_mhz"]?.toDoubleOrNull() ?: 0.0,
                gpuSource = map["gpu_source"] ?: "none",
                gpuUtilStatus = map["gpu_util_status"] ?: "io_error",
                gpuFreqStatus = map["gpu_freq_status"] ?: "io_error",
                batteryPowerMw = map["battery_power_mw"]?.toDoubleOrNull() ?: 0.0,
                batteryCapacityPercent = map["battery_capacity_percent"]?.toIntOrNull() ?: 0,
                batteryTempTenthsC = map["battery_temp_tenths_c"]?.toIntOrNull() ?: 0,
                batteryStatus = map["battery_status"] ?: "Unknown",
                thermalZones = zones,
                thermalStatus = map["thermal_status"] ?: "io_error",
                memTotalKb = map["mem_total_kb"]?.toLongOrNull() ?: 0L,
                memAvailableKb = map["mem_available_kb"]?.toLongOrNull() ?: 0L,
                memUsedKb = map["mem_used_kb"]?.toLongOrNull() ?: 0L,
                mode = mode,
                accessLevel = level.name,
                fpsMethod = "IDLE"
            )
        }

        fun fromAndroidFallback(
            context: Context,
            mode: TelemetryMode,
            level: AccessLevel
        ): FastTelemetrySnapshot {
            val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
            val tempTenthsC = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
            val currentUa = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val powerMw = if (voltageMv > 0 && currentUa != Long.MIN_VALUE) {
                (abs(currentUa.toDouble()) / 1_000_000.0) * (voltageMv / 1000.0) * 1000.0
            } else {
                0.0
            }
            val capacity = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                .takeIf { it in 0..100 } ?: 0
            val status = when (batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                BatteryManager.BATTERY_STATUS_FULL -> "Full"
                else -> "Unknown"
            }

            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memInfo)

            return FastTelemetrySnapshot(
                timestampMs = System.currentTimeMillis(),
                cpuLoadPercent = 0.0,
                cpuLoadStatus = "unsupported",
                cpuClusters = emptyList(),
                gpuBusyPercent = 0.0,
                gpuClockMhz = 0.0,
                gpuSource = "none",
                gpuUtilStatus = "unsupported",
                gpuFreqStatus = "unsupported",
                batteryPowerMw = powerMw,
                batteryCapacityPercent = capacity,
                batteryTempTenthsC = tempTenthsC,
                batteryStatus = status,
                thermalZones = emptyList(),
                thermalStatus = "unsupported",
                memTotalKb = memInfo.totalMem / 1024L,
                memAvailableKb = memInfo.availMem / 1024L,
                memUsedKb = (memInfo.totalMem - memInfo.availMem) / 1024L,
                displayRefreshHz = TelemetryCoordinator.readDisplayRefreshHz(context),
                mode = mode,
                accessLevel = level.name,
                fpsMethod = "IDLE"
            )
        }
    }
}

data class CpuClusterSnapshot(
    val governor: String = "",
    val curFreqKhz: Long = 0L,
    val minFreqKhz: Long = 0L,
    val maxFreqKhz: Long = 0L,
    val cpus: List<Int> = emptyList(),
    val availableGovernors: List<String> = emptyList()
)

data class ThermalZoneSnapshot(
    val type: String = "",
    val maxTempMillic: Long = 0L,
    val zoneCount: Int = 0
)

enum class TelemetryMode { SHIZUKU, ROOT, READ_ONLY }
