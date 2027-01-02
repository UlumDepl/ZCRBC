package com.pikoforge.vexel.core.power

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.capability.CapabilityLevel
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.capability.WorkingMode
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.telemetry.BatterySnapshot
import com.pikoforge.vexel.service.PowerStatsService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs

enum class PowerFilter {
    ALL, DISCHARGING, CHARGING
}

enum class PowerSort {
    POWER, TEMPERATURE, DURATION
}

data class PowerSample(
    val timestampMs: Long,
    val levelPercent: Int,
    val temperatureC: Double,
    val voltageV: Double,
    val powerWatts: Double,
    val isCharging: Boolean,
    val whRemaining: Double?,
    val foregroundPackage: String?
)

data class AppPowerScene(
    val packageName: String,
    val appLabel: String,
    val avgPowerWatts: Double,
    val avgTempC: Double,
    val maxTempC: Double,
    val foregroundDurationMs: Long,
    val sampleCount: Int,
    val predominantlyCharging: Boolean
)

data class PowerStatsSummary(
    val samples: List<PowerSample> = emptyList(),
    val latestLevel: Int = 0,
    val latestTempC: Double = 0.0,
    val latestVoltageV: Double = 0.0,
    val latestStatusLabel: String = "Standby",
    val latestWhRemaining: Double? = null,
    val avgPowerWatts: Double? = null,
    val usedDurationMs: Long = 0L,
    val estimatedRemainingMinutes: Int? = null,
    val hasUsagePermission: Boolean = false,
    val appScenes: List<AppPowerScene> = emptyList()
)

/**
 * Penyimpanan statistik daya lokal atomik (`filesDir/power_stats/session.jsonl`)
 * terisolasi oleh Mutex, batas 1200 titik, throttle tulis 20s / delta >= 1%,
 * serta atribusi aplikasi foreground berbasis UsageStatsManager nyata.
 */
class PowerStatsStore(
    private val context: Context,
    private val capabilityRepository: CapabilityRepository,
    private val rootShell: RootShell,
    private val shizukuBridge: ShizukuBridge
) {
    private val mutex = Mutex()
    private val cachedSamples = ArrayList<PowerSample>(256)
    private var loadedFromDisk = false
    private var lastWriteMs = 0L
    private var lastSavedLevel = -1
    private var lastSavedCharging: Boolean? = null
    private var backfillAttempted = false

    @Volatile
    private var lastAccessibilityPkg: String? = null

    @Volatile
    private var lastChargingFlagForAvg: Boolean? = null

    private val avgPowerWindow = ArrayDeque<Double>(120)

    private val _summaryFlow = MutableStateFlow(PowerStatsSummary())
    val summaryFlow: StateFlow<PowerStatsSummary> = _summaryFlow.asStateFlow()

    private val _bgLoggingEnabled = MutableStateFlow(false)
    val bgLoggingEnabledFlow: StateFlow<Boolean> = _bgLoggingEnabled.asStateFlow()

    fun onAccessibilityForegroundPackage(pkg: String) {
        if (pkg.isNotBlank() && pkg != context.packageName) {
            lastAccessibilityPkg = pkg
        }
    }

    private fun normalizeCurrentMa(rawNow: Long): Double? {
        if (rawNow == Long.MIN_VALUE || rawNow == Int.MIN_VALUE.toLong() || rawNow == 0L) {
            return null
        }
        val absRaw = abs(rawNow.toDouble())
        return if (absRaw > 20_000.0) absRaw / 1000.0 else absRaw
    }

    private fun sessionFile(): File {
        val dir = File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }
        return File(dir, FILE_NAME)
    }

    fun hasUsageStatsPermission(): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "Failed to check usage_stats permission", e)
            false
        }
    }

    fun readBatteryWhRemaining(voltageV: Double): Double? {
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val energyNwh = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
            if (energyNwh != Long.MIN_VALUE && energyNwh > 0L) {
                return energyNwh / 1_000_000_000.0
            }
            val chargeUah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            if (chargeUah > 0 && chargeUah != Int.MIN_VALUE && voltageV > 0.0) {
                (chargeUah / 1_000_000.0) * voltageV
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mencatat sampel daya nyata dari MonitorViewModel dengan throttle 20s / delta 1% / perubahan status charger.
     */
    suspend fun recordSample(battery: BatterySnapshot) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val fgPkg = lastAccessibilityPkg
            ?: if (hasUsageStatsPermission()) queryCurrentForegroundPackage(now) else null
        val wh = battery.whRemaining ?: readBatteryWhRemaining(battery.voltageV)
        val powerW = (battery.powerWatts ?: 0.0).coerceIn(0.0, 120.0)
        val sample = PowerSample(
            timestampMs = now,
            levelPercent = battery.levelPercent,
            temperatureC = battery.temperatureC,
            voltageV = battery.voltageV,
            powerWatts = powerW,
            isCharging = battery.isCharging,
            whRemaining = wh,
            foregroundPackage = fgPkg
        )

        var persisted = false
        mutex.withLock {
            if (lastChargingFlagForAvg != battery.isCharging) {
                avgPowerWindow.clear()
                lastChargingFlagForAvg = battery.isCharging
            }
            if (powerW >= 0.05) {
                if (avgPowerWindow.size >= 120) avgPowerWindow.removeFirst()
                avgPowerWindow.addLast(powerW)
            }
            ensureLoadedLocked()
            val shouldPersist = lastWriteMs == 0L ||
                (now - lastWriteMs) >= WRITE_THROTTLE_MS ||
                kotlin.math.abs(battery.levelPercent - lastSavedLevel) >= 1 ||
                lastSavedCharging != battery.isCharging
            if (shouldPersist) {
                cachedSamples.add(sample)
                if (cachedSamples.size > MAX_SAMPLES) {
                    val excess = cachedSamples.size - MAX_SAMPLES
                    cachedSamples.subList(0, excess).clear()
                    rewriteSessionLocked()
                } else {
                    appendLineLocked(sample)
                }
                lastWriteMs = now
                lastSavedLevel = battery.levelPercent
                lastSavedCharging = battery.isCharging
                persisted = true
            }
        }
        if (persisted) {
            publishSummaryLocked(battery)
        }
    }

    suspend fun refreshFullSummary(latestBattery: BatterySnapshot?) = withContext(Dispatchers.IO) {
        try {
            maybeBackfillOnce()
            publishSummaryLocked(latestBattery)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "Gagal menyegarkan ringkasan daya", e)
        }
    }

    suspend fun resetSession() = withContext(Dispatchers.IO) {
        mutex.withLock {
            cachedSamples.clear()
            loadedFromDisk = true
            lastWriteMs = 0L
            lastSavedLevel = -1
            lastSavedCharging = null
            val target = sessionFile()
            if (target.exists()) runCatching { target.delete() }
        }
        VexelLogManager.event(TAG, "Sesi statistik daya di-reset")
        publishSummaryLocked(null)
    }

    private suspend fun publishSummaryLocked(latestBattery: BatterySnapshot?) {
        val hasPerm = hasUsageStatsPermission()
        val samplesSnapshot = mutex.withLock {
            ensureLoadedLocked()
            cachedSamples.toList()
        }
        val appScenes = if (hasPerm) {
            buildAppScenes(samplesSnapshot)
        } else {
            emptyList()
        }

        val lastSample = samplesSnapshot.lastOrNull()
        val usedDuration = computeActiveDischargingMs(samplesSnapshot)
        val isCharging = latestBattery?.isCharging ?: lastSample?.isCharging ?: false
        val avgWatts = mutex.withLock {
            avgPowerWindow.takeIf { it.isNotEmpty() }?.average()
        } ?: samplesSnapshot
            .filter { it.isCharging == isCharging && it.powerWatts >= 0.05 }
            .map { it.powerWatts }
            .takeIf { it.isNotEmpty() }
            ?.average()

        val wh = latestBattery?.let { it.whRemaining ?: readBatteryWhRemaining(it.voltageV) } ?: lastSample?.whRemaining
        val estMin = when {
            isCharging -> null
            latestBattery?.estimatedMinutesRemaining != null -> latestBattery.estimatedMinutesRemaining
            wh != null && avgWatts != null && avgWatts >= 0.15 -> ((wh / avgWatts) * 60.0).toInt().coerceIn(1, 72 * 60)
            else -> null
        }

        _summaryFlow.value = PowerStatsSummary(
            samples = samplesSnapshot,
            latestLevel = latestBattery?.levelPercent ?: lastSample?.levelPercent ?: 0,
            latestTempC = latestBattery?.temperatureC ?: lastSample?.temperatureC ?: 0.0,
            latestVoltageV = latestBattery?.voltageV ?: lastSample?.voltageV ?: 0.0,
            latestStatusLabel = latestBattery?.statusLabel ?: if (isCharging) "Charging" else "Discharging",
            latestWhRemaining = wh,
            avgPowerWatts = avgWatts,
            usedDurationMs = usedDuration,
            estimatedRemainingMinutes = estMin,
            hasUsagePermission = hasPerm,
            appScenes = appScenes
        )
    }

    private fun computeActiveDischargingMs(samples: List<PowerSample>): Long {
        if (samples.size < 2) return 0L
        var total = 0L
        for (i in 1 until samples.size) {
            val prev = samples[i - 1]
            val curr = samples[i]
            val dt = curr.timestampMs - prev.timestampMs
            if (dt in 1..GAP_THRESHOLD_MS && !curr.isCharging) {
                total += dt
            }
        }
        return total
    }

    private fun buildAppScenes(samples: List<PowerSample>): List<AppPowerScene> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyList()
        val now = System.currentTimeMillis()
        val sessionStart = samples.firstOrNull()?.timestampMs ?: (now - 24 * 3600_000L)
        val windowStart = sessionStart.coerceAtLeast(now - 48 * 3600_000L)

        // Accumulate foreground duration strictly inside [windowStart, now] so durations match "Used"
        val durations = LinkedHashMap<String, Long>()
        try {
            val events = usm.queryEvents(windowStart, now)
            val ev = UsageEvents.Event()
            var activePkg: String? = null
            var activeSinceMs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                val pkg = ev.packageName ?: continue
                @Suppress("DEPRECATION")
                val isResume = ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                @Suppress("DEPRECATION")
                val isPause = ev.eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                    ev.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
                if (isResume) {
                    if (activePkg != null && activePkg != context.packageName && ev.timeStamp > activeSinceMs) {
                        durations[activePkg] = (durations[activePkg] ?: 0L) + (ev.timeStamp - activeSinceMs)
                    }
                    activePkg = pkg
                    activeSinceMs = ev.timeStamp
                } else if (isPause && pkg == activePkg && ev.timeStamp > activeSinceMs) {
                    if (pkg != context.packageName) {
                        durations[pkg] = (durations[pkg] ?: 0L) + (ev.timeStamp - activeSinceMs)
                    }
                    activePkg = null
                    activeSinceMs = 0L
                }
            }
            if (activePkg != null && activePkg != context.packageName && now > activeSinceMs) {
                durations[activePkg] = (durations[activePkg] ?: 0L) + (now - activeSinceMs)
            }
        } catch (e: SecurityException) {
            VexelLogManager.warn(TAG, "usage_stats permission unavailable during queryEvents", e)
            return emptyList()
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "queryEvents failed", e)
        }

        val pm = context.packageManager
        val groupedSamples = samples.filter { !it.foregroundPackage.isNullOrBlank() }.groupBy { it.foregroundPackage!! }
        val allPkgs = (durations.keys + groupedSamples.keys).distinct()
        val scenes = mutableListOf<AppPowerScene>()

        for (pkg in allPkgs) {
            val fgMs = durations[pkg] ?: 0L
            val pkgSamples = groupedSamples[pkg].orEmpty()
            if (fgMs < 15_000L && pkgSamples.isEmpty()) continue
            val label = resolveAppLabel(pm, pkg)
            val avgW = if (pkgSamples.isNotEmpty()) pkgSamples.map { it.powerWatts }.average() else 0.0
            val avgT = if (pkgSamples.isNotEmpty()) pkgSamples.map { it.temperatureC }.average() else 0.0
            val maxT = pkgSamples.maxOfOrNull { it.temperatureC } ?: 0.0
            val chargingCount = pkgSamples.count { it.isCharging }
            val preCharging = pkgSamples.isNotEmpty() && chargingCount > pkgSamples.size / 2
            scenes.add(
                AppPowerScene(
                    packageName = pkg,
                    appLabel = label,
                    avgPowerWatts = avgW,
                    avgTempC = avgT,
                    maxTempC = maxT,
                    foregroundDurationMs = fgMs,
                    sampleCount = pkgSamples.size,
                    predominantlyCharging = preCharging
                )
            )
        }
        return scenes.sortedWith(compareByDescending<AppPowerScene> { it.avgPowerWatts }.thenByDescending { it.foregroundDurationMs })
    }

    private fun resolveAppLabel(pm: PackageManager, pkg: String): String {
        return try {
            val ai = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
            pm.getApplicationLabel(ai).toString().ifBlank { pkg }
        } catch (_: Exception) {
            pkg
        }
    }

    private fun queryCurrentForegroundPackage(nowMs: Long): String? {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
            val events = usm.queryEvents(nowMs - 60_000L, nowMs)
            val ev = UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                @Suppress("DEPRECATION")
                val isResumed = ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                if (isResumed && ev.timeStamp >= latestTs && !ev.packageName.isNullOrBlank()) {
                    latestTs = ev.timeStamp
                    latestPkg = ev.packageName
                }
            }
            latestPkg
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Backfill opsional one-shot `dumpsys batterystats --checkin` (timeout <= 3 detik, hanya Root/Shizuku).
     */
    private suspend fun maybeBackfillOnce() {
        if (backfillAttempted) return
        backfillAttempted = true
        val level = capabilityRepository.current.level
        if (level == CapabilityLevel.NONE_DIRECT) return

        val alreadyHasData = mutex.withLock {
            ensureLoadedLocked()
            cachedSamples.isNotEmpty()
        }
        if (alreadyHasData) return

        try {
            val raw: String? = when (level) {
                CapabilityLevel.ROOT_READY -> rootShell.runTrustedBatchWithTimeout("dumpsys batterystats --checkin 2>/dev/null | tail -n 80", 3)
                CapabilityLevel.SHIZUKU_READY -> null
                CapabilityLevel.NONE_DIRECT -> null
            }
            if (raw.isNullOrBlank()) return
            // Parser defensif: bila format tidak cocok, lewati diam-diam tanpa error
            val parsed = parseCheckinHistorySamples(raw)
            if (parsed.isNotEmpty()) {
                mutex.withLock {
                    for (s in parsed) {
                        if (cachedSamples.size >= MAX_SAMPLES) break
                        cachedSamples.add(s)
                    }
                    rewriteSessionLocked()
                }
            }
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "Backfill dumpsys batterystats dilewati", e)
        }
    }

    private fun parseCheckinHistorySamples(raw: String): List<PowerSample> {
        val out = mutableListOf<PowerSample>()
        // Format checkin batterystats bervariasi per Android/OEM -> parser defensif berbasis regex token
        val levelRegex = Regex("^\\d+,h,[^,]*,(\\d+).*Bl=(\\d{1,3}).*Bt=(\\d+).*Bv=(\\d+)")
        var baseMs = System.currentTimeMillis() - 3_600_000L
        for (line in raw.lineSequence()) {
            val m = levelRegex.find(line) ?: continue
            val lvl = m.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: continue
            val tempC = (m.groupValues[3].toIntOrNull() ?: 250) / 10.0
            val voltV = (m.groupValues[4].toIntOrNull() ?: 3800) / 1000.0
            baseMs += 120_000L
            out.add(
                PowerSample(
                    timestampMs = baseMs,
                    levelPercent = lvl,
                    temperatureC = tempC,
                    voltageV = voltV,
                    powerWatts = 0.0,
                    isCharging = line.contains("+c"),
                    whRemaining = null,
                    foregroundPackage = null
                )
            )
        }
        return out
    }

    private fun ensureLoadedLocked() {
        if (loadedFromDisk) return
        loadedFromDisk = true
        val file = sessionFile()
        if (!file.exists()) return
        try {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    if (raw.isBlank()) return@forEach
                    parseLine(raw)?.let { cachedSamples.add(it) }
                }
            }
            if (cachedSamples.size > MAX_SAMPLES) {
                val excess = cachedSamples.size - MAX_SAMPLES
                cachedSamples.subList(0, excess).clear()
                rewriteSessionLocked()
            }
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "Failed to read session.jsonl", e)
        }
    }

    private fun appendLineLocked(s: PowerSample) {
        try {
            FileOutputStream(sessionFile(), true).use { fos ->
                fos.write((encodeLine(s) + "\n").toByteArray(Charsets.UTF_8))
                fos.flush()
            }
        } catch (e: Exception) {
            VexelLogManager.error(TAG, "Failed to write PowerStats sample", e)
        }
    }

    private fun rewriteSessionLocked() {
        val target = sessionFile()
        val tmp = File(target.parentFile, "$FILE_NAME.tmp")
        try {
            FileOutputStream(tmp, false).use { fos ->
                for (s in cachedSamples) {
                    fos.write((encodeLine(s) + "\n").toByteArray(Charsets.UTF_8))
                }
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmp.renameTo(target)) {
                target.writeText(cachedSamples.joinToString("\n") { encodeLine(it) }, Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            VexelLogManager.error(TAG, "Gagal menulis ulang session.jsonl secara atomik", e)
        }
    }

    private fun encodeLine(s: PowerSample): String {
        val obj = JSONObject()
        obj.put("ts", s.timestampMs)
        obj.put("lvl", s.levelPercent)
        obj.put("t", s.temperatureC)
        obj.put("v", s.voltageV)
        obj.put("w", s.powerWatts)
        obj.put("chg", s.isCharging)
        if (s.whRemaining != null) obj.put("wh", s.whRemaining)
        if (!s.foregroundPackage.isNullOrBlank()) obj.put("pkg", s.foregroundPackage)
        return obj.toString()
    }

    private fun parseLine(line: String): PowerSample? {
        return try {
            val obj = JSONObject(line)
            PowerSample(
                timestampMs = obj.getLong("ts"),
                levelPercent = obj.getInt("lvl"),
                temperatureC = obj.getDouble("t"),
                voltageV = obj.getDouble("v"),
                powerWatts = obj.optDouble("w", 0.0),
                isCharging = obj.optBoolean("chg", false),
                whRemaining = if (obj.has("wh")) obj.getDouble("wh") else null,
                foregroundPackage = obj.optString("pkg", "").takeIf { it.isNotBlank() }
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Check whether background logger is currently enabled. */
    fun isBackgroundLoggingEnabled(): Boolean =
        _bgLoggingEnabled.value || com.pikoforge.vexel.VexelApplication.instance.settings.isPowerLoggerEnabled()

    /** Start event-driven background power logger without WakeLock or polling. */
    suspend fun startBackgroundLogging(): Boolean = withContext(Dispatchers.IO) {
        val started = PowerStatsService.start(context)
        if (!started) {
            _bgLoggingEnabled.value = false
            com.pikoforge.vexel.VexelApplication.instance.settings.setPowerLoggerEnabled(false)
            return@withContext false
        }
        _bgLoggingEnabled.value = true
        com.pikoforge.vexel.VexelApplication.instance.settings.setPowerLoggerEnabled(true)
        com.pikoforge.vexel.VexelApplication.instance.settings.setPowerLoggerBannerDismissed(true)
        VexelLogManager.event(TAG, "Background power logger enabled")
        try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = (intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            val pct = if (level >= 0) ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100) else return@withContext true
            val tempC = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)?.let { it / 10.0 } ?: 0.0
            val voltageV = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)?.let { it / 1000.0 } ?: 0.0
            val statusInt = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN) ?: BatteryManager.BATTERY_STATUS_UNKNOWN
            val isCharging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val rawNow = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val currentMa = normalizeCurrentMa(rawNow)
            val watts = if (currentMa != null && voltageV > 0.0) {
                ((currentMa / 1000.0) * voltageV).coerceIn(0.0, 120.0)
            } else null
            val wh = readBatteryWhRemaining(voltageV)
            val snap = BatterySnapshot(
                levelPercent = pct,
                temperatureC = tempC,
                voltageV = voltageV,
                currentMa = currentMa,
                powerWatts = watts,
                isCharging = isCharging,
                statusLabel = when (statusInt) {
                    BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                    BatteryManager.BATTERY_STATUS_FULL -> "Full"
                    BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                    BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Standby"
                    else -> "Unknown"
                },
                technology = "Li-ion",
                whRemaining = wh,
                estimatedMinutesRemaining = null
            )
            recordSample(snap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "Failed to record initial logger sample", e)
        }
        true
    }

    /** Stop background power logger. */
    suspend fun stopBackgroundLogging() = withContext(Dispatchers.IO) {
        _bgLoggingEnabled.value = false
        com.pikoforge.vexel.VexelApplication.instance.settings.setPowerLoggerEnabled(false)
        try {
            PowerStatsService.stop(context)
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "Failed to stop PowerStatsService", e)
        }
        VexelLogManager.event(TAG, "Background power logger stopped")
    }

    /** Called by PowerStatsService.onDestroy() when stopped from notification or OS. */
    fun onServiceStopped() {
        _bgLoggingEnabled.value = false
        com.pikoforge.vexel.VexelApplication.instance.settings.setPowerLoggerEnabled(false)
    }

    /** Catat penanda batas sesi pengisian/cabut charger tanpa WakeLock atau polling. */
    suspend fun recordPowerEvent(isCharging: Boolean) = withContext(Dispatchers.IO) {
        try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = (intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            val pct = if (level >= 0) ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100) else return@withContext
            val tempC = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)?.let { it / 10.0 } ?: 0.0
            val voltageV = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)?.let { it / 1000.0 } ?: 0.0
            val tech = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "Li-ion" }
            val statusInt = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN) ?: BatteryManager.BATTERY_STATUS_UNKNOWN
            val isChargingNow = statusInt == BatteryManager.BATTERY_STATUS_CHARGING
            val statusLabel = when (statusInt) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                BatteryManager.BATTERY_STATUS_FULL -> "Full"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Standby"
                else -> "Unknown"
            }

            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val rawNow = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val currentMa = normalizeCurrentMa(rawNow)
            val powerWatts = if (currentMa != null && voltageV > 0.0) {
                ((currentMa / 1000.0) * voltageV).coerceIn(0.0, 120.0)
            } else {
                null
            }
            val wh = readBatteryWhRemaining(voltageV)

            val snap = BatterySnapshot(
                levelPercent = pct,
                temperatureC = tempC,
                voltageV = voltageV,
                currentMa = currentMa,
                powerWatts = powerWatts,
                isCharging = isCharging,
                statusLabel = statusLabel,
                technology = tech,
                whRemaining = wh,
                estimatedMinutesRemaining = null
            )
            recordSample(snap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "recordPowerEvent gagal", e)
        }
    }

    companion object {
        private const val TAG = "PowerStatsStore"
        private const val DIR_NAME = "power_stats"
        private const val FILE_NAME = "session.jsonl"
        private const val MAX_SAMPLES = 1200
        private const val WRITE_THROTTLE_MS = 20_000L
        const val GAP_THRESHOLD_MS = 90_000L
    }
}
