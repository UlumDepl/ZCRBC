package com.pikoforge.vexel.core

/**
 * Immutable data classes mirroring the native DeviceSnapshot serialization.
 */
data class DeviceSnapshot(
    val kernelRelease: String,
    val memTotalKb: Long,
    val memAvailableKb: Long,
    val swapTotalKb: Long,
    val swapFreeKb: Long,
    val loadAvg1Min: Double,
    val loadAvg5Min: Double,
    val loadAvg15Min: Double,
    val gpuDetected: Boolean,
    val gpuDevice: String,
    val cpuClusters: List<CpuClusterInfo>,
    val thermalZones: List<ThermalZoneInfo>,
    val ioSchedulers: List<IoSchedulerInfo>,
)

data class CpuClusterInfo(
    val cpus: List<Int>,
    val governor: String,
    val curFreqKhz: Long,
    val minFreqKhz: Long,
    val maxFreqKhz: Long,
    val availableGovernors: List<String>,
    val availableFreqsKhz: List<Long>,
)

data class ThermalZoneInfo(
    val id: Int,
    val type: String,
    val tempMillic: Long,
    val hasTemp: Boolean,
)

data class IoSchedulerInfo(
    val device: String,
    val currentScheduler: String,
    val availableSchedulers: List<String>,
)

/**
 * JNI wrapper for libvexelcore.so. Loads the native library and exposes
 * device-probe methods. Handles UnsatisfiedLinkError gracefully.
 */
class NativeEngine {

    companion object {
        private var _available = false
        private var _loadError: Throwable? = null

        val isAvailable: Boolean get() = _available
        val loadError: Throwable? get() = _loadError

        init {
            try {
                System.loadLibrary("vexelcore")
                _available = true
            } catch (e: UnsatisfiedLinkError) {
                _available = false
                _loadError = e
            }
        }
    }

    external fun nativeGetDeviceSnapshot(): String
    external fun nativeGetCpuClusters(): String
    external fun nativeGetThermalZones(): String
    external fun nativeGetIoSchedulers(): String
    external fun nativeReadNode(path: String): String
    external fun nativeSampleFastTelemetry(): String
    external fun nativeCloseFdPool()

    fun getDeviceSnapshot(): DeviceSnapshot {
        return parseDeviceSnapshot(nativeGetDeviceSnapshot())
    }

    fun getCpuClusters(): List<CpuClusterInfo> {
        return parseCpuClusters(nativeGetCpuClusters())
    }

    fun getThermalZones(): List<ThermalZoneInfo> {
        return parseThermalZones(nativeGetThermalZones())
    }

    fun getIoSchedulers(): List<IoSchedulerInfo> {
        return parseIoSchedulers(nativeGetIoSchedulers())
    }

    fun readNode(path: String): String {
        return nativeReadNode(path)
    }

    // --- Parsers ---

    internal fun parseDeviceSnapshot(s: String): DeviceSnapshot {
        var kernelRelease = "unknown"
        var memTotalKb = 0L
        var memAvailableKb = 0L
        var swapTotalKb = 0L
        var swapFreeKb = 0L
        var load1 = 0.0
        var load5 = 0.0
        var load15 = 0.0
        var gpuDetected = false
        var gpuDevice = ""

        var section: String? = null
        val clusters = mutableListOf<CpuClusterInfo>()
        val zones = mutableListOf<ThermalZoneInfo>()
        val schedulers = mutableListOf<IoSchedulerInfo>()

        var curCluster: CpuClusterBuilder? = null
        var curZone: ThermalZoneBuilder? = null
        var curScheduler: IoSchedulerBuilder? = null

        s.lines().forEach { line ->
            if (line.isBlank()) return@forEach
            when (line.trim()) {
                "CPU_CLUSTERS" -> { section = "clusters"; return@forEach }
                "THERMAL_ZONES" -> { section = "zones"; return@forEach }
                "IO_SCHEDULERS" -> { section = "schedulers"; return@forEach }
            }

            val eqIdx = line.indexOf('=')
            if (eqIdx == -1) return@forEach
            val key = line.substring(0, eqIdx)
            val value = line.substring(eqIdx + 1)

            when (section) {
                "clusters" -> {
                    curCluster = parseClusterEntry(key, value, curCluster, clusters)
                }
                "zones" -> {
                    curZone = parseZoneEntry(key, value, curZone, zones)
                }
                "schedulers" -> {
                    curScheduler = parseSchedulerEntry(key, value, curScheduler, schedulers)
                }
                else -> {
                    when (key) {
                        "kernel_release" -> kernelRelease = value
                        "mem_total_kb" -> memTotalKb = value.toLongOrNull() ?: 0L
                        "mem_available_kb" -> memAvailableKb = value.toLongOrNull() ?: 0L
                        "swap_total_kb" -> swapTotalKb = value.toLongOrNull() ?: 0L
                        "swap_free_kb" -> swapFreeKb = value.toLongOrNull() ?: 0L
                        "load_avg_1min" -> load1 = value.toDoubleOrNull() ?: 0.0
                        "load_avg_5min" -> load5 = value.toDoubleOrNull() ?: 0.0
                        "load_avg_15min" -> load15 = value.toDoubleOrNull() ?: 0.0
                        "gpu_detected" -> gpuDetected = value == "1"
                        "gpu_device" -> gpuDevice = value
                    }
                }
            }
        }

        curCluster?.let { clusters.add(it.build()) }
        curZone?.let { zones.add(it.build()) }
        curScheduler?.let { schedulers.add(it.build()) }

        return DeviceSnapshot(
            kernelRelease = kernelRelease,
            memTotalKb = memTotalKb,
            memAvailableKb = memAvailableKb,
            swapTotalKb = swapTotalKb,
            swapFreeKb = swapFreeKb,
            loadAvg1Min = load1,
            loadAvg5Min = load5,
            loadAvg15Min = load15,
            gpuDetected = gpuDetected,
            gpuDevice = gpuDevice,
            cpuClusters = clusters,
            thermalZones = zones,
            ioSchedulers = schedulers,
        )
    }

    internal fun parseCpuClusters(s: String): List<CpuClusterInfo> {
        val clusters = mutableListOf<CpuClusterInfo>()
        var cur: CpuClusterBuilder? = null
        s.lines().forEach { line ->
            if (line.isBlank() || line.startsWith("cluster_count=")) return@forEach
            val eqIdx = line.indexOf('=')
            if (eqIdx == -1) return@forEach
            cur = parseClusterEntry(
                line.substring(0, eqIdx),
                line.substring(eqIdx + 1),
                cur,
                clusters
            )
        }
        cur?.let { clusters.add(it.build()) }
        return clusters
    }

    internal fun parseThermalZones(s: String): List<ThermalZoneInfo> {
        val zones = mutableListOf<ThermalZoneInfo>()
        var cur: ThermalZoneBuilder? = null
        s.lines().forEach { line ->
            if (line.isBlank() || line.startsWith("zone_count=")) return@forEach
            val eqIdx = line.indexOf('=')
            if (eqIdx == -1) return@forEach
            cur = parseZoneEntry(
                line.substring(0, eqIdx),
                line.substring(eqIdx + 1),
                cur,
                zones
            )
        }
        cur?.let { zones.add(it.build()) }
        return zones
    }

    internal fun parseIoSchedulers(s: String): List<IoSchedulerInfo> {
        val schedulers = mutableListOf<IoSchedulerInfo>()
        var cur: IoSchedulerBuilder? = null
        s.lines().forEach { line ->
            if (line.isBlank() || line.startsWith("scheduler_count=")) return@forEach
            val eqIdx = line.indexOf('=')
            if (eqIdx == -1) return@forEach
            cur = parseSchedulerEntry(
                line.substring(0, eqIdx),
                line.substring(eqIdx + 1),
                cur,
                schedulers
            )
        }
        cur?.let { schedulers.add(it.build()) }
        return schedulers
    }

    private fun parseClusterEntry(
        key: String,
        value: String,
        current: CpuClusterBuilder?,
        out: MutableList<CpuClusterInfo>
    ): CpuClusterBuilder? {
        if (!key.startsWith("cluster_") || key == "cluster_count") return current
        val rest = key.removePrefix("cluster_")
        val sep = rest.indexOf('_')
        if (sep <= 0) return current
        val idx = rest.substring(0, sep).toIntOrNull() ?: return current
        val field = rest.substring(sep + 1)

        var cur = current
        if (cur == null || cur.index != idx) {
            cur?.let { out.add(it.build()) }
            cur = CpuClusterBuilder(idx)
        }
        when (field) {
            "governor" -> cur.governor = value
            "cur_freq_khz" -> cur.curFreqKhz = value.toLongOrNull() ?: 0L
            "min_freq_khz" -> cur.minFreqKhz = value.toLongOrNull() ?: 0L
            "max_freq_khz" -> cur.maxFreqKhz = value.toLongOrNull() ?: 0L
            "cpus" -> cur.cpus = value.split(",").mapNotNull { it.trim().toIntOrNull() }
            "available_governors" -> cur.availableGovernors = NodeValidator.parseStringList(value)
            "available_freqs_khz" -> cur.availableFreqsKhz = NodeValidator.parseLongList(value)
        }
        return cur
    }

    private fun parseZoneEntry(
        key: String,
        value: String,
        current: ThermalZoneBuilder?,
        out: MutableList<ThermalZoneInfo>
    ): ThermalZoneBuilder? {
        if (!key.startsWith("zone_") || key == "zone_count") return current
        val rest = key.removePrefix("zone_")
        val sep = rest.indexOf('_')
        if (sep <= 0) return current
        val idx = rest.substring(0, sep).toIntOrNull() ?: return current
        val field = rest.substring(sep + 1)

        var cur = current
        if (cur == null || cur.index != idx) {
            cur?.let { out.add(it.build()) }
            cur = ThermalZoneBuilder(idx)
        }
        when (field) {
            "id" -> cur.zoneId = value.toIntOrNull() ?: idx
            "type" -> cur.type = value
            "temp_millic" -> cur.tempMillic = value.toLongOrNull() ?: 0L
            "has_temp" -> cur.hasTemp = value == "1"
        }
        return cur
    }

    private fun parseSchedulerEntry(
        key: String,
        value: String,
        current: IoSchedulerBuilder?,
        out: MutableList<IoSchedulerInfo>
    ): IoSchedulerBuilder? {
        if (!key.startsWith("scheduler_") || key == "scheduler_count") return current
        val rest = key.removePrefix("scheduler_")
        val sep = rest.indexOf('_')
        if (sep <= 0) return current
        val idx = rest.substring(0, sep).toIntOrNull() ?: return current
        val field = rest.substring(sep + 1)

        var cur = current
        if (cur == null || cur.index != idx) {
            cur?.let { out.add(it.build()) }
            cur = IoSchedulerBuilder(idx)
        }
        when (field) {
            "device" -> cur.device = value
            "current" -> cur.currentScheduler = value
            "available" -> cur.availableSchedulers = NodeValidator.parseStringList(value)
        }
        return cur
    }

    private class CpuClusterBuilder(val index: Int) {
        var cpus: List<Int> = emptyList()
        var governor = ""
        var curFreqKhz = 0L
        var minFreqKhz = 0L
        var maxFreqKhz = 0L
        var availableGovernors: List<String> = emptyList()
        var availableFreqsKhz: List<Long> = emptyList()
        fun build() = CpuClusterInfo(
            cpus,
            governor,
            curFreqKhz,
            minFreqKhz,
            maxFreqKhz,
            availableGovernors,
            availableFreqsKhz
        )
    }

    private class ThermalZoneBuilder(val index: Int) {
        var zoneId: Int = index
        var type = ""
        var tempMillic = 0L
        var hasTemp = false
        fun build() = ThermalZoneInfo(zoneId, type, tempMillic, hasTemp)
    }

    private class IoSchedulerBuilder(val index: Int) {
        var device = ""
        var currentScheduler = ""
        var availableSchedulers: List<String> = emptyList()
        fun build() = IoSchedulerInfo(device, currentScheduler, availableSchedulers)
    }
}
