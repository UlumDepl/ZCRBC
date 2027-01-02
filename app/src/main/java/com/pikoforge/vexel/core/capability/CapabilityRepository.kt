package com.pikoforge.vexel.core.capability

import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.ShizukuConnectionStatus
import com.pikoforge.vexel.core.logging.VexelLogManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

enum class CapabilityLevel {
    NONE_DIRECT,
    SHIZUKU_READY,
    ROOT_READY
}

enum class WorkingMode {
    ROOT_SU,
    SHIZUKU_ROOT,
    SHIZUKU_ADB,
    BASIC
}

enum class CapabilityDiagCode {
    ROOT_GRANTED,
    SHIZUKU_ROOT_GRANTED,
    SHIZUKU_ADB_GRANTED,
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
    val workingMode: WorkingMode = WorkingMode.BASIC,
    val backendName: String = "Direct",
    val activeUid: Int = -1,
    val diagCode: CapabilityDiagCode = CapabilityDiagCode.NO_SU_OR_DENIED,
    val diagDetail: String = "Direct access",
    val rootManagerName: String? = null,
    val canReadProcStat: Boolean = false,
    val canReadProcAll: Boolean = false,
    val canReadCpuFreq: Boolean = false,
    val canWriteGovernor: Boolean = false,
    val canWriteVmTuning: Boolean = false,
    val canExecutePower: Boolean = false,
    val supportsFastboot: Boolean = false,
    val supportsSoftReboot: Boolean = false,
    val supportsUserspaceReboot: Boolean = false,
    val supportsEdl: Boolean = false,
    val isQualcomm: Boolean = false,
    val statusLabel: String = "Basic"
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
    private val probeInFlight = AtomicBoolean(false)
    @Volatile
    private var lastProbeElapsedMs: Long = 0L

    private val _capabilitiesFlow = MutableStateFlow(DeviceCapabilities())
    val capabilitiesFlow: StateFlow<DeviceCapabilities> = _capabilitiesFlow.asStateFlow()

    val current: DeviceCapabilities
        get() = _capabilitiesFlow.value

    init {
        shizukuBridge.setStatusCallback {
            refresh(force = false)
        }
        refresh(force = true)
    }

    fun refresh(force: Boolean = true) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && (now - lastProbeElapsedMs) < MIN_REFRESH_INTERVAL_MS) return
        if (!probeInFlight.compareAndSet(false, true)) return
        lastProbeElapsedMs = now
        scope.launch {
            try {
                val detected = probe()
                _capabilitiesFlow.value = detected
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                VexelLogManager.warn("CapabilityRepo", "Capability probe failed", e)
            } finally {
                probeInFlight.set(false)
            }
        }
    }

    private fun probe(): DeviceCapabilities {
        val directProcStat = canDirectRead("/proc/stat")
        val directCpuFreq = canDirectRead("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq") ||
            canDirectRead("/sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq")

        // Universal Root Probe: tidak bergantung pada File("/system/bin/su").exists()
        val rootProbe = rootShell.probeRoot()
        val rootReady = rootProbe.granted && rootProbe.uidLine.contains("uid=0")

        val liveShizukuUid = shizukuBridge.getVerifiedServerUidOrNull()
        val statusShizukuUid = (shizukuBridge.connectionStatus as? ShizukuConnectionStatus.Connected)?.serverUid
        val shizukuUid = liveShizukuUid ?: statusShizukuUid ?: -1
        val shizukuConnected = liveShizukuUid != null ||
            shizukuBridge.connectionStatus is ShizukuConnectionStatus.Connected
        val shizukuRoot = shizukuConnected && shizukuUid == 0
        if (shizukuConnected && !shizukuBridge.isDaemonBound()) {
            shizukuBridge.bindDaemon(version = com.pikoforge.vexel.BuildConfig.VERSION_CODE)
        }

        val managerName = if (rootReady) {
            Regex("\\(([^)]+)\\)").find(rootProbe.detail)?.groupValues?.getOrNull(1)
        } else {
            null
        }

        val workingMode = when {
            rootReady -> WorkingMode.ROOT_SU
            shizukuRoot -> WorkingMode.SHIZUKU_ROOT
            shizukuConnected -> WorkingMode.SHIZUKU_ADB
            else -> WorkingMode.BASIC
        }

        val level = when (workingMode) {
            WorkingMode.ROOT_SU, WorkingMode.SHIZUKU_ROOT -> CapabilityLevel.ROOT_READY
            WorkingMode.SHIZUKU_ADB -> CapabilityLevel.SHIZUKU_READY
            WorkingMode.BASIC -> CapabilityLevel.NONE_DIRECT
        }

        val activeUid = when (workingMode) {
            WorkingMode.ROOT_SU -> 0
            WorkingMode.SHIZUKU_ROOT -> 0
            WorkingMode.SHIZUKU_ADB -> if (shizukuUid > 0) shizukuUid else 2000
            WorkingMode.BASIC -> android.os.Process.myUid()
        }

        val backendName = when (workingMode) {
            WorkingMode.ROOT_SU -> "libsu"
            WorkingMode.SHIZUKU_ROOT, WorkingMode.SHIZUKU_ADB -> "Shizuku"
            WorkingMode.BASIC -> "Direct"
        }

        val diagCode = when (workingMode) {
            WorkingMode.ROOT_SU -> CapabilityDiagCode.ROOT_GRANTED
            WorkingMode.SHIZUKU_ROOT -> CapabilityDiagCode.SHIZUKU_ROOT_GRANTED
            WorkingMode.SHIZUKU_ADB -> CapabilityDiagCode.SHIZUKU_ADB_GRANTED
            WorkingMode.BASIC -> when {
                rootProbe.detail.startsWith("NOT_UID_0") -> CapabilityDiagCode.NOT_UID_0
                rootProbe.detail.startsWith("TIMEOUT") -> CapabilityDiagCode.TIMEOUT
                else -> CapabilityDiagCode.NO_SU_OR_DENIED
            }
        }

        val diagDetail = when (workingMode) {
            WorkingMode.ROOT_SU -> rootProbe.detail
            WorkingMode.SHIZUKU_ROOT -> "Shizuku uid=0 verified"
            WorkingMode.SHIZUKU_ADB -> "Shizuku uid=$activeUid"
            WorkingMode.BASIC -> rootProbe.detail
        }

        val isRootCap = workingMode == WorkingMode.ROOT_SU || workingMode == WorkingMode.SHIZUKU_ROOT
        val hasShell = workingMode != WorkingMode.BASIC

        val canReadStat = directProcStat || isRootCap || (workingMode == WorkingMode.SHIZUKU_ADB && shizukuBridge.isDaemonBound())
        val canReadAllProcs = hasShell
        val canReadFreq = directCpuFreq || hasShell

        val canWriteGov = when (workingMode) {
            WorkingMode.ROOT_SU -> rootShell.nodeExistsAsRoot("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor") ||
                rootShell.nodeExistsAsRoot("/sys/devices/system/cpu/cpufreq/policy0/scaling_governor")
            WorkingMode.SHIZUKU_ROOT -> !shizukuBridge.isDaemonBound() ||
                checkExistsViaShizuku("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor") ||
                checkExistsViaShizuku("/sys/devices/system/cpu/cpufreq/policy0/scaling_governor")
            else -> false
        }

        val canWriteVm = when (workingMode) {
            WorkingMode.ROOT_SU -> rootShell.nodeExistsAsRoot("/proc/sys/vm/swappiness")
            WorkingMode.SHIZUKU_ROOT -> !shizukuBridge.isDaemonBound() || checkExistsViaShizuku("/proc/sys/vm/swappiness")
            else -> false
        }

        val supportsFastboot = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && when (workingMode) {
            WorkingMode.ROOT_SU -> rootShell.nodeExistsAsRoot("/system/bin/reboot") ||
                rootShell.nodeExistsAsRoot("/vendor/bin/reboot")
            WorkingMode.SHIZUKU_ROOT, WorkingMode.SHIZUKU_ADB -> true
            WorkingMode.BASIC -> false
        }

        val supportsSoftReboot = when (workingMode) {
            WorkingMode.ROOT_SU -> rootShell.nodeExistsAsRoot("/system/bin/setprop")
            WorkingMode.SHIZUKU_ROOT -> true
            else -> false
        }

        val supportsUserspaceReboot = when (workingMode) {
            WorkingMode.ROOT_SU -> {
                val raw = rootShell.runTrustedBatchWithTimeout("getprop init.userspace_reboot.is_supported", 2L)?.trim()
                raw == "1" || raw.equals("true", ignoreCase = true)
            }
            WorkingMode.SHIZUKU_ROOT, WorkingMode.SHIZUKU_ADB -> {
                val raw = shizukuBridge.runAllowedDaemonCommand("getprop_userspace_reboot", "ok")?.trim()
                raw == "1" || raw.equals("true", ignoreCase = true)
            }
            WorkingMode.BASIC -> false
        }

        val isQualcomm = run {
            val hw = android.os.Build.HARDWARE.orEmpty().lowercase()
            val soc = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                android.os.Build.SOC_MODEL.orEmpty().lowercase()
            } else ""
            val board = android.os.Build.BOARD.orEmpty().lowercase()
            hw.contains("qcom") || hw.contains("qualcomm") || hw.contains("snapdragon") ||
                soc.contains("sm") || soc.contains("qcom") || soc.contains("sdm") || soc.contains("snapdragon") ||
                board.contains("kona") || board.contains("lahaina") || board.contains("taro") ||
                board.contains("kalama") || board.contains("atoll") || board.contains("lito") ||
                File("/sys/class/kgsl/kgsl-3d0").exists()
        }
        val supportsEdl = isRootCap && isQualcomm

        val label = when (workingMode) {
            WorkingMode.ROOT_SU -> if (managerName != null) "Root · $managerName" else "Root"
            WorkingMode.SHIZUKU_ROOT -> "Shizuku · Root"
            WorkingMode.SHIZUKU_ADB -> "Shizuku · ADB"
            WorkingMode.BASIC -> "Basic"
        }

        if (_capabilitiesFlow.value.workingMode != workingMode || _capabilitiesFlow.value.activeUid != activeUid) {
            VexelLogManager.event("CapabilityRepo", "Probe: $label uid=$activeUid backend=$backendName diag=${diagCode.name}")
        }

        return DeviceCapabilities(
            level = level,
            workingMode = workingMode,
            backendName = backendName,
            activeUid = activeUid,
            diagCode = diagCode,
            diagDetail = diagDetail,
            rootManagerName = managerName,
            canReadProcStat = canReadStat,
            canReadProcAll = canReadAllProcs,
            canReadCpuFreq = canReadFreq,
            canWriteGovernor = canWriteGov,
            canWriteVmTuning = canWriteVm,
            canExecutePower = hasShell,
            supportsFastboot = supportsFastboot,
            supportsSoftReboot = supportsSoftReboot,
            supportsUserspaceReboot = supportsUserspaceReboot,
            supportsEdl = supportsEdl,
            isQualcomm = isQualcomm,
            statusLabel = label
        )
    }

    companion object {
        private const val MIN_REFRESH_INTERVAL_MS = 2_500L
    }

    private fun checkExistsViaShizuku(path: String): Boolean {
        val raw = shizukuBridge.runAllowedDaemonCommand("check_exists", path)?.trim()
        return raw == "1"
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
