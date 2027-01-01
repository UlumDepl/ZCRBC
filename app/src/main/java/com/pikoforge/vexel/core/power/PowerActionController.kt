package com.pikoforge.vexel.core.power

import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.capability.CapabilityRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class PowerAction(
    val label: String,
    val description: String,
    val command: String,
    val requiresFastboot: Boolean = false,
    val requiresSoftReboot: Boolean = false
) {
    SHUTDOWN(
        label = "Mati Daya",
        description = "Mematikan perangkat secara penuh.",
        command = "svc power shutdown"
    ),
    REBOOT(
        label = "Mulai Ulang Sistem",
        description = "Memulai ulang sistem Android normal.",
        command = "svc power reboot"
    ),
    RECOVERY(
        label = "Mulai Ulang ke Recovery",
        description = "Masuk ke mode pemulihan perangkat.",
        command = "svc power reboot recovery"
    ),
    BOOTLOADER(
        label = "Mulai Ulang ke Bootloader",
        description = "Masuk ke antarmuka bootloader.",
        command = "svc power reboot bootloader"
    ),
    FASTBOOT(
        label = "Mulai Ulang ke Fastboot",
        description = "Masuk ke mode fastbootd perangkat.",
        command = "reboot fastboot",
        requiresFastboot = true
    ),
    SOFT_REBOOT(
        label = "Soft Reboot",
        description = "Memulai ulang framework tanpa mematikan kernel.",
        command = "setprop ctl.restart zygote",
        requiresSoftReboot = true
    )
}

sealed class PowerActionResult {
    data object Executed : PowerActionResult()
    data class Denied(val reason: String) : PowerActionResult()
    data class Failed(val reason: String) : PowerActionResult()
}

/**
 * Pengendali aksi daya berbasis allowlist eksplisit dan verifikasi kapabilitas.
 * Tidak pernah merangkai input teks bebas ke perintah shell.
 */
class PowerActionController(
    private val rootShell: RootShell,
    private val capabilityRepository: CapabilityRepository
) {
    fun availableActions(): List<PowerAction> {
        val caps = capabilityRepository.current
        return PowerAction.entries.filter { action ->
            when {
                action.requiresFastboot -> caps.supportsFastboot
                action.requiresSoftReboot -> caps.supportsSoftReboot
                else -> true
            }
        }
    }

    suspend fun execute(action: PowerAction): PowerActionResult = withContext(Dispatchers.IO) {
        val caps = capabilityRepository.current
        if (!caps.canExecutePower) {
            return@withContext PowerActionResult.Denied("Aksi daya memerlukan akses sistem Root.")
        }
        when (val res = rootShell.executeAllowlistedPowerCommand(action.command)) {
            is TweakResult.Success -> PowerActionResult.Executed
            is TweakResult.PermissionDenied -> PowerActionResult.Denied("Izin sistem ditolak.")
            TweakResult.RootUnavailable -> PowerActionResult.Denied("Akses Root tidak tersedia.")
            is TweakResult.Unsupported -> PowerActionResult.Failed(res.reason)
            is TweakResult.InvalidValue -> PowerActionResult.Failed(res.reason)
            is TweakResult.IoError -> PowerActionResult.Failed(res.message)
        }
    }
}
