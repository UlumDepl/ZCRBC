package com.pikoforge.vexel.core.power

import com.pikoforge.vexel.core.RootShell
import com.pikoforge.vexel.core.ShizukuBridge
import com.pikoforge.vexel.core.TweakResult
import com.pikoforge.vexel.core.capability.CapabilityRepository
import com.pikoforge.vexel.core.capability.WorkingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class PowerAction(
    val label: String,
    val description: String,
    val command: String,
    val daemonKey: String
) {
    SHUTDOWN(
        label = "Shutdown",
        description = "Turn off the device completely.",
        command = "svc power shutdown",
        daemonKey = "power_shutdown"
    ),
    REBOOT(
        label = "Reboot",
        description = "Restart Android normally.",
        command = "svc power reboot",
        daemonKey = "power_reboot"
    ),
    HOT_REBOOT(
        label = "Hot Reboot",
        description = "Restart Android framework without rebooting the kernel.",
        command = "setprop ctl.restart zygote",
        daemonKey = "power_soft_reboot"
    ),
    RECOVERY(
        label = "Recovery",
        description = "Reboot into recovery mode.",
        command = "svc power reboot recovery",
        daemonKey = "power_reboot_recovery"
    ),
    FASTBOOT_BOOTLOADER(
        label = "Fastboot / Bootloader",
        description = "Reboot into fastboot or bootloader mode.",
        command = "svc power reboot bootloader",
        daemonKey = "power_reboot_bootloader"
    ),
    EDL(
        label = "9008 · EDL",
        description = "Reboot into Qualcomm Emergency Download mode.",
        command = "reboot edl",
        daemonKey = "power_reboot_edl"
    )
}

/**
 * Multi-privilege power controller backed by explicit allowlists and returning [TweakResult].
 * UI maps Unsupported / PermissionDenied / RootUnavailable uniformly to Toast("not support!").
 */
class PowerActionController(
    private val rootShell: RootShell,
    private val shizukuBridge: ShizukuBridge,
    private val capabilityRepository: CapabilityRepository
) {
    fun availableActions(): List<PowerAction> = PowerAction.entries

    suspend fun execute(action: PowerAction): TweakResult = withContext(Dispatchers.IO) {
        val caps = capabilityRepository.current
        when (caps.workingMode) {
            WorkingMode.BASIC -> TweakResult.RootUnavailable

            WorkingMode.ROOT_SU -> {
                if (action == PowerAction.EDL && !caps.isQualcomm) {
                    return@withContext TweakResult.Unsupported("power", "EDL requires Qualcomm chipset")
                }
                val cmd = if (action == PowerAction.FASTBOOT_BOOTLOADER && caps.supportsFastboot) {
                    "reboot fastboot"
                } else {
                    action.command
                }
                rootShell.executeAllowlistedPowerCommand(cmd)
            }

            WorkingMode.SHIZUKU_ROOT -> {
                if (action == PowerAction.EDL && !caps.isQualcomm) {
                    return@withContext TweakResult.Unsupported("power", "EDL requires Qualcomm chipset")
                }
                val key = if (action == PowerAction.FASTBOOT_BOOTLOADER && caps.supportsFastboot) {
                    "power_reboot_fastboot"
                } else {
                    action.daemonKey
                }
                runDaemonPowerSuspend(key)
            }

            WorkingMode.SHIZUKU_ADB -> when (action) {
                PowerAction.EDL -> TweakResult.Unsupported("power", "EDL requires UID 0")
                PowerAction.HOT_REBOOT -> {
                    if (!caps.supportsUserspaceReboot) {
                        TweakResult.Unsupported("power", "Userspace reboot unsupported")
                    } else {
                        runDaemonPowerSuspend("power_reboot_userspace")
                    }
                }
                PowerAction.FASTBOOT_BOOTLOADER -> {
                    val key = if (caps.supportsFastboot) "power_reboot_fastboot" else "power_reboot_bootloader"
                    runDaemonPowerSuspend(key)
                }
                PowerAction.SHUTDOWN,
                PowerAction.REBOOT,
                PowerAction.RECOVERY -> runDaemonPowerSuspend(action.daemonKey)
            }
        }
    }

    private suspend fun runDaemonPowerSuspend(daemonKey: String): TweakResult {
        val resp = shizukuBridge.runAllowedDaemonCommandSuspend(daemonKey, "ok", 3_000L)
            ?: return TweakResult.RootUnavailable
        return if (resp.startsWith("error=")) {
            TweakResult.PermissionDenied(daemonKey)
        } else {
            TweakResult.Success("Done")
        }
    }
}
