package com.pikoforge.vexel.core.memory

import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.capability.CapabilityLevel
import com.pikoforge.vexel.core.capability.CapabilityRepository
import kotlinx.coroutines.Dispatchers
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

data class ZramSnapshot(
    val configured: Boolean,
    val readable: Boolean,
    val diskSizeBytes: Long,
    val origDataBytes: Long,
    val comprDataBytes: Long,
    val memUsedBytes: Long,
    val activeAlgorithm: String?,
    val availableAlgorithms: List<String>
) {
    val usedRatio: Float
        get() = if (diskSizeBytes > 0L) (origDataBytes.toDouble() / diskSizeBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

    val compressionRatio: Double?
        get() = if (comprDataBytes > 0L && origDataBytes > 0L) origDataBytes.toDouble() / comprDataBytes.toDouble() else null
}

data class VmParamsSnapshot(
    val swappiness: Int?,
    val vfsCachePressure: Int?,
    val overcommitMemory: Int?,
    val dirtyRatio: Int?,
    val dirtyBackgroundRatio: Int?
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
    val vmParams: VmParamsSnapshot
) {
    val ramUsedKb: Long
        get() = (memTotalKb - memAvailableKb).coerceAtLeast(0L)

    val ramRatio: Float
        get() = if (memTotalKb > 0L) (ramUsedKb.toDouble() / memTotalKb.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

    val zramRatio: Float
        get() = if (zram.configured && zram.readable) zram.usedRatio else 0f

    val swapRatio: Float
        get() = when {
            swapSplitAvailable && nonZramSwapTotalKb > 0L ->
                (nonZramSwapUsedKb.toDouble() / nonZramSwapTotalKb.toDouble()).toFloat().coerceIn(0f, 1f)
            !swapSplitAvailable && swapTotalKb > 0L ->
                ((swapTotalKb - swapFreeKb).coerceAtLeast(0L).toDouble() / swapTotalKb.toDouble()).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }

    val displayedSwapUsedKb: Long
        get() = if (swapSplitAvailable) nonZramSwapUsedKb else (swapTotalKb - swapFreeKb).coerceAtLeast(0L)

    val displayedSwapTotalKb: Long
        get() = if (swapSplitAvailable) nonZramSwapTotalKb else swapTotalKb
}

/**
 * Pengelola pembacaan anti double-count RAM / ZRAM / Swap serta tuning sysctl ber-allowlist.
 */
class MemoryTuningController(
    private val rootShell: RootShell,
    private val capabilityRepository: CapabilityRepository
) {
    private val wsRegex = Regex("\\s+")
    private val memLineRegex = Regex("^([A-Za-z()_]+):\\s+(\\d+)\\s+kB")

    fun sample(): MemoryOverviewSnapshot {
        val allowRoot = capabilityRepository.current.level == CapabilityLevel.ROOT_READY
        val memMap = LinkedHashMap<String, Long>()
        val memText = readProbeFirst("/proc/meminfo", allowRoot).orEmpty()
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

        // ZRAM
        val diskText = readProbeFirst("/sys/block/zram0/disksize", allowRoot)
        val diskBytes = diskText?.trim()?.toLongOrNull() ?: 0L
        val mmStatText = readProbeFirst("/sys/block/zram0/mm_stat", allowRoot)
        val mmTokens = mmStatText?.trim()?.split(wsRegex)?.mapNotNull { it.toLongOrNull() }.orEmpty()
        val compAlgoRaw = readProbeFirst("/sys/block/zram0/comp_algorithm", allowRoot)
        val (activeAlgo, availAlgos) = parseCompAlgorithm(compAlgoRaw)

        val zram = ZramSnapshot(
            configured = diskBytes > 0L,
            readable = mmTokens.size >= 3 || diskText != null,
            diskSizeBytes = diskBytes,
            origDataBytes = mmTokens.getOrElse(0) { 0L },
            comprDataBytes = mmTokens.getOrElse(1) { 0L },
            memUsedBytes = mmTokens.getOrElse(2) { 0L },
            activeAlgorithm = activeAlgo,
            availableAlgorithms = availAlgos
        )

        // /proc/swaps separation (anti double-count between ZRAM and swapfile/partition)
        val swapsRaw = readProbeFirst("/proc/swaps", allowRoot)
        val swapEntries = mutableListOf<SwapEntry>()
        if (!swapsRaw.isNullOrBlank()) {
            swapsRaw.lineSequence().drop(1).forEach { line ->
                val parts = line.trim().split(wsRegex)
                if (parts.size < 5) return@forEach
                val sizeKb = parts[2].toLongOrNull() ?: return@forEach
                val usedKb = parts[3].toLongOrNull() ?: return@forEach
                val prio = parts[4].toIntOrNull() ?: 0
                val isZram = parts[0].contains("zram", ignoreCase = true)
                swapEntries.add(SwapEntry(parts[0], parts[1], sizeKb, usedKb, prio, isZram))
            }
        }
        val splitAvailable = swapEntries.isNotEmpty()
        val nonZramEntries = swapEntries.filterNot { it.isZram }
        val nonZramTotal = nonZramEntries.sumOf { it.sizeKb }
        val nonZramUsed = nonZramEntries.sumOf { it.usedKb }

        // VM parameters
        val vmParams = VmParamsSnapshot(
            swappiness = readProbeFirst("/proc/sys/vm/swappiness", allowRoot)?.trim()?.toIntOrNull(),
            vfsCachePressure = readProbeFirst("/proc/sys/vm/vfs_cache_pressure", allowRoot)?.trim()?.toIntOrNull(),
            overcommitMemory = readProbeFirst("/proc/sys/vm/overcommit_memory", allowRoot)?.trim()?.toIntOrNull(),
            dirtyRatio = readProbeFirst("/proc/sys/vm/dirty_ratio", allowRoot)?.trim()?.toIntOrNull(),
            dirtyBackgroundRatio = readProbeFirst("/proc/sys/vm/dirty_background_ratio", allowRoot)?.trim()?.toIntOrNull()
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
            swapSplitAvailable = splitAvailable,
            vmParams = vmParams
        )
    }

    suspend fun writeVmInt(path: String, value: Int, minVal: Int, maxVal: Int): TweakResult =
        withContext(Dispatchers.IO) {
            val clamped = value.coerceIn(minVal, maxVal)
            rootShell.writeAllowlistedVmNode(path, clamped.toString())
        }

    suspend fun writeZramAlgorithm(algorithm: String, allowed: List<String>): TweakResult =
        withContext(Dispatchers.IO) {
            if (algorithm !in allowed) {
                return@withContext TweakResult.Unsupported("/sys/block/zram0/comp_algorithm", "Algoritma tidak didukung kernel")
            }
            rootShell.writeAllowlistedVmNode("/sys/block/zram0/comp_algorithm", algorithm)
        }

    suspend fun dropPageCache(): TweakResult = withContext(Dispatchers.IO) {
        rootShell.dropPageCache()
    }

    private fun readProbeFirst(path: String, allowRoot: Boolean): String? {
        try {
            val f = File(path)
            if (f.exists() && f.canRead()) {
                val txt = f.readText(Charsets.UTF_8).trim()
                if (txt.isNotEmpty()) return txt
            }
        } catch (_: Exception) {
            // Fallback to root shell
        }
        if (allowRoot) {
            val q = RootShell.shellQuote(path) ?: return null
            val out = rootShell.runTrustedBatchWithTimeout("cat $q 2>/dev/null", 2L)
            if (!out.isNullOrBlank()) return out.trim()
        }
        return null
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
}
