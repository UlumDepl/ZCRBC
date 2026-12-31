package com.pikoforge.vexel.core

import com.pikoforge.vexel.core.detector.GameSessionStateMachine
import com.pikoforge.vexel.data.AppProfileStore
import com.pikoforge.vexel.data.BaselineSnapshot
import com.pikoforge.vexel.data.BaselineSnapshotStore
import com.pikoforge.vexel.data.GameSessionStore
import com.pikoforge.vexel.data.GameSessionSummary
import com.pikoforge.vexel.data.SettingsStore
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Orkestrasi operasi tweak: penerapan preset, perubahan governor/frekuensi per cluster,
 * perubahan I/O scheduler, dan restore-default.
 * Semua operasi apply/restore diserialkan lewat ReentrantLock.
 */
class TweakEngine(
    private val nativeEngine: NativeEngine,
    private val rootShell: RootShell,
    private val settings: SettingsStore,
    private val baselineStore: BaselineSnapshotStore,
    private val gameSessionStore: GameSessionStore,
    private val profileStore: AppProfileStore,
    private val stateMachine: GameSessionStateMachine,
) {

    private val applyLock = ReentrantLock()

    /** Terapkan preset di seluruh cluster CPU yang terdeteksi. */
    fun applyPreset(preset: TweakPreset): TweakResult {
        if (!rootShell.isRootAvailable()) {
            return TweakResult.RootUnavailable
        }

        return applyLock.withLock {
            ensureSnapshot()

            val clusters = if (NativeEngine.isAvailable) nativeEngine.getCpuClusters() else emptyList()
            if (clusters.isEmpty()) {
                return@withLock TweakResult.Unsupported("cpu_clusters", "No CPU clusters detected")
            }

            val results = mutableListOf<TweakResult>()
            val targetGovernor = when (preset) {
                TweakPreset.Performance -> "performance"
                TweakPreset.BatterySaver -> "powersave"
                else -> "schedutil"
            }

            clusters.forEach { cluster ->
                val cpuId = cluster.cpus.firstOrNull() ?: 0
                val govPath = "/sys/devices/system/cpu/cpu$cpuId/cpufreq/scaling_governor"
                results.add(applyGovernor(govPath, targetGovernor, cluster.availableGovernors))

                if (preset == TweakPreset.Performance) {
                    results.add(applyFreq(cluster, "min", cluster.maxFreqKhz))
                    results.add(applyFreq(cluster, "max", cluster.maxFreqKhz))
                } else if (preset == TweakPreset.BatterySaver) {
                    results.add(applyFreq(cluster, "min", cluster.minFreqKhz))
                    results.add(applyFreq(cluster, "max", cluster.minFreqKhz))
                }
            }

            settings.setActivePreset(preset)
            if (results.any { it is TweakResult.Success }) {
                TweakResult.Success("Preset ${preset.label} diterapkan ke ${clusters.size} cluster")
            } else {
                TweakResult.Unsupported("preset", "No cluster accepted the preset")
            }
        }
    }

    /** Ubah governor satu node. */
    fun applyGovernor(node: String, governor: String, available: List<String>): TweakResult {
        if (!NodeValidator.isGovernorSupported(governor, available)) {
            return TweakResult.Unsupported(node, "Governor '$governor' not in $available")
        }
        return rootShell.writeNode(node, governor)
    }

    private fun applyFreq(cluster: CpuClusterInfo, kind: String, freqKhz: Long): TweakResult {
        val cpuId = cluster.cpus.firstOrNull() ?: 0
        val node = "/sys/devices/system/cpu/cpu$cpuId/cpufreq/scaling_${kind}_freq"
        if (!NodeValidator.isFrequencySupported(freqKhz, cluster.availableFreqsKhz)) {
            return TweakResult.Unsupported(node, "Frequency $freqKhz kHz not in ${cluster.availableFreqsKhz}")
        }
        return rootShell.writeNode(node, freqKhz.toString())
    }

    /** Ubah I/O scheduler satu block device. */
    fun applyIoScheduler(device: String, scheduler: String, available: List<String>): TweakResult {
        if (!NodeValidator.isSchedulerSupported(scheduler, available)) {
            return TweakResult.Unsupported(device, "Scheduler '$scheduler' not in $available")
        }
        val node = "/sys/block/$device/queue/scheduler"
        return rootShell.writeNode(node, scheduler)
    }

    /** Pulihkan nilai baseline yang tersimpan. */
    fun restoreDefaults(): TweakResult {
        if (!settings.isSnapshotSaved() && !baselineStore.hasSnapshot()) {
            return TweakResult.Unsupported("restore", "No snapshot saved")
        }

        val nodeMap: Map<String, String> = baselineStore.loadSnapshot()?.nodeValues
            ?: parseSnapshotMap(settings.getSnapshotData().orEmpty())

        if (nodeMap.isEmpty()) {
            return TweakResult.IoError("restore", "Snapshot data missing")
        }

        return applyLock.withLock {
            val failedNodes = mutableListOf<String>()
            var restoredCount = 0
            nodeMap.forEach { (node, value) ->
                when (val result = rootShell.writeNode(node, value)) {
                    is TweakResult.Success -> restoredCount++
                    is TweakResult.Unsupported -> failedNodes.add("$node: ${result.reason}")
                    is TweakResult.PermissionDenied -> failedNodes.add("$node: denied")
                    is TweakResult.RootUnavailable -> failedNodes.add("$node: root_unavailable")
                    is TweakResult.InvalidValue -> failedNodes.add("$node: ${result.reason}")
                    is TweakResult.IoError -> failedNodes.add("$node: ${result.message}")
                }
            }

            if (failedNodes.isEmpty()) {
                settings.clearSnapshot()
                settings.setActivePreset(TweakPreset.Balanced)
                baselineStore.clearSnapshot()
                TweakResult.Success("Default values restored ($restoredCount nodes)")
            } else {
                TweakResult.IoError(
                    "restore",
                    "Restore parsial gagal untuk ${failedNodes.size} node: ${failedNodes.joinToString("; ")}"
                )
            }
        }
    }

    /** Pulihkan baseline karena suhu melebihi ambang aman default 75 C. */
    fun restoreOnThermalOverride(currentTempC: Double): TweakResult {
        val thermalLimit = settings.getThermalLimitCelsius()
        return if (currentTempC >= thermalLimit) {
            restoreDefaults()
        } else {
            TweakResult.Success("Thermal within limit")
        }
    }

    /** Snapshot nilai awal sebelum modifikasi pertama. */
    fun ensureSnapshot() {
        if (settings.isSnapshotSaved() || baselineStore.hasSnapshot()) return
        if (!NativeEngine.isAvailable) return

        val nodeValues = linkedMapOf<String, String>()
        nativeEngine.getCpuClusters().forEach { cluster ->
            val cpuId = cluster.cpus.firstOrNull() ?: 0
            nodeValues["/sys/devices/system/cpu/cpu$cpuId/cpufreq/scaling_governor"] = cluster.governor
            nodeValues["/sys/devices/system/cpu/cpu$cpuId/cpufreq/scaling_min_freq"] = cluster.minFreqKhz.toString()
            nodeValues["/sys/devices/system/cpu/cpu$cpuId/cpufreq/scaling_max_freq"] = cluster.maxFreqKhz.toString()
        }
        nativeEngine.getIoSchedulers().forEach { io ->
            nodeValues["/sys/block/${io.device}/queue/scheduler"] = io.currentScheduler
        }

        if (nodeValues.isEmpty()) return

        val serialized = nodeValues.entries.joinToString("\n") { "${it.key}=${it.value}" }
        val snapshot = BaselineSnapshot(
            packageName = stateMachine.getCurrentPackage().orEmpty(),
            nodeValues = nodeValues,
            snapshotMillis = System.currentTimeMillis(),
            preset = settings.getActivePreset().name
        )
        baselineStore.saveSnapshot(snapshot)
        settings.setSnapshotData(serialized)
        settings.setSnapshotSaved(true)
    }

    private fun parseSnapshotMap(raw: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx <= 0) return@forEach
            map[trimmed.substring(0, eqIdx)] = trimmed.substring(eqIdx + 1)
        }
        return map
    }

    /** Simpan ringkasan sesi game ke store. */
    fun saveGameSession(summary: GameSessionSummary) {
        gameSessionStore.saveSession(summary)
    }

    /** Ambil profil aplikasi bila diperlukan. */
    fun getProfile(packageName: String) = profileStore.loadProfiles()[packageName]

    fun release() {
        // Tidak ada coroutine job tertahan.
    }
}
