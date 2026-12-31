package com.pikoforge.vexel.core

import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class CoreCpu(
    val index: Int,
    val percent: Double,
    val curKhz: Long = 0L,
    val minKhz: Long = 0L,
    val maxKhz: Long = 0L
)

data class ProcCpu(
    val pid: Int,
    val name: String,
    val percent: Double
)

data class MemInfo(
    val totalKb: Long,
    val freeKb: Long,
    val availableKb: Long,
    val bufferCacheKb: Long,
    val swapTotalKb: Long,
    val swapFreeKb: Long,
    val swapCachedKb: Long,
    val dirtyKb: Long
)

data class SwapInfo(
    val totalKb: Long,
    val usedKb: Long,
    val freeKb: Long,
    val devices: List<String>
)

data class GovernorInfo(
    val governor: String,
    val available: List<String>,
    val minKhz: Long,
    val maxKhz: Long
)

data class TopologyInfo(
    val coreCount: Int,
    val clusterSizes: List<Int>
)

/**
 * Pembaca /proc stat untuk per-core, proses, memori, swap, dan governor.
 * Semua fungsi murni data, tanpa eksekusi perintah yang dipercaya.
 */
object MonitorData {

    private val lock = ReentrantLock()
    private val coreTicks = LinkedHashMap<Int, Long>()
    private val coreIdle = LinkedHashMap<Int, Long>()
    private val procTicks = LinkedHashMap<Int, Long>()
    private var lastCoreClock = 0L
    private var lastProcClock = 0L
    private var primedCores = false
    private var primedProcs = false

    private val statRegex = Regex("\\s+")
    private val cpuLineRegex = Regex("^cpu(\\d+)\\s+(.*)$")
    private val memLineRegex = Regex("^([A-Za-z()]+):\\s+(\\d+)\\s+kB")

    /** Sampel beban per-core. Kosong pada sampel pertama. */
    fun sampleCores(freqKhz: Map<String, Long> = emptyMap()): List<CoreCpu> = lock.withLock {
        val now = System.nanoTime()
        val totals = LinkedHashMap<Int, Long>()
        val idles = LinkedHashMap<Int, Long>()
        File("/proc/stat").readLinesOrEmpty().forEach { line ->
            val match = cpuLineRegex.matchEntire(line) ?: return@forEach
            val index = match.groupValues[1].toIntOrNull() ?: return@forEach
            val values = match.groupValues[2].split(statRegex).mapNotNull { it.toLongOrNull() }
            if (values.size < 8) return@forEach
            totals[index] = values.take(8).sum()
            // idle + iowait adalah field ke-4 dan ke-5 (index 3 dan 4).
            idles[index] = values[3] + values[4]
        }
        if (!primedCores || lastCoreClock == 0L) {
            coreTicks.clear(); coreTicks.putAll(totals)
            coreIdle.clear(); coreIdle.putAll(idles)
            lastCoreClock = now
            primedCores = true
            return emptyList()
        }
        val elapsedSeconds = (now - lastCoreClock) / 1_000_000_000.0
        lastCoreClock = now
        val result = totals.mapNotNull { (index, total) ->
            val prevTotal = coreTicks[index] ?: return@mapNotNull null
            val prevIdle = coreIdle[index] ?: return@mapNotNull null
            coreTicks[index] = total
            coreIdle[index] = idles[index] ?: 0L
            val totalDelta = total - prevTotal
            val idleDelta = (idles[index] ?: 0L) - prevIdle
            val percent = if (totalDelta > 0 && elapsedSeconds > 0) {
                ((totalDelta - idleDelta).toDouble() / totalDelta.toDouble()) * 100.0
            } else 0.0
            val prefix = "cpu$index/cpufreq/"
            CoreCpu(
                index = index,
                percent = percent.coerceIn(0.0, 100.0),
                curKhz = freqKhz[prefix + "scaling_cur_freq"] ?: 0L,
                minKhz = freqKhz[prefix + "scaling_min_freq"] ?: 0L,
                maxKhz = freqKhz[prefix + "scaling_max_freq"] ?: 0L
            )
        }.sortedBy { it.index }
        if (elapsedSeconds <= 0) emptyList() else result
    }

    /** Top 5 proses berdasarkan CPU, dikeluarkan pada sampel pertama. */
    fun sampleProcesses(): List<ProcCpu> = lock.withLock {
        val now = System.nanoTime()
        val ticks = LinkedHashMap<Int, Long>()
        val names = LinkedHashMap<Int, String>()
        File("/proc").listFiles { file ->
            file.isDirectory && file.name.toIntOrNull() != null
        }?.forEach { dir ->
            val pid = dir.name.toIntOrNull() ?: return@forEach
            val statText = runCatching { File(dir, "stat").readText() }.getOrNull() ?: return@forEach
            val open = statText.indexOf('(')
            val close = statText.lastIndexOf(')')
            if (open <= 0 || close <= open) return@forEach
            val comm = statText.substring(open + 1, close)
            val rest = statText.substring(close + 1).split(statRegex)
            if (rest.size < 13) return@forEach
            val utime = rest[11].toLongOrNull() ?: return@forEach
            val stime = rest[12].toLongOrNull() ?: return@forEach
            ticks[pid] = utime + stime
            val cmdline = runCatching { File(dir, "cmdline").readText() }.getOrNull()
                ?.split("\u0000")
                ?.firstOrNull()
                ?.takeIf { it.isNotBlank() }
            names[pid] = cmdline ?: comm
        }
        if (!primedProcs || lastProcClock == 0L) {
            procTicks.clear(); procTicks.putAll(ticks)
            lastProcClock = now
            primedProcs = true
            return emptyList()
        }
        val elapsedSeconds = (now - lastProcClock) / 1_000_000_000.0
        lastProcClock = now
        val ticksPerSecond = 100.0
        val result = ticks.mapNotNull { (pid, total) ->
            val prev = procTicks[pid] ?: return@mapNotNull null
            procTicks[pid] = total
            val delta = total - prev
            val percent = if (delta > 0 && elapsedSeconds > 0) {
                (delta.toDouble() / (elapsedSeconds * ticksPerSecond)) * 100.0
            } else 0.0
            ProcCpu(pid, names[pid] ?: "pid $pid", percent.coerceIn(0.0, 100.0))
        }.filter { it.percent > 0.1 }
            .sortedByDescending { it.percent }
            .take(5)
        if (elapsedSeconds <= 0) emptyList() else result
    }

    fun readMemInfo(): MemInfo {
        val values = LinkedHashMap<String, Long>()
        File("/proc/meminfo").readLinesOrEmpty().forEach { line ->
            val match = memLineRegex.matchEntire(line) ?: return@forEach
            values[match.groupValues[1]] = match.groupValues[2].toLongOrNull() ?: 0L
        }
        return MemInfo(
            totalKb = values["MemTotal"] ?: 0L,
            freeKb = values["MemFree"] ?: 0L,
            availableKb = values["MemAvailable"] ?: values["MemFree"] ?: 0L,
            bufferCacheKb = (values["Buffers"] ?: 0L) + (values["Cached"] ?: 0L),
            swapTotalKb = values["SwapTotal"] ?: 0L,
            swapFreeKb = values["SwapFree"] ?: 0L,
            swapCachedKb = values["SwapCached"] ?: 0L,
            dirtyKb = values["Dirty"] ?: 0L
        )
    }

    fun readSwapInfo(): SwapInfo {
        var total = 0L
        var used = 0L
        val devices = mutableListOf<String>()
        File("/proc/swaps").readLinesOrEmpty().drop(1).forEach { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 4) return@forEach
            val size = parts[2].toLongOrNull() ?: return@forEach
            val usedPart = parts[3].toLongOrNull() ?: return@forEach
            total += size
            used += usedPart
            devices.add(parts[0])
        }
        return SwapInfo(total, used, total - used, devices)
    }

    fun readUptimeSeconds(): Double {
        val first = File("/proc/uptime").readLinesOrEmpty().firstOrNull() ?: return 0.0
        return first.substringBefore(' ').toDoubleOrNull() ?: 0.0
    }

    fun readTopology(): TopologyInfo? {
        val clusters = LinkedHashMap<Int, Int>()
        for (index in 0..15) {
            val id = File("/sys/devices/system/cpu/cpu$index/topology/cluster_id")
                .readTextOrNull()?.trim()?.toIntOrNull() ?: continue
            clusters[id] = (clusters[id] ?: 0) + 1
        }
        if (clusters.isEmpty()) return null
        return TopologyInfo(clusters.values.sum(), clusters.values.sortedDescending())
    }

    fun readGovernor(rootShell: RootShell): GovernorInfo? {
        val base = "/sys/devices/system/cpu/cpufreq/policy0/"
        val map = rootShell.readNodes(
            listOf(
                base + "scaling_governor",
                base + "scaling_available_governors",
                base + "scaling_min_freq",
                base + "scaling_max_freq"
            )
        )
        val governor = map[base + "scaling_governor"] ?: return null
        val available = map[base + "scaling_available_governors"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        return GovernorInfo(
            governor = governor,
            available = available,
            minKhz = map[base + "scaling_min_freq"]?.toLongOrNull() ?: 0L,
            maxKhz = map[base + "scaling_max_freq"]?.toLongOrNull() ?: 0L
        )
    }

    private fun File.readLinesOrEmpty(): List<String> =
        runCatching { readLines() }.getOrElse { emptyList() }

    private fun File.readTextOrNull(): String? =
        runCatching { readText() }.getOrNull()
}
