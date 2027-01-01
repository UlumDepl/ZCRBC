package com.pikoforge.vexel.core.capability

import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.ShizukuConnectionStatus
import com.pikoforge.vexel.core.logging.VexelLogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class CapabilityLevel {
    NONE_DIRECT,
    SHIZUKU_READY,
    ROOT_READY
}

enum class CapabilityDiagCode {
    ROOT_GRANTED,
    SHIZUKU_GRANTED,
    NO_SU_OR_DENIED,
    NOT_UID_0,
    TIMEOUT,
    ROOT_SERVICE_BIND_FAILED,
    PERMISSION_REVOKED,
    STORE_WRITE_FAILED
}

data class DeviceCapabilities(
    val level: CapabilityLevel = CapabilityLevel.NONE_DIRECT,
    val diagCode: CapabilityDiagCode = CapabilityDiagCode.NO_SU_OR_DENIED,
    val diagDetail: String = "Akses langsung",
    val rootManagerName: String? = null,
    val canReadProcStat: Boolean = false,
    val canReadProcAll: Boolean = false,
    val canReadCpuFreq: Boolean = false,
    val canWriteGovernor: Boolean = false,
    val canWriteVmTuning: Boolean = false,
    val canExecutePower: Boolean = false,
    val supportsFastboot: Boolean = false,
    val supportsSoftReboot: Boolean = false,
    val statusLabel: String = "Dasar"
)

/**
 * Satu sumber kebenaran deteksi kapabilitas otomatis per operasi.
 * Selalu re-probe pada startup dan onResume tanpa bergantung pada flag mode lama
 * maupun File.canWrite() dari proses untrusted_app.
 */
class CapabilityRepository(
    private val rootShell: RootShell,
    private val shizukuBridge: ShizukuBridge
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _capabilitiesFlow = MutableStateFlow(DeviceCapabilities())
    val capabilitiesFlow: StateFlow<DeviceCapabilities> = _capabilitiesFlow.asStateFlow()

    val current: DeviceCapabilities
        get() = _capabilitiesFlow.value

    init {
        shizukuBridge.setStatusCallback {
            refresh()
        }
        refresh()
    }

    fun refresh() {
        scope.launch {
            val detected = probe()
            _capabilitiesFlow.value = detected
        }
    }

    private fun probe(): DeviceCapabilities {
        val directProcStat = canDirectRead("/proc/stat")
        val directCpuFreq = canDirectRead("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq") ||
            canDirectRead("/sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq")

        // Universal Root Probe: tidak bergantung pada File("/system/bin/su").exists()
        val rootProbe = rootShell.probeRoot()
        val rootReady = rootProbe.granted && rootProbe.uidLine.contains("uid=0")

        val shizukuConnected = shizukuBridge.connectionStatus is ShizukuConnectionStatus.Connected
        val shizukuUid = (shizukuBridge.connectionStatus as? ShizukuConnectionStatus.Connected)?.serverUid ?: -1
        val shizukuRoot = shizukuConnected && shizukuUid == 0

        val managerName = if (rootReady) {
            Regex("\\(([^)]+)\\)").find(rootProbe.detail)?.groupValues?.getOrNull(1)
        } else {
            null
        }

        val level = when {
            rootReady || shizukuRoot -> CapabilityLevel.ROOT_READY
            shizukuConnected -> CapabilityLevel.SHIZUKU_READY
            else -> CapabilityLevel.NONE_DIRECT
        }

        val diagCode = when {
            rootReady -> CapabilityDiagCode.ROOT_GRANTED
            shizukuConnected -> CapabilityDiagCode.SHIZUKU_GRANTED
            rootProbe.detail.startsWith("NOT_UID_0") -> CapabilityDiagCode.NOT_UID_0
            rootProbe.detail.startsWith("TIMEOUT") -> CapabilityDiagCode.TIMEOUT
            else -> CapabilityDiagCode.NO_SU_OR_DENIED
        }

        val canReadStat = directProcStat || rootReady
        val canReadAllProcs = rootReady || shizukuConnected
        val canReadFreq = directCpuFreq || rootReady
        // Verifikasi node melalui root shell (bukan File.canWrite() dari app biasa)
        val canWriteGov = rootReady && (
            rootShell.nodeExistsAsRoot("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor") ||
                rootShell.nodeExistsAsRoot("/sys/devices/system/cpu/cpufreq/policy0/scaling_governor")
            )
        val canWriteVm = rootReady && rootShell.nodeExistsAsRoot("/proc/sys/vm/swappiness")
        val canPower = rootReady
        val supportsFastboot = rootReady && (
            rootShell.nodeExistsAsRoot("/system/bin/reboot") ||
                rootShell.nodeExistsAsRoot("/vendor/bin/reboot")
            )
        val supportsSoftReboot = rootReady && rootShell.nodeExistsAsRoot("/system/bin/setprop")

        val label = when (level) {
            CapabilityLevel.ROOT_READY -> if (managerName != null) "Root $managerName" else "Root"
            CapabilityLevel.SHIZUKU_READY -> "Shizuku"
            CapabilityLevel.NONE_DIRECT -> "Dasar"
        }

        VexelLogManager.event("CapabilityRepo", "Probe: $label diag=${diagCode.name}")

        return DeviceCapabilities(
            level = level,
            diagCode = diagCode,
            diagDetail = rootProbe.detail,
            rootManagerName = managerName,
            canReadProcStat = canReadStat,
            canReadProcAll = canReadAllProcs,
            canReadCpuFreq = canReadFreq,
            canWriteGovernor = canWriteGov,
            canWriteVmTuning = canWriteVm,
            canExecutePower = canPower,
            supportsFastboot = supportsFastboot,
            supportsSoftReboot = supportsSoftReboot,
            statusLabel = label
        )
    }

    private fun canDirectRead(path: String): Boolean {
        return try {
            val f = File(path)
            if (!f.exists() || !f.canRead()) return false
            f.bufferedReader().use { it.readLine()?.isNotEmpty() == true }
        } catch (_: Exception) {
            false
        }
    }

    fun release() {
        scope.cancel()
    }
}
