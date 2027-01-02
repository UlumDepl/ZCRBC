package com.pikoforge.vexel.core.memory

import android.system.Os
import android.system.OsConstants
import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.capability.CapabilityLevel
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.capability.WorkingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

data class SwapEntry(
    val path: String,
    val type: String,
    val sizeKb: Long,
    val usedKb: Long,
    val priority: Int,
    val isZram: Boolean
)

data class SwapIoSnapshot(
    val pswpinPages: Long = 0L,
    val pswpoutPages: Long = 0L,
    val pageSizeBytes: Long = 4096L
) {
    val readBytes: Long get() = pswpinPages * pageSizeBytes
    val writeBytes: Long get() = pswpoutPages * pageSizeBytes
}

data class ZramSnapshot(
    val configured: Boolean,
    val readable: Boolean,
    val diskSizeBytes: Long,
    val origDataBytes: Long,
    val comprDataBytes: Long,
    val memUsedBytes: Long,
    val memLimitBytes: Long = 0L,
    val memUsedMaxBytes: Long = 0L,
    val samePages: Long = 0L,
    val pagesCompacted: Long = 0L,
    val hugePages: Long = 0L,
    val backingDev: String? = null,
    val bdCountBytes: Long = 0L,
    val bdReadsBytes: Long = 0L,
    val bdWritesBytes: Long = 0L,
    val activeAlgorithm: String?,
    val availableAlgorithms: List<String>
) {
    val usedRatio: Float
        get() = if (diskSizeBytes > 0L) (origDataBytes.toDouble() / diskSizeBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

    val compressionRatio: Double?
        get() = if (comprDataBytes > 0L && origDataBytes > 0L) origDataBytes.toDouble() / comprDataBytes.toDouble() else null

    val compressedPercent: Double?
        get() = if (origDataBytes > 0L && comprDataBytes >= 0L) (comprDataBytes.toDouble() / origDataBytes.toDouble()) * 100.0 else null
}

data class VmParamsSnapshot(
    val swappiness: Int?,
    val vfsCachePressure: Int?,
    val overcommitMemory: Int?,
    val dirtyRatio: Int?,
    val dirtyBackgroundRatio: Int?,
    val watermarkScaleFactor: Int? = null,
    val extraFreeKbytes: Int? = null
)

data class MemInfoEntry(
    val key: String,
    val valueKb: Long,
    val rawUnit: String = "kB"
)

data class MemoryOverviewSnapshot(
    val memTotalKb: Long,
    val memAvailableKb: Long,
    val memFreeKb: Long,
    val cachedKb: Long,
    val buffersKb: Long,
    val swapTotalKb: Long,
    val swapFreeKb: Long,
    val swapCachedKb: Long,
    val dirtyKb: Long,
    val zram: ZramSnapshot,
    val swapEntries: List<SwapEntry>,
    val nonZramSwapTotalKb: Long,
    val nonZramSwapUsedKb: Long,
    val swapSplitAvailable: Boolean,
    val swapReadable: Boolean = swapSplitAvailable,
    val vmParams: VmParamsSnapshot,
    val memInfoEntries: List<MemInfoEntry> = emptyList(),
    val swapIo: SwapIoSnapshot = SwapIoSnapshot()
) {
    val ramUsedKb: Long
        get() = (memTotalKb - memAvailableKb).coerceAtLeast(0L)

    val ramRatio: Float
        get() = if (memTotalKb > 0L) (ramUsedKb.toDouble() / memTotalKb.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

    val zramRatio: Float
        get() = if (zram.configured && zram.readable) zram.usedRatio else 0f

    /** Only report non-ZRAM swap when /proc/swaps was actually readable; never copy /proc/meminfo combined totals. */
    val swapRatio: Float
        get() = if (swapReadable && nonZramSwapTotalKb > 0L) {
            (nonZramSwapUsedKb.toDouble() / nonZramSwapTotalKb.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

    val displayedSwapUsedKb: Long
        get() = if (swapReadable) nonZramSwapUsedKb else 0L

    val displayedSwapTotalKb: Long
        get() = if (swapReadable) nonZramSwapTotalKb else 0L
}

/**
 * Pengelola pembacaan anti double-count RAM / ZRAM / Swap serta tuning sysctl ber-allowlist.
 */
class MemoryTuningController(
    private val rootShell: RootShell,
    private val shizukuBridge: ShizukuBridge,
    private val capabilityRepository: CapabilityRepository
) {
    private val wsRegex = Regex("\\s+")
    private val memLineRegex = Regex("^([A-Za-z()_]+):\\s+(\\d+)\\s+kB")

    private val kernelPageSizeBytes: Long = try {
        Os.sysconf(OsConstants._SC_PAGESIZE).takeIf { it > 0L } ?: 4096L
    } catch (_: Exception) {
        4096L
    }

    private val _sampleFlow = MutableStateFlow<MemoryOverviewSnapshot?>(null)
    val sampleFlow: StateFlow<MemoryOverviewSnapshot?> = _sampleFlow.asStateFlow()

    /** Ambil sampel terbaru di Dispatchers.IO dan perbarui sampleFlow (tanpa background loop permanen). */
    suspend fun refreshNow(): MemoryOverviewSnapshot = withContext(Dispatchers.IO) {
        sample().also { _sampleFlow.value = it }
    }

    fun sample(): MemoryOverviewSnapshot {
        val mode = capabilityRepository.current.workingMode
        val allowRoot = mode != WorkingMode.BASIC
        val batchMap: Map<String, String> = when {
            !allowRoot -> emptyMap()
            shizukuBridge.isDaemonBound() -> {
                val raw = shizukuBridge.runAllowedDaemonCommand("batch_read_memory", "ok")
                if (!raw.isNullOrBlank() && !raw.startsWith("error=")) RootShell.parseBatchKeyValues(raw) else emptyMap()
            }
            mode == WorkingMode.ROOT_SU -> rootShell.readBatchKeyValues(MEMORY_BATCH_PATHS, 2L)
            else -> emptyMap()
        }

        fun readFast(path: String): String? {
            try {
                val f = File(path)
                if (f.exists() && f.canRead()) {
                    val txt = f.readText(Charsets.UTF_8).trim()
                    if (txt.isNotEmpty()) return txt
                }
            } catch (_: Exception) {
                // Fall through to batch snapshot
            }
            return batchMap[path]?.trim()?.takeIf { it.isNotEmpty() }
        }

        val memMap = LinkedHashMap<String, Long>()
        val memText = readFast("/proc/meminfo").orEmpty()
        memText.lineSequence().forEach { line ->
            val m = memLineRegex.matchEntire(line.trim()) ?: return@forEach
            memMap[m.groupValues[1]] = m.groupValues[2].toLongOrNull() ?: 0L
        }

        val memTotalKb = memMap["MemTotal"] ?: 0L
        val memFreeKb = memMap["MemFree"] ?: 0L
        val memAvailKb = memMap["MemAvailable"] ?: memFreeKb
        val cachedKb = memMap["Cached"] ?: 0L
        val buffersKb = memMap["Buffers"] ?: 0L
        val swapTotalKb = memMap["SwapTotal"] ?: 0L
        val swapFreeKb = memMap["SwapFree"] ?: 0L
        val swapCachedKb = memMap["SwapCached"] ?: 0L
        val dirtyKb = memMap["Dirty"] ?: 0L

        // ZRAM (supports kernel 4.14+ mm_stat + backing_dev + bd_stat)
        val diskText = readFast("/sys/block/zram0/disksize")
        val diskBytes = diskText?.trim()?.toLongOrNull() ?: 0L
        val mmStatText = readFast("/sys/block/zram0/mm_stat")
        val mmTokens = mmStatText?.trim()?.split(wsRegex)?.mapNotNull { it.toLongOrNull() }.orEmpty()
        val compAlgoRaw = readFast("/sys/block/zram0/comp_algorithm")
        val (activeAlgo, availAlgos) = parseCompAlgorithm(compAlgoRaw)
        val backingDev = readFast("/sys/block/zram0/backing_dev")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("none", ignoreCase = true) }
        val bdStatRaw = readFast("/sys/block/zram0/bd_stat")
        val bdTokens = bdStatRaw?.trim()?.split(wsRegex)?.mapNotNull { it.toLongOrNull() }.orEmpty()

        val zram = ZramSnapshot(
            configured = diskBytes > 0L,
            readable = mmTokens.size >= 3 || diskText != null,
            diskSizeBytes = diskBytes,
            origDataBytes = mmTokens.getOrElse(0) { 0L },
            comprDataBytes = mmTokens.getOrElse(1) { 0L },
            memUsedBytes = mmTokens.getOrElse(2) { 0L },
            memLimitBytes = mmTokens.getOrElse(3) { 0L },
            memUsedMaxBytes = mmTokens.getOrElse(4) { 0L },
            samePages = mmTokens.getOrElse(5) { 0L },
            pagesCompacted = mmTokens.getOrElse(6) { 0L },
            hugePages = mmTokens.getOrElse(7) { 0L },
            backingDev = backingDev,
            bdCountBytes = bdTokens.getOrElse(0) { 0L } * kernelPageSizeBytes,
            bdReadsBytes = bdTokens.getOrElse(1) { 0L } * kernelPageSizeBytes,
            bdWritesBytes = bdTokens.getOrElse(2) { 0L } * kernelPageSizeBytes,
            activeAlgorithm = activeAlgo,
            availableAlgorithms = availAlgos
        )

        // /proc/swaps separation: exclude /dev/block/zram* so ZRAM is never double-counted as Swap.
        // If /proc/swaps is unreadable (e.g. Basic mode), swapReadable=false and Swap stays Restricted/--.
        val swapsRaw = readFast("/proc/swaps")
        val swapReadable = !swapsRaw.isNullOrBlank() && swapsRaw.lineSequence().firstOrNull()?.contains("Filename") == true
        val swapEntries = mutableListOf<SwapEntry>()
        if (swapReadable && swapsRaw != null) {
            swapsRaw.lineSequence().drop(1).forEach { line ->
                val parts = line.trim().split(wsRegex)
                if (parts.size < 5) return@forEach
                val sizeKb = parts[2].toLongOrNull() ?: return@forEach
                val usedKb = parts[3].toLongOrNull() ?: return@forEach
                val prio = parts[4].toIntOrNull() ?: 0
                val isZram = parts[0].startsWith("/dev/block/zram") || parts[0].contains("zram", ignoreCase = true)
                swapEntries.add(SwapEntry(parts[0], parts[1], sizeKb, usedKb, prio, isZram))
            }
        }
        val nonZramEntries = swapEntries.filterNot { it.isZram }
        val nonZramTotal = nonZramEntries.sumOf { it.sizeKb }
        val nonZramUsed = nonZramEntries.sumOf { it.usedKb }

        // VM parameters
        val vmParams = VmParamsSnapshot(
            swappiness = readFast("/proc/sys/vm/swappiness")?.trim()?.toIntOrNull(),
            vfsCachePressure = readFast("/proc/sys/vm/vfs_cache_pressure")?.trim()?.toIntOrNull(),
            overcommitMemory = readFast("/proc/sys/vm/overcommit_memory")?.trim()?.toIntOrNull(),
            dirtyRatio = readFast("/proc/sys/vm/dirty_ratio")?.trim()?.toIntOrNull(),
            dirtyBackgroundRatio = readFast("/proc/sys/vm/dirty_background_ratio")?.trim()?.toIntOrNull(),
            watermarkScaleFactor = readFast("/proc/sys/vm/watermark_scale_factor")?.trim()?.toIntOrNull(),
            extraFreeKbytes = readFast("/proc/sys/vm/extra_free_kbytes")?.trim()?.toIntOrNull()
        )

        // /proc/vmstat swap I/O counters
        var pswpin = 0L
        var pswpout = 0L
        val vmstatRaw = readFast("/proc/vmstat")
        vmstatRaw?.lineSequence()?.forEach { line ->
            val parts = line.trim().split(wsRegex)
            if (parts.size >= 2) {
                when (parts[0]) {
                    "pswpin" -> pswpin = parts[1].toLongOrNull() ?: 0L
                    "pswpout" -> pswpout = parts[1].toLongOrNull() ?: 0L
                }
            }
        }

        val memInfoEntries = memMap.map { (key, value) ->
            MemInfoEntry(key, value, "kB")
        }.toList()

        val swapIo = SwapIoSnapshot(
            pswpinPages = pswpin,
            pswpoutPages = pswpout,
            pageSizeBytes = this.kernelPageSizeBytes
        )

        return MemoryOverviewSnapshot(
            memTotalKb = memTotalKb,
            memAvailableKb = memAvailKb,
            memFreeKb = memFreeKb,
            cachedKb = cachedKb,
            buffersKb = buffersKb,
            swapTotalKb = swapTotalKb,
            swapFreeKb = swapFreeKb,
            swapCachedKb = swapCachedKb,
            dirtyKb = dirtyKb,
            zram = zram,
            swapEntries = swapEntries,
            nonZramSwapTotalKb = nonZramTotal,
            nonZramSwapUsedKb = nonZramUsed,
            swapSplitAvailable = swapReadable,
            swapReadable = swapReadable,
            vmParams = vmParams,
            memInfoEntries = memInfoEntries,
            swapIo = swapIo
        )
    }

    private fun ensureRootWrite(): TweakResult? {
        val mode = capabilityRepository.current.workingMode
        return if (mode == WorkingMode.ROOT_SU || mode == WorkingMode.SHIZUKU_ROOT) {
            null
        } else {
            TweakResult.Unsupported("memory", "Requires UID 0")
        }
    }

    suspend fun writeVmInt(path: String, value: Int, minVal: Int, maxVal: Int): TweakResult =
        withContext(Dispatchers.IO) {
            ensureRootWrite()?.let { return@withContext it }
            val clamped = value.coerceIn(minVal, maxVal)
            if (capabilityRepository.current.workingMode == WorkingMode.SHIZUKU_ROOT) {
                val resp = shizukuBridge.runAllowedDaemonCommandSuspend("write_vm_node", "$path=$clamped", 3_000L)
                    ?: return@withContext TweakResult.RootUnavailable
                if (resp.startsWith("error=")) {
                    TweakResult.IoError(path, resp.removePrefix("error="))
                } else {
                    TweakResult.Success(resp.ifBlank { clamped.toString() })
                }
            } else {
                rootShell.writeAllowlistedVmNode(path, clamped.toString())
            }
        }

    suspend fun writeZramAlgorithm(algorithm: String, allowed: List<String>): TweakResult =
        withContext(Dispatchers.IO) {
            ensureRootWrite()?.let { return@withContext it }
            if (algorithm !in allowed) {
                return@withContext TweakResult.Unsupported("/sys/block/zram0/comp_algorithm", "Algorithm not supported by kernel")
            }
            if (capabilityRepository.current.workingMode == WorkingMode.SHIZUKU_ROOT) {
                val resp = shizukuBridge.runAllowedDaemonCommandSuspend("write_vm_node", "/sys/block/zram0/comp_algorithm=$algorithm", 3_000L)
                    ?: return@withContext TweakResult.RootUnavailable
                if (resp.startsWith("error=")) TweakResult.IoError("zram", resp.removePrefix("error="))
                else TweakResult.Success(resp.ifBlank { algorithm })
            } else {
                rootShell.writeAllowlistedVmNode("/sys/block/zram0/comp_algorithm", algorithm)
            }
        }

    suspend fun dropPageCache(): TweakResult = withContext(Dispatchers.IO) {
        ensureRootWrite()?.let { return@withContext it }
        if (capabilityRepository.current.workingMode == WorkingMode.SHIZUKU_ROOT) {
            val resp = shizukuBridge.runAllowedDaemonCommandSuspend("drop_page_cache", "ok", 6_000L)
                ?: return@withContext TweakResult.RootUnavailable
            if (resp.startsWith("error=")) TweakResult.IoError("drop_caches", resp.removePrefix("error="))
            else TweakResult.Success("Page cache cleared")
        } else {
            rootShell.dropPageCache()
        }
    }

    suspend fun createSwapfile(sizeMb: Long): TweakResult = withContext(Dispatchers.IO) {
        ensureRootWrite()?.let { return@withContext it }
        val res = if (capabilityRepository.current.workingMode == WorkingMode.SHIZUKU_ROOT) {
            val resp = shizukuBridge.runAllowedDaemonCommandSuspend("create_swapfile", sizeMb.toString(), 60_000L)
            when {
                resp == null -> TweakResult.RootUnavailable
                resp.startsWith("error=") -> TweakResult.IoError("/data/swapfile", resp.removePrefix("error="))
                else -> TweakResult.Success("Swapfile $sizeMb MiB active")
            }
        } else {
            rootShell.createSwapfile(sizeMb)
        }
        _sampleFlow.value = sample()
        res
    }

    suspend fun removeSwapfile(): TweakResult = withContext(Dispatchers.IO) {
        ensureRootWrite()?.let { return@withContext it }
        val res = if (capabilityRepository.current.workingMode == WorkingMode.SHIZUKU_ROOT) {
            val resp = shizukuBridge.runAllowedDaemonCommandSuspend("remove_swapfile", "ok", 20_000L)
            when {
                resp == null -> TweakResult.RootUnavailable
                resp.startsWith("error=") -> TweakResult.IoError("/data/swapfile", resp.removePrefix("error="))
                else -> TweakResult.Success("Swapfile removed")
            }
        } else {
            rootShell.removeSwapfile()
        }
        _sampleFlow.value = sample()
        res
    }

    suspend fun applyZramConfig(sizeBytes: Long, algorithm: String?): TweakResult =
        withContext(Dispatchers.IO) {
            ensureRootWrite()?.let { return@withContext it }
            val res = if (capabilityRepository.current.workingMode == WorkingMode.SHIZUKU_ROOT) {
                val arg = "$sizeBytes|${algorithm.orEmpty().trim()}"
                val resp = shizukuBridge.runAllowedDaemonCommandSuspend("apply_zram", arg, 25_000L)
                when {
                    resp == null -> TweakResult.RootUnavailable
                    resp.startsWith("error=") -> TweakResult.IoError("/sys/block/zram0", resp.removePrefix("error="))
                    else -> TweakResult.Success(if (sizeBytes == 0L) "ZRAM disabled" else "ZRAM applied")
                }
            } else {
                rootShell.applyZramConfig(sizeBytes, algorithm)
            }
            _sampleFlow.value = sample()
            res
        }

    suspend fun readOemRamExpandSizeMb(): Int? = withContext(Dispatchers.IO) {
        val raw = when (capabilityRepository.current.workingMode) {
            WorkingMode.SHIZUKU_ADB, WorkingMode.SHIZUKU_ROOT ->
                shizukuBridge.runAllowedDaemonCommandSuspend("get_ram_expand_size", "ok", 3_000L)
            WorkingMode.ROOT_SU ->
                rootShell.runTrustedBatchWithTimeout("settings get global ram_expand_size", 2L)
            WorkingMode.BASIC -> null
        }?.trim()
        raw?.toIntOrNull()?.takeIf { it in 0..16384 }
    }

    suspend fun setOemRamExpandSizeMb(sizeMb: Int): TweakResult = withContext(Dispatchers.IO) {
        if (sizeMb !in 0..16384) {
            return@withContext TweakResult.InvalidValue("ram_expand_size", sizeMb.toString(), "Size out of range")
        }
        when (capabilityRepository.current.workingMode) {
            WorkingMode.BASIC -> TweakResult.RootUnavailable
            WorkingMode.SHIZUKU_ADB, WorkingMode.SHIZUKU_ROOT -> {
                val resp = shizukuBridge.runAllowedDaemonCommandSuspend("set_ram_expand_size", sizeMb.toString(), 4_000L)
                    ?: return@withContext TweakResult.RootUnavailable
                if (resp.startsWith("error=")) {
                    TweakResult.Unsupported("ram_expand_size", resp)
                } else {
                    TweakResult.Success("RAM Expansion set to $sizeMb MiB · restart required")
                }
            }
            WorkingMode.ROOT_SU -> rootShell.runTrustedBatchWithTimeout(
                "settings put global ram_expand_size $sizeMb",
                3L
            )?.let { TweakResult.Success("RAM Expansion set to $sizeMb MiB · restart required") }
                ?: TweakResult.Unsupported("ram_expand_size", "OEM setting rejected")
        }
    }

    private fun parseCompAlgorithm(raw: String?): Pair<String?, List<String>> {
        if (raw.isNullOrBlank()) return null to emptyList()
        var active: String? = null
        val list = mutableListOf<String>()
        raw.trim().split(wsRegex).forEach { tok ->
            val cleaned = tok.trim()
            if (cleaned.isEmpty()) return@forEach
            if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
                val name = cleaned.substring(1, cleaned.length - 1)
                active = name
                list.add(name)
            } else {
                list.add(cleaned)
            }
        }
        return active to list.distinct()
    }

    companion object {
        private val MEMORY_BATCH_PATHS = listOf(
            "/proc/meminfo",
            "/proc/swaps",
            "/proc/vmstat",
            "/sys/block/zram0/disksize",
            "/sys/block/zram0/mm_stat",
            "/sys/block/zram0/comp_algorithm",
            "/sys/block/zram0/backing_dev",
            "/sys/block/zram0/bd_stat",
            "/proc/sys/vm/swappiness",
            "/proc/sys/vm/vfs_cache_pressure",
            "/proc/sys/vm/overcommit_memory",
            "/proc/sys/vm/dirty_ratio",
            "/proc/sys/vm/dirty_background_ratio",
            "/proc/sys/vm/watermark_scale_factor",
            "/proc/sys/vm/extra_free_kbytes"
        )

        fun formatBinaryMiB(bytes: Long): String {
            val mib = bytes.toDouble() / (1024.0 * 1024.0)
            return if (mib >= 1024.0) {
                String.format(java.util.Locale.US, "%.2f GiB", mib / 1024.0)
            } else {
                String.format(java.util.Locale.US, "%.0f MiB", mib)
            }
        }

        fun formatBinaryKb(kb: Long): String = formatBinaryMiB(kb * 1024L)
    }
}
