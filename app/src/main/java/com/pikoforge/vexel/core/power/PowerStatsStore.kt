package com.pikoforge.vexel.core.power

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.capability.CapabilityLevel
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.telemetry.BatterySnapshot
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

    private val _summaryFlow = MutableStateFlow(PowerStatsSummary())
    val summaryFlow: StateFlow<PowerStatsSummary> = _summaryFlow.asStateFlow()

    private fun sessionFile(): File {
        val dir = File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }
        return File(dir, FILE_NAME)
    }

    fun hasUsageStatsPermission(): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "Gagal mengecek izin usage_stats", e)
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
        val fgPkg = if (hasUsageStatsPermission()) queryCurrentForegroundPackage(now) else null
        val wh = readBatteryWhRemaining(battery.voltageV)
        val sample = PowerSample(
            timestampMs = now,
            levelPercent = battery.levelPercent,
            temperatureC = battery.temperatureC,
            voltageV = battery.voltageV,
            powerWatts = battery.powerWatts ?: 0.0,
            isCharging = battery.isCharging,
            whRemaining = wh,
            foregroundPackage = fgPkg
        )

        var persisted = false
        mutex.withLock {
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
        val avgWatts = samplesSnapshot
            .map { it.powerWatts }
            .filter { it >= 0.05 }
            .takeIf { it.isNotEmpty() }
            ?.average()

        val wh = latestBattery?.let { readBatteryWhRemaining(it.voltageV) } ?: lastSample?.whRemaining
        val isCharging = latestBattery?.isCharging ?: lastSample?.isCharging ?: false
        val estMin = when {
            isCharging -> null
            latestBattery?.estimatedMinutesRemaining != null -> latestBattery.estimatedMinutesRemaining
            wh != null && avgWatts != null && avgWatts >= 0.1 -> ((wh / avgWatts) * 60.0).toInt().coerceIn(1, 72 * 60)
            else -> null
        }

        _summaryFlow.value = PowerStatsSummary(
            samples = samplesSnapshot,
            latestLevel = latestBattery?.levelPercent ?: lastSample?.levelPercent ?: 0,
            latestTempC = latestBattery?.temperatureC ?: lastSample?.temperatureC ?: 0.0,
            latestVoltageV = latestBattery?.voltageV ?: lastSample?.voltageV ?: 0.0,
            latestStatusLabel = latestBattery?.statusLabel ?: if (isCharging) "Mengisi" else "Menguras",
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
        val windowStart = (samples.firstOrNull()?.timestampMs ?: (now - 24 * 3600_000L))
            .coerceAtLeast(now - 48 * 3600_000L)

        val durations = LinkedHashMap<String, Long>()
        try {
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, windowStart, now).orEmpty()
            for (u in stats) {
                val pkg = u.packageName ?: continue
                if (pkg == context.packageName) continue
                val fg = u.totalTimeInForeground
                if (fg > 0L) {
                    durations[pkg] = (durations[pkg] ?: 0L) + fg
                }
            }
        } catch (e: SecurityException) {
            VexelLogManager.warn(TAG, "Izin usage_stats tidak aktif saat queryUsageStats", e)
            return emptyList()
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "queryUsageStats gagal", e)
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
            VexelLogManager.warn(TAG, "Gagal membaca session.jsonl", e)
        }
    }

    private fun appendLineLocked(s: PowerSample) {
        try {
            FileOutputStream(sessionFile(), true).use { fos ->
                fos.write((encodeLine(s) + "\n").toByteArray(Charsets.UTF_8))
                fos.flush()
            }
        } catch (e: Exception) {
            VexelLogManager.error(TAG, "Gagal menulis sampel PowerStats", e)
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

    companion object {
        private const val TAG = "PowerStatsStore"
        private const val DIR_NAME = "power_stats"
        private const val FILE_NAME = "session.jsonl"
        private const val MAX_SAMPLES = 1200
        private const val WRITE_THROTTLE_MS = 20_000L
        const val GAP_THRESHOLD_MS = 90_000L
    }
}
