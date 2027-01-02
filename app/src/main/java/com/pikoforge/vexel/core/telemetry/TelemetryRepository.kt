package com.pikoforge.vexel.core.telemetry

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.app.usage.StorageStatsManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.capability.CapabilityLevel
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.capability.WorkingMode
import com.pikoforge.vexel.core.logging.VexelLogManager
import java.io.File
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlinx.coroutines.flow.asStateFlow

enum class TelemetrySource(val label: String) {
    DIRECT("Direct"),
    SHIZUKU("Shizuku"),
    ROOT("Root"),
    UNAVAILABLE("Tidak tersedia")
}

enum class AvailabilityStatus {
    OK,
    RESTRICTED_OS,
    UNAVAILABLE,
    ERROR
}

data class MeasuredValue<T>(
    val value: T?,
    val source: TelemetrySource,
    val status: AvailabilityStatus,
    val reason: String? = null
)

data class CpuCoreSnapshot(
    val coreId: Int,
    val clusterId: Int,
    val isOnline: Boolean,
    val currentFreqKhz: Long?,
    val minFreqKhz: Long?,
    val maxFreqKhz: Long?,
    val scalingMinKhz: Long?,
    val scalingMaxKhz: Long?,
    val utilizationPercent: Double?,
    val source: TelemetrySource
)

data class CpuClusterSnapshot(
    val clusterId: Int,
    val label: String,
    val coreRangeText: String,
    val coreIds: List<Int>,
    val activeGovernor: String?,
    val availableGovernors: List<String>,
    val minFreqKhz: Long?,
    val maxFreqKhz: Long?,
    val scalingMinKhz: Long?,
    val scalingMaxKhz: Long?,
    val source: TelemetrySource
)

data class CpuDetailSnapshot(
    val socName: String,
    val hardware: String,
    val architecture: String,
    val abis: List<String>,
    val bogoMips: String?,
    val cpuRevision: String?,
    val totalCores: Int,
    val onlineCores: Int,
    val clusters: List<CpuClusterSnapshot>,
    val cores: List<CpuCoreSnapshot>,
    val totalUtilization: MeasuredValue<Double>,
    val freqSource: TelemetrySource,
    val restrictedNotes: List<String>
)

data class ThermalZoneEntry(
    val name: String,
    val type: String,
    val tempCelsius: Double,
    val source: TelemetrySource
)

data class ThermalOverviewSnapshot(
    val cpuTempC: Double?,
    val gpuTempC: Double?,
    val batteryTempC: Double? = null,
    val allZones: List<ThermalZoneEntry>,
    val statusLabel: String,
    val thermalStatusCode: Int = 0,
    val thermalStatusLabel: String = "Normal",
    val thermalHeadroom: Float? = null
)

data class GpuDisplaySnapshot(
    val gpuName: String?,
    val gpuSource: String,
    val gpuClockMhz: Double?,
    val gpuLoadPercent: Double?,
    val gpuLoadAvailable: Boolean,
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val activeRefreshHz: Float,
    val supportedRefreshHz: List<Float>,
    val isHdr: Boolean,
    val isWideColor: Boolean
)

data class BatterySnapshot(
    val levelPercent: Int,
    val temperatureC: Double,
    val voltageV: Double,
    val currentMa: Double?,
    val powerWatts: Double?,
    val isCharging: Boolean,
    val statusLabel: String,
    val technology: String,
    val whRemaining: Double? = null,
    val estimatedMinutesRemaining: Int?
)

data class NetworkSnapshot(
    val connectionType: String,
    val isConnected: Boolean,
    val rxBytesPerSec: Long,
    val txBytesPerSec: Long,
    val totalMbps: Double,
    val linkSpeedMbps: Int?,
    val signalDbm: Int?
)

data class ExternalVolumeSnapshot(
    val description: String,
    val state: String,
    val isRemovable: Boolean
)

data class StorageSnapshot(
    val totalBytes: Long,
    val usedBytes: Long,
    val availableBytes: Long,
    val usedPercent: Float,
    val externalVolumes: List<ExternalVolumeSnapshot>,
    val filesystemType: String?,
    val unitBasis: String = "GB"
)

data class DeviceIdentitySnapshot(
    val displayName: String,
    val manufacturer: String,
    val model: String,
    val brand: String,
    val device: String,
    val board: String,
    val hardware: String,
    val socName: String,
    val androidVersion: String,
    val apiLevel: Int,
    val securityPatch: String,
    val kernelVersion: String,
    val buildId: String,
    val bootloader: String,
    val uptimeMs: Long,
    val deepSleepMs: Long,
    val deepSleepPercent: Int,
    val rootManagerName: String?
)

data class StorageCategoryBreakdown(
    val appsBytes: Long = 0L,
    val dataBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val otherBytes: Long = 0L,
    val hasUsageAccess: Boolean = false
)

data class DiskIoSample(
    val deviceName: String,
    val readMbPerSec: Double,
    val writeMbPerSec: Double,
    val iops: Double,
    val busyPercent: Double
)

enum class DiskIoStatus {
    LOADING,
    ACTIVE,
    NODE_UNAVAILABLE,
    NEEDS_PRIVILEGE
}

data class StorageHealthInfo(
    val mediaType: String,
    val lifeTimeA: String? = null,
    val lifeTimeB: String? = null,
    val preEol: String? = null,
    val supported: Boolean = false
)

/**
 * Ring buffer thread-safe berukuran tetap (40..60 sampel) untuk live radar waveform.
 */
class FloatRingBuffer(private val capacity: Int = 50) {
    private val lock = ReentrantLock()
    private val data = ArrayDeque<Float>(capacity)

    fun push(value: Float) = lock.withLock {
        if (data.size >= capacity) {
            data.removeFirst()
        }
        data.addLast(value)
    }

    fun snapshot(): List<Float> = lock.withLock { data.toList() }

    fun clear() = lock.withLock { data.clear() }
}

/**
 * TelemetryRepository universal lintas SoC, GPU, jumlah inti, dan Android 8+.
 * Menerapkan Probe-First Capability Chain per node: Direct -> RootShell fallback -> RESTRICTED_OS jujur.
 */
class TelemetryRepository(
    private val context: Context,
    private val rootShell: RootShell,
    private val shizukuBridge: ShizukuBridge,
    private val capabilityRepository: CapabilityRepository
) {
    private val statLock = ReentrantLock()
    private var prevCoreTotals = LinkedHashMap<Int, Long>()
    private var prevCoreIdles = LinkedHashMap<Int, Long>()
    private var prevAllTotal = 0L
    private var prevAllIdle = 0L
    private var statPrimed = false
    private var statFailLogged = false

    private val emaLock = ReentrantLock()
    private var emaCpu: Double? = null
    private var emaCpuNs: Long = 0L
    private var emaGpu: Double? = null
    private var emaGpuNs: Long = 0L
    private var emaWatts: Double? = null
    private var emaWattsNs: Long = 0L

    private val gpuLock = ReentrantLock()
    private var prevGpuBusy = 0L
    private var prevGpuTotal = 0L
    private var gpuBusyPrimed = false

    private val diskLock = ReentrantLock()
    private var prevDiskReadSectors = 0L
    private var prevDiskWriteSectors = 0L
    private var prevDiskReads = 0L
    private var prevDiskWrites = 0L
    private var prevDiskIoTicksMs = 0L
    private var prevDiskNs = 0L
    private var diskPrimed = false

    private val netLock = ReentrantLock()
    private var prevRxBytes = -1L
    private var prevTxBytes = -1L
    private var prevNetMs = 0L

    private val batLock = ReentrantLock()
    private var lastChargingState: Boolean? = null
    private var batWindowStartMs = 0L
    private val powerWattSamples = ArrayDeque<Double>(180)
    private val currentMaSamples = ArrayDeque<Double>(12)

    private val storageLock = ReentrantLock()
    private var storageCategories: StorageCategoryBreakdown = StorageCategoryBreakdown()
    private var diskIoHistory = mutableListOf<DiskIoSample>()
    private var storageHealth: StorageHealthInfo = StorageHealthInfo("Flash", supported = false)

    private val _storageFlow = kotlinx.coroutines.flow.MutableStateFlow<StorageSnapshot?>(null)
    val storageFlow: kotlinx.coroutines.flow.StateFlow<StorageSnapshot?> = _storageFlow.asStateFlow()

    private val _storageCategoriesFlow = kotlinx.coroutines.flow.MutableStateFlow(storageCategories)
    val storageCategoriesFlow: kotlinx.coroutines.flow.StateFlow<StorageCategoryBreakdown> = _storageCategoriesFlow.asStateFlow()

    private val _diskIoFlow = kotlinx.coroutines.flow.MutableStateFlow<DiskIoSample?>(null)
    val diskIoFlow: kotlinx.coroutines.flow.StateFlow<DiskIoSample?> = _diskIoFlow.asStateFlow()

    private val _diskIoHistoryFlow = kotlinx.coroutines.flow.MutableStateFlow<List<DiskIoSample>>(emptyList())
    val diskIoHistoryFlow: kotlinx.coroutines.flow.StateFlow<List<DiskIoSample>> = _diskIoHistoryFlow.asStateFlow()

    private val _diskIoStatusFlow = kotlinx.coroutines.flow.MutableStateFlow(DiskIoStatus.LOADING)
    val diskIoStatusFlow: kotlinx.coroutines.flow.StateFlow<DiskIoStatus> = _diskIoStatusFlow.asStateFlow()

    private val _storageHealthFlow = kotlinx.coroutines.flow.MutableStateFlow(storageHealth)
    val storageHealthFlow: kotlinx.coroutines.flow.StateFlow<StorageHealthInfo> = _storageHealthFlow.asStateFlow()

    private val whitespaceRegex = Regex("\\s+")
    private val cpuCoreLineRegex = Regex("^cpu(\\d+)\\s+(.*)$")
    private val cpuAllLineRegex = Regex("^cpu\\s+(.*)$")

    // Cached static CPU metadata so 1s polls only read live /proc/stat + scaling_cur_freq
    @Volatile private var cachedCoreIds: List<Int> = emptyList()
    @Volatile private var cachedCpuInfo: CpuInfoMeta? = null
    private val cachedHwMin = LinkedHashMap<Int, Long?>()
    private val cachedHwMax = LinkedHashMap<Int, Long?>()
    private val cachedScMin = LinkedHashMap<Int, Long?>()
    private val cachedScMax = LinkedHashMap<Int, Long?>()
    private val cachedGov = LinkedHashMap<Int, String?>()
    private val cachedAvailGov = LinkedHashMap<Int, List<String>>()
    @Volatile private var cachedClustersMeta: List<List<Int>> = emptyList()
    @Volatile private var cpuStaticCachedForMode: WorkingMode? = null
    private val cpuMetaLock = ReentrantLock()

    private fun readDirectFast(path: String): String? {
        return try {
            val f = File(path)
            if (!f.exists() || !f.canRead()) null
            else f.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    fun sampleCpuDetail(): CpuDetailSnapshot {
        val mode = capabilityRepository.current.workingMode
        val allowRoot = mode != WorkingMode.BASIC
        val restrictedNotes = mutableListOf<String>()

        val needStaticRefresh = cpuMetaLock.withLock {
            cachedCoreIds.isEmpty() || cpuStaticCachedForMode != mode
        }

        // Batch read ONCE per tick when elevated (eliminates 56 separate shell spawns per second)
        val directStat = readDirectFast("/proc/stat")
        val directSampleCur0 = readDirectFast("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq")
        val needBatch = allowRoot && (needStaticRefresh || directStat == null || directSampleCur0 == null)
        val batchMap: Map<String, String> = if (needBatch) {
            when {
                shizukuBridge.isDaemonBound() -> {
                    val raw = shizukuBridge.runAllowedDaemonCommand("batch_read_cpu", "ok")
                    if (!raw.isNullOrBlank() && !raw.startsWith("error=")) RootShell.parseBatchKeyValues(raw) else emptyMap()
                }
                mode == WorkingMode.ROOT_SU -> rootShell.readCpuBatch(2L)
                else -> emptyMap()
            }
        } else {
            emptyMap()
        }

        fun pickNode(path: String): MeasuredValue<String> {
            readDirectFast(path)?.let {
                return MeasuredValue(it, TelemetrySource.DIRECT, AvailabilityStatus.OK)
            }
            batchMap[path]?.trim()?.takeIf { it.isNotEmpty() }?.let {
                val src = if (mode == WorkingMode.SHIZUKU_ADB) TelemetrySource.SHIZUKU else TelemetrySource.ROOT
                return MeasuredValue(it, src, AvailabilityStatus.OK)
            }
            return MeasuredValue(null, TelemetrySource.UNAVAILABLE, AvailabilityStatus.RESTRICTED_OS, "Restricted")
        }

        val coreIds: List<Int> = if (needStaticRefresh) {
            val presentRange = pickNode("/sys/devices/system/cpu/present")
            val possibleRange = pickNode("/sys/devices/system/cpu/possible")
            val fallbackCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val ids = parseCpuIdList(presentRange.value)
                .ifEmpty { parseCpuIdList(possibleRange.value) }
                .ifEmpty { (0 until fallbackCount).toList() }
                .distinct()
                .sorted()
            cpuMetaLock.withLock {
                cachedCoreIds = ids
                cpuStaticCachedForMode = mode
            }
            ids
        } else {
            cpuMetaLock.withLock { cachedCoreIds }
        }

        val onlineRange = pickNode("/sys/devices/system/cpu/online")
        val onlineSet = parseCpuIdList(onlineRange.value).toSet()
            .ifEmpty { coreIds.toSet() }

        val statResult = pickNode("/proc/stat")
        val (totalUtil, perCoreUtil) = if (statResult.status == AvailabilityStatus.OK && !statResult.value.isNullOrBlank()) {
            computeProcStatDelta(statResult.value, statResult.source)
        } else {
            if (!statFailLogged) {
                statFailLogged = true
                VexelLogManager.event("Telemetry", "/proc/stat restricted by OS mode=${mode.name}")
            }
            restrictedNotes.add("CPU load from /proc/stat is restricted by the OS.")
            MeasuredValue<Double>(
                value = null,
                source = TelemetrySource.UNAVAILABLE,
                status = AvailabilityStatus.RESTRICTED_OS,
                reason = "Restricted"
            ) to emptyMap()
        }

        val rawCoreFreqs = LinkedHashMap<Int, Long?>(coreIds.size)
        val rawCoreHwMin = LinkedHashMap<Int, Long?>(coreIds.size)
        val rawCoreHwMax = LinkedHashMap<Int, Long?>(coreIds.size)
        val rawCoreScMin = LinkedHashMap<Int, Long?>(coreIds.size)
        val rawCoreScMax = LinkedHashMap<Int, Long?>(coreIds.size)
        val rawCoreGov = LinkedHashMap<Int, String?>(coreIds.size)
        val rawCoreAvailGov = LinkedHashMap<Int, List<String>>(coreIds.size)
        val coreSourceMap = LinkedHashMap<Int, TelemetrySource>(coreIds.size)

        var anyDirectFreq = false
        var anyRootFreq = false

        for (id in coreIds) {
            val base = "/sys/devices/system/cpu/cpu$id/cpufreq"
            val cur = pickNode("$base/scaling_cur_freq")
            rawCoreFreqs[id] = cur.value?.trim()?.toLongOrNull()

            if (needStaticRefresh || cachedHwMax[id] == null) {
                val hwMin = pickNode("$base/cpuinfo_min_freq")
                val hwMax = pickNode("$base/cpuinfo_max_freq")
                val scMin = pickNode("$base/scaling_min_freq")
                val scMax = pickNode("$base/scaling_max_freq")
                val gov = pickNode("$base/scaling_governor")
                val availGov = pickNode("$base/scaling_available_governors")
                cpuMetaLock.withLock {
                    cachedHwMin[id] = hwMin.value?.trim()?.toLongOrNull()
                    cachedHwMax[id] = hwMax.value?.trim()?.toLongOrNull()
                    cachedScMin[id] = scMin.value?.trim()?.toLongOrNull()
                    cachedScMax[id] = scMax.value?.trim()?.toLongOrNull()
                    cachedGov[id] = gov.value?.trim()?.takeIf { it.isNotEmpty() }
                    cachedAvailGov[id] = availGov.value
                        ?.split(whitespaceRegex)?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
                }
            }
            cpuMetaLock.withLock {
                rawCoreHwMin[id] = cachedHwMin[id]
                rawCoreHwMax[id] = cachedHwMax[id]
                rawCoreScMin[id] = cachedScMin[id]
                rawCoreScMax[id] = cachedScMax[id]
                rawCoreGov[id] = cachedGov[id]
                rawCoreAvailGov[id] = cachedAvailGov[id].orEmpty()
            }

            val src = when {
                cur.source == TelemetrySource.DIRECT -> {
                    anyDirectFreq = true
                    TelemetrySource.DIRECT
                }
                cur.source == TelemetrySource.ROOT || cur.source == TelemetrySource.SHIZUKU -> {
                    anyRootFreq = true
                    cur.source
                }
                else -> TelemetrySource.UNAVAILABLE
            }
            coreSourceMap[id] = src
        }

        val freqSource = when {
            anyDirectFreq -> TelemetrySource.DIRECT
            anyRootFreq -> TelemetrySource.ROOT
            else -> TelemetrySource.UNAVAILABLE
        }
        if (freqSource == TelemetrySource.UNAVAILABLE) {
            restrictedNotes.add("cpufreq nodes are unavailable on this device.")
        }

        val clusterGroups = if (needStaticRefresh || cachedClustersMeta.isEmpty()) {
            val detected = detectClusters(coreIds, rawCoreHwMax, allowRoot)
            cpuMetaLock.withLock { cachedClustersMeta = detected }
            detected
        } else {
            cpuMetaLock.withLock { cachedClustersMeta }
        }
        val coreToCluster = mutableMapOf<Int, Int>()
        val clusters = clusterGroups.mapIndexed { idx, members ->
            members.forEach { coreToCluster[it] = idx }
            val rep = members.firstOrNull() ?: 0
            val label = when {
                clusterGroups.size == 1 -> "All Cores"
                clusterGroups.size == 2 -> if (idx == 0) "Efficiency" else "Performance"
                idx == 0 -> "Efficiency"
                idx == clusterGroups.lastIndex -> "Prime"
                else -> "Performance"
            }
            val availUnion = members.flatMap { rawCoreAvailGov[it].orEmpty() }.distinct()
            val clusterGov = rawCoreGov[rep]
                ?: readDirectFast("/sys/devices/system/cpu/cpufreq/policy$rep/scaling_governor")
            val clusterAvail = if (availUnion.isNotEmpty()) availUnion else {
                readDirectFast("/sys/devices/system/cpu/cpufreq/policy$rep/scaling_available_governors")
                    ?.split(whitespaceRegex)?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
            }
            CpuClusterSnapshot(
                clusterId = idx,
                label = label,
                coreRangeText = formatCoreRange(members),
                coreIds = members,
                activeGovernor = clusterGov,
                availableGovernors = clusterAvail,
                minFreqKhz = rawCoreHwMin[rep],
                maxFreqKhz = rawCoreHwMax[rep],
                scalingMinKhz = rawCoreScMin[rep],
                scalingMaxKhz = rawCoreScMax[rep],
                source = coreSourceMap[rep] ?: TelemetrySource.UNAVAILABLE
            )
        }

        val cores = coreIds.map { id ->
            val online = id in onlineSet
            CpuCoreSnapshot(
                coreId = id,
                clusterId = coreToCluster[id] ?: 0,
                isOnline = online,
                currentFreqKhz = if (online) rawCoreFreqs[id] else null,
                minFreqKhz = rawCoreHwMin[id],
                maxFreqKhz = rawCoreHwMax[id],
                scalingMinKhz = rawCoreScMin[id],
                scalingMaxKhz = rawCoreScMax[id],
                utilizationPercent = perCoreUtil[id],
                source = coreSourceMap[id] ?: TelemetrySource.UNAVAILABLE
            )
        }

        val cpuInfo = cachedCpuInfo ?: run {
            val parsed = parseCpuInfo(readDirectFast("/proc/cpuinfo").orEmpty())
            cachedCpuInfo = parsed
            parsed
        }
        val socName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
                ?: cpuInfo.hardware
                ?: Build.HARDWARE
        } else {
            cpuInfo.hardware ?: Build.HARDWARE
        }

        return CpuDetailSnapshot(
            socName = socName.ifBlank { "Unknown" },
            hardware = cpuInfo.hardware ?: Build.HARDWARE.orEmpty().ifBlank { "N/A" },
            architecture = System.getProperty("os.arch").orEmpty().ifBlank { "ARM64" },
            abis = Build.SUPPORTED_ABIS.toList(),
            bogoMips = cpuInfo.bogoMips,
            cpuRevision = cpuInfo.revision,
            totalCores = coreIds.size,
            onlineCores = cores.count { it.isOnline },
            clusters = clusters,
            cores = cores,
            totalUtilization = totalUtil,
            freqSource = freqSource,
            restrictedNotes = restrictedNotes
        )
    }

    /**
     * Termal universal dengan penyaringan keras sentinel invalid (0, +/-274000, <= -40C, >= 125C).
     */
    fun sampleThermal(): ThermalOverviewSnapshot {
        val allowRoot = capabilityRepository.current.level == CapabilityLevel.ROOT_READY
        val zones = mutableListOf<ThermalZoneEntry>()

        // 1. /sys/class/thermal/thermal_zone*
        val thermalRoot = File("/sys/class/thermal")
        val directDirs = runCatching {
            thermalRoot.listFiles { f -> f.isDirectory && f.name.startsWith("thermal_zone") }
                ?.sortedBy { it.name.removePrefix("thermal_zone").toIntOrNull() ?: 999 }
        }.getOrNull()

        if (!directDirs.isNullOrEmpty()) {
            for (dir in directDirs) {
                val typeTxt = readDirectFast("${dir.absolutePath}/type")
                val tempTxt = readDirectFast("${dir.absolutePath}/temp")
                val c = parseValidCelsius(tempTxt) ?: continue
                zones.add(
                    ThermalZoneEntry(
                        name = dir.name,
                        type = typeTxt.orEmpty().ifBlank { dir.name },
                        tempCelsius = c,
                        source = TelemetrySource.DIRECT
                    )
                )
            }
        }
        if (zones.isEmpty() && allowRoot && capabilityRepository.current.workingMode == WorkingMode.ROOT_SU) {
            val batch = rootShell.runTrustedBatchWithTimeout(
                "for z in /sys/class/thermal/thermal_zone*; do " +
                    "[ -r \"\$z/temp\" ] || continue; " +
                    "printf '%s|%s|%s\\n' \"\${z##*/}\" \"\$(cat \"\$z/type\" 2>/dev/null)\" \"\$(cat \"\$z/temp\" 2>/dev/null)\"; " +
                    "done",
                2L
            )
            batch?.lineSequence()?.forEach { line ->
                val p = line.split("|", limit = 3)
                if (p.size == 3) {
                    val c = parseValidCelsius(p[2]) ?: return@forEach
                    zones.add(ThermalZoneEntry(p[0].trim(), p[1].trim().ifBlank { p[0].trim() }, c, TelemetrySource.ROOT))
                }
            }
        }

        // Fallback /sys/class/hwmon/hwmon* jika thermal_zone kosong
        if (zones.isEmpty()) {
            val hwDirs = runCatching {
                File("/sys/class/hwmon").listFiles { f -> f.isDirectory && f.name.startsWith("hwmon") }
            }.getOrNull().orEmpty()
            for (dir in hwDirs) {
                val label = readNodeProbeFirst("${dir.absolutePath}/name", allowRoot).value?.trim() ?: dir.name
                val tempR = readNodeProbeFirst("${dir.absolutePath}/temp1_input", allowRoot)
                val c = parseValidCelsius(tempR.value) ?: continue
                zones.add(ThermalZoneEntry(dir.name, label, c, tempR.source))
            }
        }

        val cpuExcludes = listOf("battery", "batt", "usb", "chg", "charger", "pa_therm", "xo", "quiet", "skin", "gpu")
        val cpuIncludes = listOf("cpu", "cpuss", "tsens", "soc", "ap", "kryo", "big", "little", "cluster", "core", "mtk", "exynos")
        val gpuIncludes = listOf("gpu", "gpuss", "kgsl", "mali", "adreno", "g3d")

        val cpuZones = zones.filter { z ->
            val t = z.type.lowercase()
            cpuIncludes.any { t.contains(it) } && cpuExcludes.none { t.contains(it) }
        }
        val gpuZones = zones.filter { z ->
            val t = z.type.lowercase()
            gpuIncludes.any { t.contains(it) }
        }

        val cpuTemp = cpuZones.maxOfOrNull { it.tempCelsius }
        val gpuTemp = gpuZones.maxOfOrNull { it.tempCelsius }
        val batTempIntent = runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val raw = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
            if (raw > 0) raw / 10.0 else null
        }.getOrNull()
        val batZones = zones.filter { z ->
            val t = z.type.lowercase()
            t.contains("battery") || t.contains("batt")
        }
        val batTemp = batTempIntent ?: batZones.maxOfOrNull { it.tempCelsius }
        val peak = listOfNotNull(cpuTemp, gpuTemp).maxOrNull() ?: zones.maxOfOrNull { it.tempCelsius }
        val statusLabel = when {
            peak == null -> "N/A"
            peak >= 70.0 -> "Critical"
            peak >= 55.0 -> "Hot"
            peak >= 40.0 -> "Warm"
            else -> "Normal"
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalStatusCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }.getOrDefault(0)
        } else {
            0
        }
        val thermalStatusText = when (thermalStatusCode) {
            0 -> "Normal"
            1 -> "Light"
            2 -> "Moderate"
            3 -> "Severe"
            4 -> "Critical"
            5 -> "Emergency"
            6 -> "Shutdown"
            else -> "Normal"
        }
        val headroom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val h = pm?.getThermalHeadroom(10)
                if (h != null && !h.isNaN() && h.isFinite() && h >= 0f) h else null
            }.getOrNull()
        } else {
            null
        }
        return ThermalOverviewSnapshot(
            cpuTempC = cpuTemp,
            gpuTempC = gpuTemp,
            batteryTempC = batTemp,
            allZones = zones,
            statusLabel = statusLabel,
            thermalStatusCode = thermalStatusCode,
            thermalStatusLabel = thermalStatusText,
            thermalHeadroom = headroom
        )
    }

    /**
     * GPU & Tampilan lintas vendor (Adreno KGSL gpubusy delta, Mali, Exynos, devfreq, MediaTek).
     */
    fun sampleGpuDisplay(): GpuDisplaySnapshot {
        val allowRoot = capabilityRepository.current.level == CapabilityLevel.ROOT_READY
        var gpuName: String? = null
        var gpuSource = "none"
        var clockMhz: Double? = null
        var loadPct: Double? = null

        // 1. Qualcomm Adreno KGSL
        val kgslBusyRaw = readNodeProbeFirst("/sys/class/kgsl/kgsl-3d0/gpubusy", allowRoot).value
        val kgslClkRaw = readNodeProbeFirst("/sys/class/kgsl/kgsl-3d0/gpuclk", allowRoot).value
            ?: readNodeProbeFirst("/sys/class/kgsl/kgsl-3d0/clock_mhz", allowRoot).value
            ?: readNodeProbeFirst("/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq", allowRoot).value
        val kgslModelRaw = readNodeProbeFirst("/sys/class/kgsl/kgsl-3d0/gpu_model", allowRoot).value
        if (kgslBusyRaw != null || kgslClkRaw != null || kgslModelRaw != null) {
            gpuSource = "kgsl"
            gpuName = kgslModelRaw?.trim()?.takeIf { it.isNotEmpty() }
            clockMhz = normalizeFreqMhz(kgslClkRaw)
            loadPct = computeGpubusyDelta(kgslBusyRaw)
                ?: readNodeProbeFirst("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage", allowRoot)
                    .value?.replace("%", "")?.trim()?.toDoubleOrNull()?.coerceIn(0.0, 100.0)
        }

        // 2. Exynos / Tensor /sys/kernel/gpu
        if (clockMhz == null && loadPct == null) {
            val exBusy = readNodeProbeFirst("/sys/kernel/gpu/gpu_busy", allowRoot).value
            val exClk = readNodeProbeFirst("/sys/kernel/gpu/gpu_clock", allowRoot).value
            val exModel = readNodeProbeFirst("/sys/kernel/gpu/gpu_model", allowRoot).value
            if (exBusy != null || exClk != null) {
                gpuSource = "kernel_gpu"
                gpuName = gpuName ?: exModel?.trim()?.takeIf { it.isNotEmpty() }
                loadPct = exBusy?.replace("%", "")?.trim()?.toDoubleOrNull()?.coerceIn(0.0, 100.0)
                clockMhz = normalizeFreqMhz(exClk)
            }
        }

        // 3. Mali0
        if (loadPct == null) {
            val maliUtil = readNodeProbeFirst("/sys/class/misc/mali0/device/utilisation", allowRoot).value
                ?: readNodeProbeFirst("/sys/class/misc/mali0/device/utilization", allowRoot).value
            if (maliUtil != null) {
                gpuSource = "mali0"
                loadPct = maliUtil.replace("%", "").trim().toDoubleOrNull()?.coerceIn(0.0, 100.0)
            }
        }

        // 4. Generic devfreq GPU
        if (clockMhz == null || loadPct == null) {
            val devDirs = runCatching { File("/sys/class/devfreq").listFiles() }.getOrNull().orEmpty()
            for (d in devDirs) {
                val n = d.name.lowercase()
                if (!n.contains("gpu") && !n.contains("mali") && !n.contains("kgsl") && !n.contains("sgpu")) continue
                if (clockMhz == null) {
                    clockMhz = normalizeFreqMhz(readNodeProbeFirst("${d.absolutePath}/cur_freq", allowRoot).value)
                }
                if (loadPct == null) {
                    val lRaw = readNodeProbeFirst("${d.absolutePath}/load", allowRoot).value
                        ?: readNodeProbeFirst("${d.absolutePath}/gpu_load", allowRoot).value
                    val pct = lRaw?.substringBefore("@")?.replace("%", "")?.trim()?.toDoubleOrNull()
                    if (pct != null && pct in 0.0..100.0) {
                        loadPct = pct
                    }
                }
                if (gpuSource == "none" && (clockMhz != null || loadPct != null)) {
                    gpuSource = "devfreq"
                }
                break
            }
        }

        // 5. MediaTek GED fallback
        if (loadPct == null) {
            val gedUtil = readNodeProbeFirst("/sys/kernel/ged/hal/gpu_utilization", allowRoot).value
            val tokens = gedUtil?.trim()?.split(whitespaceRegex)?.mapNotNull { it.toLongOrNull() }.orEmpty()
            if (tokens.size >= 2 && (tokens[0] + tokens[1]) > 0L) {
                gpuSource = "ged"
                loadPct = (tokens[0].toDouble() * 100.0 / (tokens[0] + tokens[1]).toDouble()).coerceIn(0.0, 100.0)
            }
        }

        // Display info
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = context.resources.displayMetrics
        val (wPx, hPx) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            dm.widthPixels to dm.heightPixels
        }

        @Suppress("DEPRECATION")
        val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { context.display }.getOrNull() ?: wm.defaultDisplay
        } else {
            wm.defaultDisplay
        }
        val activeHz = display?.refreshRate ?: 60f
        val supportedHz = display?.supportedModes
            ?.map { it.refreshRate }
            ?.distinct()
            ?.sorted()
            ?: listOf(activeHz)
        val isHdr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { display?.isHdr == true }.getOrDefault(false)
        } else {
            false
        }
        val isWideColor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { display?.isWideColorGamut == true }.getOrDefault(false)
        } else {
            false
        }

        return GpuDisplaySnapshot(
            gpuName = gpuName,
            gpuSource = gpuSource,
            gpuClockMhz = clockMhz,
            gpuLoadPercent = loadPct,
            gpuLoadAvailable = loadPct != null,
            widthPx = wPx,
            heightPx = hPx,
            densityDpi = dm.densityDpi,
            activeRefreshHz = activeHz,
            supportedRefreshHz = supportedHz,
            isHdr = isHdr,
            isWideColor = isWideColor
        )
    }

    /**
     * Baterai dengan normalisasi uA/mA aman, tolak MIN_VALUE, dan reset rata-rata saat status charger berubah.
     */
    fun sampleBattery(): BatterySnapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = (intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100) else 0
        val tempC = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val voltageV = voltageMv / 1000.0
        val tech = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "Li-ion" }
        val statusInt = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val isCharging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING
        val statusLabel = when (statusInt) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Standby"
            else -> "Unknown"
        }

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val rawNow = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa: Double? = if (rawNow != Long.MIN_VALUE && rawNow != Int.MIN_VALUE.toLong() && rawNow != 0L) {
            val absRaw = abs(rawNow.toDouble())
            // > 20_000 diasumsikan uA (bagi 1000 ke mA); selain itu sudah mA
            if (absRaw > 20_000.0) absRaw / 1000.0 else absRaw
        } else {
            null
        }

        val powerW = if (currentMa != null && voltageV > 0.0) {
            ((currentMa / 1000.0) * voltageV).coerceIn(0.0, 120.0)
        } else {
            null
        }

        val energyNwh = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
        val chargeCounterUah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val whRemaining: Double? = when {
            energyNwh != Long.MIN_VALUE && energyNwh > 0L -> energyNwh / 1_000_000_000.0
            chargeCounterUah > 0 && chargeCounterUah != Int.MIN_VALUE && voltageV > 0.0 ->
                (chargeCounterUah / 1_000_000.0) * voltageV
            else -> null
        }

        val nowElapsedMs = SystemClock.elapsedRealtime()
        val estMin = batLock.withLock {
            if (lastChargingState != isCharging || batWindowStartMs == 0L) {
                powerWattSamples.clear()
                currentMaSamples.clear()
                lastChargingState = isCharging
                batWindowStartMs = nowElapsedMs
            }
            if (powerW != null && powerW >= 0.05) {
                if (powerWattSamples.size >= 180) powerWattSamples.removeFirst()
                powerWattSamples.addLast(powerW)
            }
            if (currentMa != null && currentMa > 20.0) {
                if (currentMaSamples.size >= 12) currentMaSamples.removeFirst()
                currentMaSamples.addLast(currentMa)
            }
            val windowElapsedMs = nowElapsedMs - batWindowStartMs
            val avgWatts = if (powerWattSamples.isNotEmpty()) powerWattSamples.average() else null
            if (!isCharging && whRemaining != null && avgWatts != null && windowElapsedMs >= 120_000L && avgWatts >= 0.15) {
                ((whRemaining / avgWatts) * 60.0).toInt().coerceIn(1, 72 * 60)
            } else {
                null
            }
        }

        return BatterySnapshot(
            levelPercent = pct,
            temperatureC = tempC,
            voltageV = voltageV,
            currentMa = currentMa,
            powerWatts = powerW,
            isCharging = isCharging,
            statusLabel = statusLabel,
            technology = tech,
            whRemaining = whRemaining,
            estimatedMinutesRemaining = estMin
        )
    }

    /**
     * Jaringan real-time berbasis ConnectivityManager + delta TrafficStats.
     */
    fun sampleNetwork(): NetworkSnapshot {
        var connType = "Offline"
        var connected = false
        var linkSpeed: Int? = null
        var signalDbm: Int? = null

        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                connected = true
                connType = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                    else -> "Connected"
                }
                if (caps.linkDownstreamBandwidthKbps > 0) {
                    linkSpeed = caps.linkDownstreamBandwidthKbps / 1000
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val s = caps.signalStrength
                    if (s != Int.MIN_VALUE && s != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) {
                        signalDbm = s
                    }
                }
            }
        } catch (_: SecurityException) {
            connType = "Terbatas Izin"
        } catch (_: Exception) {
            connType = "Offline"
        }

        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val nowMs = SystemClock.elapsedRealtime()
        val (rxRate, txRate) = netLock.withLock {
            if (rx < 0L || tx < 0L || prevRxBytes < 0L || prevTxBytes < 0L || nowMs <= prevNetMs) {
                prevRxBytes = rx
                prevTxBytes = tx
                prevNetMs = nowMs
                0L to 0L
            } else {
                val dtSec = (nowMs - prevNetMs) / 1000.0
                val drx = (rx - prevRxBytes).coerceAtLeast(0L)
                val dtx = (tx - prevTxBytes).coerceAtLeast(0L)
                prevRxBytes = rx
                prevTxBytes = tx
                prevNetMs = nowMs
                if (dtSec >= 0.25) (drx / dtSec).toLong() to (dtx / dtSec).toLong() else 0L to 0L
            }
        }
        val totalMbps = ((rxRate + txRate) * 8.0) / 1_000_000.0

        return NetworkSnapshot(
            connectionType = connType,
            isConnected = connected,
            rxBytesPerSec = rxRate,
            txBytesPerSec = txRate,
            totalMbps = totalMbps,
            linkSpeedMbps = linkSpeed,
            signalDbm = signalDbm
        )
    }

    fun sampleStorageSnapshot(): StorageSnapshot {
        val statFs = StatFs(Environment.getDataDirectory().path)
        val total = statFs.totalBytes.coerceAtLeast(0L)
        val avail = statFs.availableBytes.coerceAtLeast(0L)
        val used = (total - avail).coerceAtLeast(0L)
        val percent = if (total > 0L) (used.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

        val externalVolumes = try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes
                ?.filter { it.isRemovable }
                ?.map { vol ->
                    ExternalVolumeSnapshot(
                        description = vol.getDescription(context).orEmpty().ifBlank { "Penyimpanan Eksternal" },
                        state = vol.state.orEmpty().ifBlank { "unknown" },
                        isRemovable = vol.isRemovable
                    )
                }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val fsType = try {
            File("/proc/mounts").bufferedReader().useLines { lines ->
                lines.map { it.split(whitespaceRegex) }
                    .firstOrNull { it.size >= 3 && it[1] == "/data" }
                    ?.get(2)
            }
        } catch (_: Exception) {
            null
        }

        val snapshot = StorageSnapshot(
            totalBytes = total,
            usedBytes = used,
            availableBytes = avail,
            usedPercent = percent,
            externalVolumes = externalVolumes,
            filesystemType = fsType,
            unitBasis = "GB"
        )
        _storageFlow.value = snapshot
        return snapshot
    }

    /** Memicu pembaruan snapshot penyimpanan secara manual. */
    fun refreshStorageSnapshot() {
        _storageFlow.value = sampleStorageSnapshot()
    }

    /** Kategori penyimpanan via StorageStatsManager bila izin PACKAGE_USAGE_STATS tersedia. */
    fun sampleStorageCategories(): StorageCategoryBreakdown {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return StorageCategoryBreakdown()
        val hasUsage = try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            val mode = appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName
            )
            mode == android.app.AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
        if (!hasUsage) return StorageCategoryBreakdown(hasUsageAccess = false)

        return try {
            val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? android.app.usage.StorageStatsManager
                ?: return StorageCategoryBreakdown(hasUsageAccess = true)
            val ext = ssm.queryExternalStatsForUser(
                StorageManager.UUID_DEFAULT,
                android.os.Process.myUserHandle()
            )
            val pm = context.packageManager
            val pkgs = pm.getInstalledApplications(0)
            var apps = 0L
            var data = 0L
            var cache = 0L
            for (ai in pkgs) {
                runCatching {
                    val st = ssm.queryStatsForPackage(
                        StorageManager.UUID_DEFAULT,
                        ai.packageName,
                        android.os.Process.myUserHandle()
                    )
                    apps += st.appBytes
                    data += (st.dataBytes - st.cacheBytes).coerceAtLeast(0L)
                    cache += st.cacheBytes
                }
            }
            val other = (usedTotalBytes() - apps - data - cache).coerceAtLeast(0L)
            val breakdown = StorageCategoryBreakdown(
                appsBytes = apps,
                dataBytes = data,
                cacheBytes = cache,
                otherBytes = other,
                hasUsageAccess = true
            )
            storageLock.withLock {
                storageCategories = breakdown
                _storageCategoriesFlow.value = breakdown
            }
            breakdown
        } catch (_: Exception) {
            StorageCategoryBreakdown(hasUsageAccess = false)
        }
    }

    private fun usedTotalBytes(): Long {
        val snap = _storageFlow.value ?: sampleStorageSnapshot()
        return snap.usedBytes
    }

    /** Sample throughput delta /proc/diskstats (offset +3 untuk major minor name; sektor 512 byte). */
    fun sampleDiskIo(): DiskIoSample? {
        val mode = capabilityRepository.current.workingMode
        val allowFallback = mode != WorkingMode.BASIC
        val raw = readNodeProbeFirst("/proc/diskstats", allowFallback).value
        if (raw.isNullOrBlank()) {
            _diskIoStatusFlow.value = if (mode == WorkingMode.BASIC) {
                DiskIoStatus.NEEDS_PRIVILEGE
            } else {
                DiskIoStatus.NODE_UNAVAILABLE
            }
            return null
        }
        val targetLine = raw.lineSequence().firstOrNull { line ->
            val cols = line.trim().split(whitespaceRegex)
            if (cols.size < 14) return@firstOrNull false
            val dev = cols[2]
            (dev == "sda" || dev == "mmcblk0" || dev == "nvme0n1")
        } ?: run {
            _diskIoStatusFlow.value = DiskIoStatus.NODE_UNAVAILABLE
            return null
        }

        val cols = targetLine.trim().split(whitespaceRegex)
        if (cols.size < 14) return null
        val dev = cols[2]
        // Kolom standar Linux diskstats: 0=major, 1=minor, 2=name, 3=reads, 5=read_sectors, 7=writes, 9=write_sectors, 12=io_ticks(ms)
        val reads = cols[3].toLongOrNull() ?: return null
        val readSectors = cols[5].toLongOrNull() ?: return null
        val writes = cols[7].toLongOrNull() ?: return null
        val writeSectors = cols[9].toLongOrNull() ?: return null
        val ioTicksMs = cols[12].toLongOrNull() ?: return null
        val nowNs = SystemClock.elapsedRealtimeNanos()

        return diskLock.withLock {
            if (!diskPrimed || nowNs <= prevDiskNs || reads < prevDiskReads || writes < prevDiskWrites ||
                readSectors < prevDiskReadSectors || writeSectors < prevDiskWriteSectors || ioTicksMs < prevDiskIoTicksMs
            ) {
                prevDiskReads = reads
                prevDiskWrites = writes
                prevDiskReadSectors = readSectors
                prevDiskWriteSectors = writeSectors
                prevDiskIoTicksMs = ioTicksMs
                prevDiskNs = nowNs
                diskPrimed = true
                return@withLock DiskIoSample(dev, 0.0, 0.0, 0.0, 0.0)
            }
            val dtSec = ((nowNs - prevDiskNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            val dReadBytes = (readSectors - prevDiskReadSectors) * 512.0
            val dWriteBytes = (writeSectors - prevDiskWriteSectors) * 512.0
            val dOps = (reads - prevDiskReads) + (writes - prevDiskWrites)
            val dBusyMs = (ioTicksMs - prevDiskIoTicksMs).toDouble()

            prevDiskReads = reads
            prevDiskWrites = writes
            prevDiskReadSectors = readSectors
            prevDiskWriteSectors = writeSectors
            prevDiskIoTicksMs = ioTicksMs
            prevDiskNs = nowNs

            val sample = DiskIoSample(
                deviceName = dev,
                readMbPerSec = (dReadBytes / (1024.0 * 1024.0)) / dtSec,
                writeMbPerSec = (dWriteBytes / (1024.0 * 1024.0)) / dtSec,
                iops = dOps / dtSec,
                busyPercent = ((dBusyMs / (dtSec * 1000.0)) * 100.0).coerceIn(0.0, 100.0)
            )
            diskIoHistory.add(sample)
            if (diskIoHistory.size > 40) {
                diskIoHistory.removeAt(0)
            }
            _diskIoFlow.value = sample
            _diskIoHistoryFlow.value = diskIoHistory.toList()
            _diskIoStatusFlow.value = DiskIoStatus.ACTIVE
            sample
        }
    }

    /** Deteksi tipe media dan descriptor kesehatan UFS/eMMC secara defensif. */
    fun sampleStorageHealth(): StorageHealthInfo {
        val mode = capabilityRepository.current.workingMode
        val allowFallback = mode != WorkingMode.BASIC
        val bootDev = when (mode) {
            WorkingMode.ROOT_SU -> rootShell.runTrustedBatchWithTimeout("getprop ro.boot.bootdevice", 2L)?.trim().orEmpty()
            WorkingMode.SHIZUKU_ROOT, WorkingMode.SHIZUKU_ADB -> shizukuBridge.runAllowedDaemonCommand("getprop_bootdevice", "ok")?.trim().orEmpty()
            WorkingMode.BASIC -> ""
        }
        val mediaType = when {
            bootDev.contains("ufshc", ignoreCase = true) || File("/sys/block/sda").exists() -> "UFS"
            bootDev.contains("nvme", ignoreCase = true) || File("/sys/block/nvme0n1").exists() -> "NVMe"
            bootDev.contains("sdhci", ignoreCase = true) || bootDev.contains("mmc", ignoreCase = true) || File("/sys/block/mmcblk0").exists() -> "eMMC"
            else -> "Flash"
        }
        val ufsCandidates = buildList {
            if (bootDev.isNotBlank() && bootDev.contains("ufshc", ignoreCase = true) && !bootDev.contains('/')) {
                add("/sys/devices/platform/soc/$bootDev/health_descriptor")
            }
            add("/sys/block/sda/device/health_descriptor")
            add("/sys/class/scsi_device/0:0:0:0/device/health_descriptor")
            add("/sys/devices/platform/soc/1d84000.ufshc/health_descriptor")
            add("/sys/devices/platform/soc/4804000.ufshc/health_descriptor")
        }.distinct()
        for (base in ufsCandidates) {
            val ltA = readNodeProbeFirst("$base/life_time_estimation_a", allowFallback).value
            val ltB = readNodeProbeFirst("$base/life_time_estimation_b", allowFallback).value
            val eol = readNodeProbeFirst("$base/eol_info", allowFallback).value
            if (!ltA.isNullOrBlank() || !ltB.isNullOrBlank() || !eol.isNullOrBlank()) {
                val health = StorageHealthInfo(mediaType, ltA, ltB, eol, supported = true)
                storageLock.withLock {
                    storageHealth = health
                    _storageHealthFlow.value = health
                }
                return health
            }
        }
        val mmcLt = readNodeProbeFirst("/sys/block/mmcblk0/device/life_time", allowFallback).value
        val mmcEol = readNodeProbeFirst("/sys/block/mmcblk0/device/pre_eol_info", allowFallback).value
        if (!mmcLt.isNullOrBlank() || !mmcEol.isNullOrBlank()) {
            val parts = mmcLt?.trim()?.split(whitespaceRegex).orEmpty()
            val health = StorageHealthInfo(mediaType, parts.getOrNull(0), parts.getOrNull(1), mmcEol, supported = true)
            storageLock.withLock {
                storageHealth = health
                _storageHealthFlow.value = health
            }
            return health
        }
        val health = StorageHealthInfo(mediaType, supported = false)
        storageLock.withLock {
            storageHealth = health
            _storageHealthFlow.value = health
        }
        return health
    }

    /** Run FSTRIM via active backend (ROOT_SU, SHIZUKU_ROOT, or SHIZUKU_ADB) returning [TweakResult]. */
    suspend fun runFstrimResult(): com.pikoforge.vexel.core.TweakResult {
        return when (capabilityRepository.current.workingMode) {
            WorkingMode.ROOT_SU -> rootShell.runFstrim()
            WorkingMode.SHIZUKU_ROOT, WorkingMode.SHIZUKU_ADB -> {
                val resp = shizukuBridge.runAllowedDaemonCommandSuspend("fstrim", "ok", 25_000L)
                when {
                    resp == null -> com.pikoforge.vexel.core.TweakResult.RootUnavailable
                    resp.startsWith("error=") -> com.pikoforge.vexel.core.TweakResult.IoError(
                        "fstrim",
                        resp.removePrefix("error=").replace('_', ' ')
                    )
                    else -> {
                        val cleaned = resp.replace(Regex("PersistableBundle\\[\\{[^}]*\\}\\]"), "").trim()
                        com.pikoforge.vexel.core.TweakResult.Success(cleaned.ifBlank { "FSTRIM completed" })
                    }
                }
            }
            WorkingMode.BASIC -> com.pikoforge.vexel.core.TweakResult.RootUnavailable
        }
    }

    /** Legacy Pair wrapper kept for any existing caller. */
    suspend fun runFstrim(): Pair<Boolean, String> = when (val r = runFstrimResult()) {
        is com.pikoforge.vexel.core.TweakResult.Success -> true to r.message
        else -> false to com.pikoforge.vexel.core.TweakResult.toastMessageFor(r)
    }

    fun sampleDeviceIdentity(socFallback: String? = null): DeviceIdentitySnapshot {
        val manuRaw = Build.MANUFACTURER.orEmpty()
        val manu = manuRaw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        val model = Build.MODEL.orEmpty()
        val displayName = if (model.lowercase(Locale.US).startsWith(manuRaw.lowercase(Locale.US))) {
            model
        } else {
            "$manu $model".trim()
        }
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } ?: socFallback ?: Build.HARDWARE
        } else {
            socFallback ?: Build.HARDWARE
        }
        val elapsed = SystemClock.elapsedRealtime().coerceAtLeast(1L)
        val awake = SystemClock.uptimeMillis().coerceAtLeast(0L)
        val deepSleep = (elapsed - awake).coerceAtLeast(0L)
        val deepSleepPct = ((deepSleep * 100L) / elapsed).toInt().coerceIn(0, 100)
        val kernel = runCatching { File("/proc/version").readText(Charsets.UTF_8).trim() }
            .getOrElse { System.getProperty("os.version").orEmpty() }
            .ifBlank { "N/A" }

        return DeviceIdentitySnapshot(
            displayName = displayName.ifBlank { "Android Device" },
            manufacturer = manu.ifBlank { "N/A" },
            model = model.ifBlank { "N/A" },
            brand = Build.BRAND.orEmpty().ifBlank { "N/A" },
            device = Build.DEVICE.orEmpty().ifBlank { "N/A" },
            board = Build.BOARD.orEmpty().ifBlank { "N/A" },
            hardware = Build.HARDWARE.orEmpty().ifBlank { "N/A" },
            socName = soc.orEmpty().ifBlank { "N/A" },
            androidVersion = Build.VERSION.RELEASE.orEmpty().ifBlank { "?" },
            apiLevel = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "N/A" },
            kernelVersion = kernel,
            buildId = Build.ID.orEmpty().ifBlank { "N/A" },
            bootloader = Build.BOOTLOADER.orEmpty().ifBlank { "N/A" },
            uptimeMs = elapsed,
            deepSleepMs = deepSleep,
            deepSleepPercent = deepSleepPct,
            rootManagerName = capabilityRepository.current.rootManagerName
        )
    }

    private fun computeGpubusyDelta(raw: String?): Double? = gpuLock.withLock {
        if (raw.isNullOrBlank()) return@withLock null
        val toks = raw.trim().split(whitespaceRegex).mapNotNull { it.toLongOrNull() }
        if (toks.size < 2 || toks[1] <= 0L || toks[0] < 0L || toks[0] > toks[1]) return@withLock null
        val busy = toks[0]
        val total = toks[1]
        if (!gpuBusyPrimed || total < prevGpuTotal || busy < prevGpuBusy) {
            prevGpuBusy = busy
            prevGpuTotal = total
            gpuBusyPrimed = true
            return@withLock (busy.toDouble() * 100.0 / total.toDouble()).coerceIn(0.0, 100.0)
        }
        val dBusy = busy - prevGpuBusy
        val dTotal = total - prevGpuTotal
        prevGpuBusy = busy
        prevGpuTotal = total
        if (dTotal <= 0L || dBusy < 0L || dBusy > dTotal) null else (dBusy.toDouble() * 100.0 / dTotal.toDouble()).coerceIn(0.0, 100.0)
    }

    private fun normalizeFreqMhz(raw: String?): Double? {
        val v = raw?.trim()?.toDoubleOrNull() ?: return null
        if (v < 0.0 || !v.isFinite()) return null
        return when {
            v >= 1_000_000.0 -> v / 1_000_000.0
            v >= 1_000.0 -> v / 1_000.0
            else -> v
        }
    }

    private fun parseValidCelsius(raw: String?): Double? {
        val n = raw?.trim()?.toLongOrNull() ?: return null
        if (n == 0L || n == 274000L || n == -274000L) return null
        val c = if (abs(n) >= 1000L) n / 1000.0 else n.toDouble()
        if (c <= -40.0 || c >= 125.0) return null
        return c
    }

    private fun readNodeProbeFirst(path: String, allowRootFallback: Boolean): MeasuredValue<String> {
        try {
            val file = File(path)
            if (file.exists() && file.canRead()) {
                val content = file.readText(Charsets.UTF_8).trim()
                if (content.isNotEmpty()) {
                    return MeasuredValue(content, TelemetrySource.DIRECT, AvailabilityStatus.OK)
                }
            }
        } catch (_: Exception) {
            // Fall through to Stage 2
        }
        if (allowRootFallback && shizukuBridge.isDaemonBound()) {
            val remote = shizukuBridge.runAllowedDaemonCommand("read_node", path)
            if (!remote.isNullOrBlank() && !remote.startsWith("error=")) {
                val src = if (capabilityRepository.current.workingMode == WorkingMode.SHIZUKU_ROOT) {
                    TelemetrySource.ROOT
                } else {
                    TelemetrySource.SHIZUKU
                }
                return MeasuredValue(remote.trim(), src, AvailabilityStatus.OK)
            }
        }
        if (allowRootFallback && capabilityRepository.current.workingMode == WorkingMode.ROOT_SU) {
            val remote = rootShell.readNode(path).trim()
            if (remote.isNotEmpty()) {
                return MeasuredValue(remote, TelemetrySource.ROOT, AvailabilityStatus.OK)
            }
        }
        return MeasuredValue(null, TelemetrySource.UNAVAILABLE, AvailabilityStatus.RESTRICTED_OS, "Terbatas OS")
    }

    private fun detectClusters(
        coreIds: List<Int>,
        maxFreqs: Map<Int, Long?>,
        allowRootFallback: Boolean
    ): List<List<Int>> {
        val policyDir = File("/sys/devices/system/cpu/cpufreq")
        val policyGroups = mutableListOf<List<Int>>()
        val assignedCores = HashSet<Int>()
        try {
            val policyDirs = policyDir.listFiles { f -> f.isDirectory && f.name.startsWith("policy") }
                ?.sortedBy { it.name.removePrefix("policy").toIntOrNull() ?: 999 }
                ?: emptyList()
            for (pd in policyDirs) {
                val related = readNodeProbeFirst("${pd.absolutePath}/related_cpus", allowRootFallback)
                    .value ?: readNodeProbeFirst("${pd.absolutePath}/affected_cpus", allowRootFallback).value
                val ids = related?.split(whitespaceRegex)
                    ?.mapNotNull { it.trim().toIntOrNull() }
                    ?.filter { it in coreIds && it !in assignedCores }
                    ?.distinct()
                    ?.sorted()
                    .orEmpty()
                if (ids.isNotEmpty()) {
                    assignedCores.addAll(ids)
                    policyGroups.add(ids)
                }
            }
        } catch (_: Exception) {
            // Fallback to grouping by max frequency
        }
        val missingCores = coreIds.filter { it !in assignedCores }.sorted()
        if (policyGroups.isNotEmpty()) {
            if (missingCores.isNotEmpty()) {
                policyGroups.add(missingCores)
            }
            return policyGroups.sortedBy { grp -> maxFreqs[grp.first()] ?: 0L }
        }
        val byFreq = coreIds.groupBy { maxFreqs[it] ?: 0L }
        return if (byFreq.size > 1) {
            byFreq.entries.sortedBy { it.key }.map { it.value.sorted() }
        } else {
            listOf(coreIds.sorted())
        }
    }

    private fun computeProcStatDelta(
        content: String,
        source: TelemetrySource
    ): Pair<MeasuredValue<Double>, Map<Int, Double>> = statLock.withLock {
        var curAllTotal = 0L
        var curAllIdle = 0L
        var hasAll = false
        val curTotals = LinkedHashMap<Int, Long>()
        val curIdles = LinkedHashMap<Int, Long>()

        for (line in content.lineSequence()) {
            val allMatch = cpuAllLineRegex.matchEntire(line.trim())
            if (allMatch != null) {
                val nums = allMatch.groupValues[1].split(whitespaceRegex).mapNotNull { it.toLongOrNull() }
                if (nums.size >= 5) {
                    curAllTotal = nums.take(8).sum()
                    curAllIdle = nums[3] + nums[4]
                    hasAll = true
                }
                continue
            }
            val coreMatch = cpuCoreLineRegex.matchEntire(line.trim()) ?: continue
            val id = coreMatch.groupValues[1].toIntOrNull() ?: continue
            val nums = coreMatch.groupValues[2].split(whitespaceRegex).mapNotNull { it.toLongOrNull() }
            if (nums.size >= 5) {
                curTotals[id] = nums.take(8).sum()
                curIdles[id] = nums[3] + nums[4]
            }
        }

        if (!statPrimed || !hasAll) {
            prevAllTotal = curAllTotal
            prevAllIdle = curAllIdle
            prevCoreTotals = curTotals
            prevCoreIdles = curIdles
            statPrimed = true
            return@withLock MeasuredValue<Double>(null, source, AvailabilityStatus.OK, "Menunggu sampel") to emptyMap()
        }

        val dTotal = curAllTotal - prevAllTotal
        val dIdle = curAllIdle - prevAllIdle
        val dBusy = dTotal - dIdle
        val totalPct: Double? = if (dTotal > 0L && dIdle >= 0L && dBusy >= 0L) {
            ((dBusy.toDouble() / dTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else null

        val perCore = LinkedHashMap<Int, Double>()
        for ((id, tot) in curTotals) {
            val pTot = prevCoreTotals[id] ?: continue
            val pIdle = prevCoreIdles[id] ?: continue
            val cTotal = tot - pTot
            val cIdle = (curIdles[id] ?: 0L) - pIdle
            val cBusy = cTotal - cIdle
            if (cTotal > 0L && cIdle >= 0L && cBusy >= 0L) {
                perCore[id] = ((cBusy.toDouble() / cTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
            }
        }

        prevAllTotal = curAllTotal
        prevAllIdle = curAllIdle
        prevCoreTotals = curTotals
        prevCoreIdles = curIdles

        MeasuredValue(totalPct, source, AvailabilityStatus.OK, if (totalPct == null) "Menunggu sampel" else null) to perCore
    }

    private fun parseCpuIdList(rangeText: String?): List<Int> {
        if (rangeText.isNullOrBlank()) return emptyList()
        val ids = mutableListOf<Int>()
        for (part in rangeText.trim().split(",")) {
            val token = part.trim()
            if (token.isEmpty()) continue
            if (token.contains("-")) {
                val bounds = token.split("-")
                val start = bounds.getOrNull(0)?.toIntOrNull()
                val end = bounds.getOrNull(1)?.toIntOrNull()
                if (start != null && end != null && end >= start && end - start < 64) {
                    for (i in start..end) ids.add(i)
                }
            } else {
                token.toIntOrNull()?.let { ids.add(it) }
            }
        }
        return ids.distinct().sorted()
    }

    private data class CpuInfoMeta(val hardware: String?, val bogoMips: String?, val revision: String?)

    private fun parseCpuInfo(raw: String): CpuInfoMeta {
        var hardware: String? = null
        var bogo: String? = null
        var rev: String? = null
        for (line in raw.lineSequence()) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            if (value.isEmpty()) continue
            when {
                hardware == null && key == "hardware" -> hardware = value
                hardware == null && key == "model name" -> hardware = value
                bogo == null && key == "bogomips" -> bogo = value
                rev == null && key == "cpu revision" -> rev = value
            }
        }
        return CpuInfoMeta(hardware, bogo, rev)
    }

    /**
     * Baca daftar governor CPU unik dari policy* / cpu0 untuk Profil Tuning Game (non-blocking IO).
     */
    fun sampleAvailableGovernors(): List<String> {
        val allowRoot = capabilityRepository.current.level == CapabilityLevel.ROOT_READY
        val found = mutableSetOf<String>()
        val candidates = mutableListOf("/sys/devices/system/cpu/cpu0/cpufreq/scaling_available_governors")
        val policyDirs = runCatching {
            File("/sys/devices/system/cpu/cpufreq").listFiles { f -> f.isDirectory && f.name.startsWith("policy") }
        }.getOrNull().orEmpty()
        policyDirs.forEach { candidates.add("${it.absolutePath}/scaling_available_governors") }

        candidates.forEach { path ->
            val raw = readNodeProbeFirst(path, allowRoot).value ?: return@forEach
            raw.split(whitespaceRegex).forEach { tok ->
                val clean = tok.trim()
                if (clean.isNotEmpty()) found.add(clean)
            }
        }
        return found.toList().sorted()
    }

    /**
     * Baca daftar I/O scheduler unik dari perangkat blok nyata (sda/sdb/mmcblk/nvme),
     * melewati loop/ram/zram/dm, membersihkan tanda [ dan ], dengan fallback Root jika EACCES.
     */
    fun sampleAvailableIoSchedulers(): List<String> {
        val allowRoot = capabilityRepository.current.level == CapabilityLevel.ROOT_READY
        val found = mutableSetOf<String>()
        val blockDirs = runCatching {
            File("/sys/block").listFiles { f -> f.isDirectory }
        }.getOrNull().orEmpty()

        for (dir in blockDirs) {
            val n = dir.name
            if (n.startsWith("loop") || n.startsWith("ram") || n.startsWith("zram") || n.startsWith("dm-")) continue
            if (!(n.startsWith("sd") || n.startsWith("mmcblk") || n.startsWith("nvme"))) continue
            val raw = readNodeProbeFirst("${dir.absolutePath}/queue/scheduler", allowRoot).value ?: continue
            raw.split(whitespaceRegex).forEach { tok ->
                val clean = tok.trim().removePrefix("[").removeSuffix("]")
                if (clean.isNotEmpty()) found.add(clean)
            }
        }
        return found.toList().sorted()
    }

    companion object {
        fun formatCoreRange(ids: List<Int>): String {
            if (ids.isEmpty()) return "Core -"
            val sorted = ids.distinct().sorted()
            val contiguous = sorted.size > 1 && sorted.zipWithNext().all { (a, b) -> b == a + 1 }
            return if (contiguous) "Core ${sorted.first()}-${sorted.last()}" else "Core ${sorted.joinToString(", ")}"
        }

        fun formatDecimalGb(bytes: Long): String {
            val gb = bytes.toDouble() / 1_000_000_000.0
            return String.format(Locale.US, "%.1f GB", gb)
        }

        fun formatShortGb(bytes: Long): String {
            val gb = bytes.toDouble() / 1_000_000_000.0
            return String.format(Locale.US, "%.1fG", gb)
        }

        fun formatThroughput(bytesPerSec: Long): String = when {
            bytesPerSec >= 125_000L -> String.format(Locale.US, "%.1f Mbps", (bytesPerSec * 8.0) / 1_000_000.0)
            bytesPerSec >= 1_000L -> String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1000.0)
            else -> "$bytesPerSec B/s"
        }

        fun formatDurationHm(ms: Long): String {
            val totalMin = (ms / 60_000L).coerceAtLeast(0L)
            val h = totalMin / 60L
            val m = totalMin % 60L
            return "${h}h ${m}m"
        }

        fun formatDurationDhms(ms: Long): String {
            val totalSec = (ms / 1_000L).coerceAtLeast(0L)
            val d = totalSec / 86_400L
            val h = (totalSec % 86_400L) / 3_600L
            val m = (totalSec % 3_600L) / 60L
            val s = totalSec % 60L
            return if (d > 0L) "${d}d ${h}h ${m}m ${s}s" else "${h}h ${m}m ${s}s"
        }

        fun formatDurationHms(ms: Long): String {
            val totalSec = (ms / 1_000L).coerceAtLeast(0L)
            val h = totalSec / 3_600L
            val m = (totalSec % 3_600L) / 60L
            val s = totalSec % 60L
            return "${h}h ${m}m ${s}s"
        }

        fun formatJedecLifeTime(raw: String): String {
            val trimmed = raw.trim()
            val normalized = if (trimmed.startsWith("0x", ignoreCase = true)) trimmed.substring(2) else trimmed
            val code = normalized.toIntOrNull(16) ?: return trimmed
            val hexLabel = String.format(Locale.US, "0x%02X", code)
            val desc = when (code) {
                0x00 -> "Not defined"
                0x01 -> "0-10% used"
                0x02 -> "10-20% used"
                0x03 -> "20-30% used"
                0x04 -> "30-40% used"
                0x05 -> "40-50% used"
                0x06 -> "50-60% used"
                0x07 -> "60-70% used"
                0x08 -> "70-80% used"
                0x09 -> "80-90% used"
                0x0A -> "90-100% used"
                0x0B -> "Exceeded estimated life"
                else -> "Unknown"
            }
            return "$desc · $hexLabel"
        }

        fun formatJedecPreEol(raw: String): String {
            val trimmed = raw.trim()
            val normalized = if (trimmed.startsWith("0x", ignoreCase = true)) trimmed.substring(2) else trimmed
            val code = normalized.toIntOrNull(16) ?: return trimmed
            val hexLabel = String.format(Locale.US, "0x%02X", code)
            val desc = when (code) {
                0x01 -> "Normal"
                0x02 -> "Warning"
                0x03 -> "Urgent"
                else -> "Not defined"
            }
            return "$desc · $hexLabel"
        }
    }
}
