package com.pikoforge.vexel.daemon

import android.content.Context
import android.os.Process
import android.util.Log
import com.pikoforge.vexel.core.NativeEngine
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Implementasi Shizuku UserService yang meng-extend IVexelDaemonService.Stub() langsung.
 * Dijalankan oleh Shizuku di proses app_process terpisah tanpa lifecycle android.app.Service.
 * Tidak menggunakan shell string bebas.
 */
class VexelDaemonService() : IVexelDaemonService.Stub() {

    private var serviceContext: Context? = null
    private val nativeEngine: NativeEngine by lazy { NativeEngine() }

    /** Konstruktor opsional untuk Shizuku yang menyuntikkan Context. */
    constructor(context: Context) : this() {
        serviceContext = context
    }

    init {
        if (!NativeEngine.isAvailable) {
            Log.w(TAG, "Native library vexelcore unavailable", NativeEngine.loadError)
        }
    }

    override fun sampleTelemetryJson(): String {
        return if (NativeEngine.isAvailable) {
            nativeEngine.nativeSampleFastTelemetry()
        } else {
            "error=native_unavailable"
        }
    }

    override fun listSurfaceFlingerLayers(targetPackage: String): String {
        if (targetPackage.isEmpty() || !PACKAGE_REGEX.matches(targetPackage)) {
            return "error=invalid_package_name"
        }
        val raw = ShellRunner.run(listOf("dumpsys", "SurfaceFlinger", "--list"))
        if (raw.startsWith("error=")) {
            return raw
        }
        val out = StringBuilder()
        var totalBytes = 0
        for (line in raw.lineSequence()) {
            if (!line.contains(targetPackage, ignoreCase = true)) {
                continue
            }
            val chunk = line + "\n"
            val chunkBytes = chunk.toByteArray(Charsets.UTF_8).size
            if (totalBytes + chunkBytes > MAX_BINDER_RESPONSE_BYTES) {
                break
            }
            out.append(chunk)
            totalBytes += chunkBytes
        }
        return out.toString()
    }

    override fun sampleSurfaceFlingerLatency(layerName: String): String {
        if (!isSafeLayerName(layerName)) {
            return "error=invalid_layer_name"
        }
        return ShellRunner.run(listOf("dumpsys", "SurfaceFlinger", "--latency", layerName))
    }

    override fun setTimestatsEnabled(enabled: Boolean) {
        val state = if (enabled) "on" else "off"
        ShellRunner.run(listOf("dumpsys", "SurfaceFlinger", "--timestats", state))
    }

    override fun executeAllowedShell(commandKey: String, arg: String): String {
        if (commandKey == "check_exists") {
            if (arg !in ALLOWED_EXISTS_PATHS) return "error=disallowed_path"
            return if (java.io.File(arg).exists()) "1" else "0"
        }
        if (commandKey == "read_node") {
            if (!isAllowedReadNodePath(arg)) return "error=disallowed_path"
            return readFileDirect(arg)
        }
        if (commandKey == "batch_read_cpu") {
            return readCpuBatchDirect()
        }
        if (commandKey == "batch_read_memory") {
            return readMemoryBatchDirect()
        }
        if (commandKey == "write_vm_node") {
            if (Process.myUid() != 0) return "error=requires_uid_0"
            val sep = arg.indexOf('=')
            if (sep <= 0) return "error=invalid_arg"
            val path = arg.substring(0, sep)
            val value = arg.substring(sep + 1)
            if (path !in ALLOWED_VM_WRITE_PATHS) return "error=disallowed_path"
            if (!SAFE_VALUE_REGEX.matches(value)) return "error=invalid_value"
            return try {
                java.io.File(path).writeText(value, Charsets.UTF_8)
                val after = runCatching { java.io.File(path).readText(Charsets.UTF_8).trim() }.getOrDefault(value)
                after.ifBlank { value }
            } catch (e: Exception) {
                "error=${e.message ?: "write_failed"}"
            }
        }
        if (commandKey == "drop_page_cache") {
            if (Process.myUid() != 0) return "error=requires_uid_0"
            return try {
                ShellRunner.run(listOf("sync"), timeoutSeconds = 5L)
                java.io.File("/proc/sys/vm/drop_caches").writeText("3", Charsets.UTF_8)
                "Page cache cleared"
            } catch (e: Exception) {
                "error=${e.message ?: "drop_caches_failed"}"
            }
        }
        if (commandKey == "create_swapfile") {
            if (Process.myUid() != 0) return "error=requires_uid_0"
            val sizeMb = arg.toLongOrNull() ?: return "error=invalid_size"
            if (sizeMb !in 64L..16384L) return "error=invalid_size"
            val script = "swapoff /data/swapfile 2>/dev/null || true; " +
                "rm -f /data/swapfile && " +
                "dd if=/dev/zero of=/data/swapfile bs=1M count=$sizeMb && " +
                "chmod 600 /data/swapfile && " +
                "mkswap /data/swapfile && " +
                "swapon /data/swapfile"
            return ShellRunner.run(listOf("sh", "-c", script), failOnNonZeroExit = true, timeoutSeconds = 60L)
        }
        if (commandKey == "remove_swapfile") {
            if (Process.myUid() != 0) return "error=requires_uid_0"
            val script = "swapoff /data/swapfile 2>/dev/null || true; rm -f /data/swapfile"
            return ShellRunner.run(listOf("sh", "-c", script), failOnNonZeroExit = true, timeoutSeconds = 20L)
        }
        if (commandKey == "apply_zram") {
            if (Process.myUid() != 0) return "error=requires_uid_0"
            val parts = arg.split('|', limit = 2)
            val sizeBytes = parts.getOrNull(0)?.toLongOrNull() ?: return "error=invalid_size"
            if (sizeBytes < 0L || sizeBytes > 32L * 1024L * 1024L * 1024L) return "error=invalid_size"
            val algo = parts.getOrNull(1)?.trim().orEmpty()
            if (algo.isNotEmpty() && !SAFE_VALUE_REGEX.matches(algo)) return "error=invalid_algo"
            val algoStep = if (algo.isNotEmpty() && sizeBytes > 0L) {
                "printf '%s' '$algo' > /sys/block/zram0/comp_algorithm && "
            } else ""
            val script = if (sizeBytes == 0L) {
                "swapoff /dev/block/zram0 2>/dev/null || true; printf '1' > /sys/block/zram0/reset"
            } else {
                "swapoff /dev/block/zram0 2>/dev/null || true; " +
                    "printf '1' > /sys/block/zram0/reset && " +
                    algoStep +
                    "printf '%s' '$sizeBytes' > /sys/block/zram0/disksize && " +
                    "mkswap /dev/block/zram0 && " +
                    "swapon /dev/block/zram0"
            }
            return ShellRunner.run(listOf("sh", "-c", script), failOnNonZeroExit = true, timeoutSeconds = 25L)
        }
        if (commandKey == "fstrim") {
            val out = ShellRunner.run(listOf("sm", "fstrim"), failOnNonZeroExit = true, timeoutSeconds = 25L)
            if (!out.startsWith("error=")) {
                return cleanFstrimOutput(out)
            }
            if (Process.myUid() == 0) {
                val fb = ShellRunner.run(listOf("fstrim", "-v", "/data"), failOnNonZeroExit = true, timeoutSeconds = 25L)
                if (!fb.startsWith("error=")) return cleanFstrimOutput(fb)
                return fb
            }
            return out
        }
        if (!SAFE_ARG_REGEX.matches(arg)) {
            return "error=invalid_arg"
        }
        val checkExit = commandKey.startsWith("power_")
        val cmd = when (commandKey) {
            "grant_usage_stats" -> {
                if (!PACKAGE_REGEX.matches(arg)) return "error=invalid_package"
                listOf("appops", "set", arg, "android:usage_stats", "allow")
            }
            "set_game_mode" -> {
                if (arg !in ALLOWED_GAME_MODES) return "error=invalid_game_mode"
                listOf("settings", "put", "global", "game_mode", arg)
            }
            "set_ram_expand_size" -> {
                val mb = arg.toIntOrNull() ?: return "error=invalid_size"
                if (mb < 0 || mb > 16384) return "error=invalid_size"
                listOf("settings", "put", "global", "ram_expand_size", mb.toString())
            }
            "get_ram_expand_size" -> listOf("settings", "get", "global", "ram_expand_size")
            "trim_cache" -> {
                if (!PACKAGE_REGEX.matches(arg)) return "error=invalid_package"
                listOf("cmd", "activity", "trim-processes", arg)
            }
            "getprop_userspace_reboot" -> listOf("getprop", "init.userspace_reboot.is_supported")
            "getprop_bootdevice" -> listOf("getprop", "ro.boot.bootdevice")
            "power_shutdown" -> listOf("svc", "power", "shutdown")
            "power_reboot" -> listOf("svc", "power", "reboot")
            "power_reboot_recovery" -> listOf("svc", "power", "reboot", "recovery")
            "power_reboot_bootloader" -> listOf("svc", "power", "reboot", "bootloader")
            "power_reboot_fastboot" -> listOf("reboot", "fastboot")
            "power_reboot_userspace" -> listOf("svc", "power", "reboot", "userspace")
            "power_reboot_edl" -> listOf("reboot", "edl")
            "power_soft_reboot" -> listOf("setprop", "ctl.restart", "zygote")
            else -> return "error=unknown_command_key"
        }
        return ShellRunner.run(cmd, failOnNonZeroExit = checkExit)
    }

    private fun readFileDirect(path: String): String {
        return try {
            val f = java.io.File(path)
            if (!f.exists() || !f.canRead()) {
                "error=unreadable"
            } else {
                val text = f.readText(Charsets.UTF_8)
                if (text.toByteArray(Charsets.UTF_8).size > MAX_BINDER_RESPONSE_BYTES) {
                    text.take(MAX_BINDER_RESPONSE_BYTES / 2)
                } else {
                    text
                }
            }
        } catch (e: Exception) {
            "error=${e.message ?: "io_error"}"
        }
    }

    private fun readCpuBatchDirect(): String {
        val sb = StringBuilder(4096)
        fun appendNode(path: String) {
            val f = java.io.File(path)
            if (!f.exists() || !f.canRead()) return
            val txt = runCatching { f.readText(Charsets.UTF_8).trim() }.getOrNull().orEmpty()
            if (txt.isNotEmpty()) {
                sb.append(BATCH_KEY_PREFIX).append(path).append('\n')
                sb.append(txt).append('\n')
                sb.append(BATCH_MARKER).append('\n')
            }
        }
        appendNode("/proc/stat")
        appendNode("/sys/devices/system/cpu/present")
        appendNode("/sys/devices/system/cpu/possible")
        appendNode("/sys/devices/system/cpu/online")
        val cpuDirs = runCatching {
            java.io.File("/sys/devices/system/cpu").listFiles { f ->
                f.isDirectory && CPU_DIR_REGEX.matches(f.name)
            }
        }.getOrNull().orEmpty()
        for (dir in cpuDirs) {
            val base = "${dir.absolutePath}/cpufreq"
            appendNode("$base/scaling_cur_freq")
            appendNode("$base/cpuinfo_min_freq")
            appendNode("$base/cpuinfo_max_freq")
            appendNode("$base/scaling_min_freq")
            appendNode("$base/scaling_max_freq")
            appendNode("$base/scaling_governor")
            appendNode("$base/scaling_available_governors")
        }
        return sb.toString()
    }

    private fun readMemoryBatchDirect(): String {
        val sb = StringBuilder(4096)
        for (path in MEMORY_BATCH_PATHS) {
            val f = java.io.File(path)
            if (!f.exists() || !f.canRead()) continue
            val txt = runCatching { f.readText(Charsets.UTF_8).trim() }.getOrNull().orEmpty()
            if (txt.isNotEmpty()) {
                sb.append(BATCH_KEY_PREFIX).append(path).append('\n')
                sb.append(txt).append('\n')
                sb.append(BATCH_MARKER).append('\n')
            }
        }
        return sb.toString()
    }

    private fun cleanFstrimOutput(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty() || t.contains("PersistableBundle[{}]")) {
            return "FSTRIM completed"
        }
        val cleaned = t.replace(Regex("PersistableBundle\\[\\{[^}]*\\}\\]"), "").trim()
        return cleaned.ifBlank { "FSTRIM completed" }
    }

    private fun isAllowedReadNodePath(path: String): Boolean {
        if (path.contains("..") || path.contains('\u0000') || path.length > 180) return false
        if (path in ALLOWED_READ_PATHS) return true
        return UFS_HEALTH_NODE_REGEX.matches(path)
    }

    override fun getServerUid(): Int {
        return Process.myUid()
    }

    override fun destroy() {
        try {
            if (NativeEngine.isAvailable) {
                nativeEngine.nativeCloseFdPool()
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Error closing native FD pool during destroy", e)
        } finally {
            serviceContext = null
            exitProcess(0)
        }
    }

    private fun isSafeLayerName(layerName: String): Boolean {
        if (layerName.isEmpty() || layerName.length > MAX_LAYER_NAME_LEN) {
            return false
        }
        if (layerName.startsWith("-")) {
            return false
        }
        if (layerName.contains('\r') || layerName.contains('\n') || layerName.contains('\u0000')) {
            return false
        }
        return LAYER_NAME_REGEX.matches(layerName)
    }

    /** Runner perintah berbasis argv ProcessBuilder dengan pembaca terbatas dan timeout. */
    private object ShellRunner {
        private const val TIMEOUT_SECONDS = 5L
        private const val MAX_OUTPUT_BYTES = 512 * 1024

        fun run(
            command: List<String>,
            failOnNonZeroExit: Boolean = false,
            timeoutSeconds: Long = TIMEOUT_SECONDS
        ): String {
            var process: java.lang.Process? = null
            return try {
                process = ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start()
                val proc = process
                val buffer = ByteArrayOutputStream()
                val readerThread = Thread {
                    try {
                        proc.inputStream.use { stream ->
                            val chunk = ByteArray(4096)
                            var remaining = MAX_OUTPUT_BYTES
                            while (remaining > 0) {
                                val read = stream.read(chunk, 0, minOf(chunk.size, remaining))
                                if (read <= 0) break
                                buffer.write(chunk, 0, read)
                                remaining -= read
                            }
                        }
                    } catch (e: Exception) {
                        Log.d(TAG, "ShellRunner stream read stopped: ${e.message}")
                    }
                }
                readerThread.isDaemon = true
                readerThread.start()

                val finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    readerThread.join(500L)
                    return "error=timeout"
                }
                readerThread.join(1000L)
                val outText = buffer.toString(Charsets.UTF_8.name())
                if (failOnNonZeroExit && proc.exitValue() != 0) {
                    "error=exit_${proc.exitValue()}${if (outText.isNotBlank()) ": ${outText.trim().take(160)}" else ""}"
                } else {
                    outText
                }
            } catch (e: Exception) {
                Log.w(TAG, "ShellRunner failed for ${command.firstOrNull()}", e)
                "error=${e.message ?: "unknown"}"
            } finally {
                process?.destroy()
            }
        }
    }

    companion object {
        const val TAG = "VexelDaemonService"
        private const val MAX_BINDER_RESPONSE_BYTES = 256 * 1024
        private const val MAX_LAYER_NAME_LEN = 256
        private val LAYER_NAME_REGEX = Regex("^[A-Za-z0-9_.\\[\\]()/#:@$ -]+$")
        private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
        private val SAFE_ARG_REGEX = Regex("^[A-Za-z0-9_.\\-]+$")
        private val SAFE_VALUE_REGEX = Regex("^[A-Za-z0-9_\\-]{1,32}$")
        private val CPU_DIR_REGEX = Regex("^cpu\\d+$")
        const val BATCH_KEY_PREFIX = "@@K:"
        const val BATCH_MARKER = "@@END@@"
        private val ALLOWED_GAME_MODES = setOf("0", "1", "2", "3")
        private val ALLOWED_VM_WRITE_PATHS = setOf(
            "/proc/sys/vm/swappiness",
            "/proc/sys/vm/vfs_cache_pressure",
            "/proc/sys/vm/overcommit_memory",
            "/proc/sys/vm/dirty_ratio",
            "/proc/sys/vm/dirty_background_ratio",
            "/proc/sys/vm/watermark_scale_factor",
            "/proc/sys/vm/extra_free_kbytes",
            "/sys/block/zram0/comp_algorithm"
        )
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
        private val ALLOWED_EXISTS_PATHS = setOf(
            "/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor",
            "/sys/devices/system/cpu/cpufreq/policy0/scaling_governor",
            "/proc/sys/vm/swappiness",
            "/system/bin/reboot",
            "/vendor/bin/reboot",
            "/system/bin/setprop"
        )
        private val ALLOWED_READ_PATHS = setOf(
            "/proc/stat",
            "/proc/diskstats",
            "/proc/vmstat",
            "/proc/swaps",
            "/proc/meminfo",
            "/sys/block/zram0/disksize",
            "/sys/block/zram0/mm_stat",
            "/sys/block/zram0/comp_algorithm",
            "/sys/block/zram0/backing_dev",
            "/sys/block/zram0/bd_stat",
            "/sys/block/mmcblk0/device/life_time",
            "/sys/block/mmcblk0/device/pre_eol_info",
            "/sys/block/sda/device/model",
            "/sys/block/sda/device/rev",
            "/sys/class/scsi_device/0:0:0:0/device/health_descriptor/life_time_estimation_a",
            "/sys/class/scsi_device/0:0:0:0/device/health_descriptor/life_time_estimation_b",
            "/sys/class/scsi_device/0:0:0:0/device/health_descriptor/eol_info",
            "/proc/sys/vm/swappiness",
            "/proc/sys/vm/vfs_cache_pressure",
            "/proc/sys/vm/overcommit_memory",
            "/proc/sys/vm/dirty_ratio",
            "/proc/sys/vm/dirty_background_ratio",
            "/proc/sys/vm/watermark_scale_factor",
            "/proc/sys/vm/extra_free_kbytes"
        )
        private val UFS_HEALTH_NODE_REGEX = Regex(
            "^/sys/(devices/platform/soc/[A-Za-z0-9_.\\-]+\\.ufshc/health_descriptor|block/sda/device/health_descriptor)/(life_time_estimation_[ab]|eol_info)$"
        )
    }
}
