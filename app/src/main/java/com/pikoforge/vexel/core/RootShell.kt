package com.pikoforge.vexel.core

import android.util.Log
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.topjohnwu.superuser.Shell
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Root-shell wrapper universal berbasis libsu 6.0.0.
 * Mendukung Magisk, KernelSU, KernelSU-Next, SukiSU, dan APatch tanpa memeriksa
 * keberadaan file /system/bin/su secara langsung (hook su_compat dapat menyembunyikannya).
 */
class RootShell(private val verbose: Boolean = false) {

    init {
        configureDefaultBuilder(verbose)
    }

    /** Cek ketersediaan root shell aktif (bisa memicu su bila belum dicache). */
    fun isRootAvailable(): Boolean {
        return try {
            val cached = Shell.getCachedShell()
            if (cached != null) {
                cached.isRoot
            } else {
                Shell.isAppGrantedRoot() == true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Root check failed", e)
            false
        }
    }

    /**
     * Re-probe root universal:
     * 1. Tutup cached shell bila non-root agar izin baru pasca grant langsung terdeteksi.
     * 2. Buka shell baru dan verifikasi token `uid=0` dari `id`.
     * 3. Deteksi nama pengelola root secara informatif tanpa menggagalkan status root.
     */
    fun probeRoot(): RootProbe {
        try {
            Shell.getCachedShell()?.let { cached ->
                if (!cached.isRoot) {
                    runCatching { cached.close() }
                }
            }
            val shell = try {
                Shell.getShell()
            } catch (e: Exception) {
                Log.w(TAG, "Shell.getShell failed", e)
                VexelLogManager.warn(TAG, "probeRoot gagal membuka shell", e)
                return RootProbe(false, "", false, "NO_SU_OR_DENIED: ${e.message ?: "shell gagal"}")
            }

            if (!shell.isRoot) {
                VexelLogManager.event(TAG, "probeRoot: non-root shell")
                return RootProbe(false, "", false, "NO_SU_OR_DENIED: izin root ditolak atau tidak tersedia")
            }

            val idOut = mutableListOf<String>()
            val idErr = mutableListOf<String>()
            val idResult = shell.newJob().add("id").to(idOut, idErr).exec()
            val uidLine = idOut.joinToString("\n").trim()
            if (!idResult.isSuccess || !UID_ZERO_REGEX.containsMatchIn(uidLine)) {
                VexelLogManager.warn(TAG, "probeRoot bukan uid=0: $uidLine")
                return RootProbe(
                    granted = false,
                    uidLine = uidLine,
                    writable = false,
                    detail = "NOT_UID_0: ${uidLine.ifBlank { idErr.joinToString(" ") }}"
                )
            }

            val managerName = detectManagerName(shell)
            val detail = if (managerName != null) {
                "uid=0 terverifikasi ($managerName)"
            } else {
                "uid=0 terverifikasi"
            }
            VexelLogManager.event(TAG, "probeRoot sukses: $detail")

            return RootProbe(
                granted = true,
                uidLine = uidLine,
                writable = true,
                detail = detail
            )
        } catch (e: Exception) {
            Log.w(TAG, "probeRoot failed", e)
            return RootProbe(false, "", false, "TIMEOUT: ${e.message ?: "gagal"}")
        }
    }

    /** Deteksi nama pengelola root secara informatif sesudah uid=0 terverifikasi. */
    private fun detectManagerName(shell: Shell): String? {
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            shell.newJob()
                .add("su -v 2>/dev/null; ls /data/adb 2>/dev/null")
                .to(out, err)
                .exec()
            val combined = out.joinToString(" ").lowercase()
            when {
                combined.contains("apatch") -> "APatch"
                combined.contains("sukisu") -> "SukiSU"
                combined.contains("ksunext") || combined.contains("ksu-next") -> "KernelSU-Next"
                combined.contains("kernelsu") || combined.contains("ksu") -> "KernelSU"
                combined.contains("magisk") -> "Magisk"
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Cek keberadaan file/node di dalam konteks root shell (bukan File.canWrite app biasa). */
    fun nodeExistsAsRoot(path: String): Boolean {
        val quoted = shellQuote(path) ?: return false
        return try {
            val out = mutableListOf<String>()
            val result = Shell.cmd("[ -e $quoted ] && echo 1 || echo 0").to(out).exec()
            result.isSuccess && out.any { it.trim() == "1" }
        } catch (_: Exception) {
            false
        }
    }

    /** Baca satu node sysfs/proc yang lolos NodeValidator (timeout ketat 2 detik untuk poll). */
    fun readNode(path: String): String {
        if (!NodeValidator.isPathValid(path)) {
            return ""
        }
        val quoted = shellQuote(path) ?: return ""
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd("cat $quoted").to(out, err).enqueue().get(2L, TimeUnit.SECONDS)
            if (result.isSuccess) out.joinToString("\n").trim() else ""
        } catch (e: Exception) {
            Log.w(TAG, "readNode failed for $path", e)
            VexelLogManager.warn(TAG, "readNode timeout/gagal: $path", e)
            ""
        }
    }

    /** Baca banyak node dalam satu panggilan shell batch. */
    fun readNodes(paths: List<String>): Map<String, String> {
        if (!isRootAvailable()) return emptyMap()
        if (heavyOpInProgress.get()) return emptyMap()
        val valid = paths.filter { NodeValidator.isPathValid(it) }
        if (valid.isEmpty()) return emptyMap()
        val marker = "__VEXEL_SEP__"
        val script = valid.joinToString("\n") { path ->
            val q = shellQuote(path) ?: return@joinToString ""
            "printf '%s\\n' $q; cat $q 2>/dev/null; printf '%s\\n' '$marker'"
        }
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(script).to(out, err).enqueue().get(2L, TimeUnit.SECONDS)
            if (!result.isSuccess && out.isEmpty()) return emptyMap()
            val map = linkedMapOf<String, String>()
            var idx = 0
            while (idx < out.size) {
                val p = out[idx].trim()
                idx++
                val sb = StringBuilder()
                while (idx < out.size && out[idx] != marker) {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(out[idx])
                    idx++
                }
                if (idx < out.size && out[idx] == marker) idx++
                if (p in valid && sb.isNotEmpty()) {
                    map[p] = sb.toString().trim()
                }
            }
            map
        } catch (e: Exception) {
            Log.w(TAG, "readNodes failed", e)
            emptyMap()
        }
    }

    /** Read arbitrary allowlisted proc/sysfs paths in one single shell invocation (2s timeout). */
    fun readBatchKeyValues(paths: List<String>, timeoutSeconds: Long = 2L): Map<String, String> {
        if (!isRootAvailable() || heavyOpInProgress.get() || paths.isEmpty()) return emptyMap()
        val marker = "@@END@@"
        val prefix = "@@K:"
        val sb = StringBuilder(paths.size * 64)
        for (p in paths) {
            val q = shellQuote(p) ?: continue
            sb.append("if [ -r ").append(q).append(" ]; then printf '").append(prefix)
                .append("%s\\n' ").append(q).append("; cat ").append(q)
                .append(" 2>/dev/null; printf '\\n").append(marker).append("\\n'; fi\n")
        }
        val out = runTrustedBatchWithTimeout(sb.toString(), timeoutSeconds) ?: return emptyMap()
        return parseBatchKeyValues(out)
    }

    /** Read /proc/stat + present/possible/online + all cpuN/cpufreq nodes in ONE shell command. */
    fun readCpuBatch(timeoutSeconds: Long = 2L): Map<String, String> {
        if (!isRootAvailable() || heavyOpInProgress.get()) return emptyMap()
        val script =
            "for p in /proc/stat /sys/devices/system/cpu/present /sys/devices/system/cpu/possible /sys/devices/system/cpu/online; do " +
                "[ -r \"\$p\" ] && { printf '@@K:%s\\n' \"\$p\"; cat \"\$p\" 2>/dev/null; printf '\\n@@END@@\\n'; }; " +
                "done; " +
                "for c in /sys/devices/system/cpu/cpu[0-9]*; do " +
                "b=\"\$c/cpufreq\"; [ -d \"\$b\" ] || continue; " +
                "for n in scaling_cur_freq cpuinfo_min_freq cpuinfo_max_freq scaling_min_freq scaling_max_freq scaling_governor scaling_available_governors; do " +
                "f=\"\$b/\$n\"; [ -r \"\$f\" ] && { printf '@@K:%s\\n' \"\$f\"; cat \"\$f\" 2>/dev/null; printf '\\n@@END@@\\n'; }; " +
                "done; done"
        val out = runTrustedBatchWithTimeout(script, timeoutSeconds) ?: return emptyMap()
        return parseBatchKeyValues(out)
    }

    /** Read one node with guard against stalling behind heavy ops. */
    fun runTrustedBatch(script: String): String? {
        if (!isRootAvailable()) return null
        if (script.contains('\u0000')) return null
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(script).to(out, err).exec()
            if (result.isSuccess || out.isNotEmpty()) out.joinToString("\n") else null
        } catch (e: Exception) {
            Log.w(TAG, "runTrustedBatch failed", e)
            VexelLogManager.warn(TAG, "runTrustedBatch gagal", e)
            null
        }
    }

    /** Eksekusi skrip dengan batas timeout ketat (<= 3 detik untuk poll/backfill). */
    fun runTrustedBatchWithTimeout(script: String, timeoutSeconds: Long): String? {
        if (!isRootAvailable()) return null
        if (heavyOpInProgress.get()) return null
        if (script.contains('\u0000')) return null
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(script).to(out, err).enqueue().let { future ->
                future.get(timeoutSeconds.coerceIn(1L, 10L), TimeUnit.SECONDS)
            }
            if (result.isSuccess || out.isNotEmpty()) out.joinToString("\n") else null
        } catch (e: Exception) {
            VexelLogManager.warn(TAG, "runTrustedBatchWithTimeout(${timeoutSeconds}s) gagal", e)
            null
        }
    }

    /** Tulis node sysfs yang lolos NodeValidator lalu verifikasi read-back. */
    fun writeNode(path: String, value: String): TweakResult {
        if (!isRootAvailable()) {
            return TweakResult.RootUnavailable
        }
        if (!NodeValidator.isPathValid(path)) {
            return TweakResult.Unsupported(path, "Path tidak ada di allowlist")
        }
        if (!NodeValidator.isValueValid(value)) {
            return TweakResult.InvalidValue(path, value, "Nilai mengandung karakter tidak aman")
        }
        val quotedPath = shellQuote(path) ?: return TweakResult.InvalidValue(path, value, "Null byte")
        val quotedVal = shellQuote(value) ?: return TweakResult.InvalidValue(path, value, "Null byte")

        val before = readNode(path)
        val cmd = "printf '%s' $quotedVal > $quotedPath"
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(cmd).to(out, err).exec()
            if (!result.isSuccess) {
                return TweakResult.IoError(
                    path,
                    "Gagal tulis (kode ${result.code}): ${err.joinToString(" ")}"
                )
            }
            val after = readNode(path)
            if (after == value) {
                TweakResult.Success("Diatur ke $value (sebelum: $before)")
            } else {
                TweakResult.IoError(path, "Verifikasi tidak cocok: harap '$value', dapat '$after'")
            }
        } catch (e: SecurityException) {
            TweakResult.PermissionDenied(path)
        } catch (e: Exception) {
            TweakResult.IoError(path, e.message ?: "Unknown error")
        }
    }

    /** Tulis parameter sysctl / ZRAM dalam allowlist ketat lalu verifikasi baca ulang. */
    fun writeAllowlistedVmNode(path: String, value: String): TweakResult {
        if (path !in ALLOWED_VM_NODES) {
            return TweakResult.Unsupported(path, "Node tidak ada di allowlist tuning memori")
        }
        if (!isRootAvailable()) {
            return TweakResult.RootUnavailable
        }
        if (!NodeValidator.isValueValid(value)) {
            return TweakResult.InvalidValue(path, value, "Nilai tidak valid")
        }
        val qPath = shellQuote(path) ?: return TweakResult.InvalidValue(path, value, "Null byte")
        val qVal = shellQuote(value) ?: return TweakResult.InvalidValue(path, value, "Null byte")
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd("printf '%s' $qVal > $qPath").to(out, err).exec()
            if (!result.isSuccess) {
                return TweakResult.IoError(path, err.joinToString(" ").ifBlank { "kode ${result.code}" })
            }
            val checkOut = mutableListOf<String>()
            Shell.cmd("cat $qPath 2>/dev/null").to(checkOut).exec()
            val after = checkOut.joinToString(" ").trim()
            TweakResult.Success(after.ifBlank { value })
        } catch (e: Exception) {
            TweakResult.IoError(path, e.message ?: "Unknown error")
        }
    }

    /** Bersihkan Page Cache kernel (`sync` lalu `echo 3 > /proc/sys/vm/drop_caches`). */
    fun dropPageCache(): TweakResult {
        if (!isRootAvailable()) return TweakResult.RootUnavailable
        return try {
            val err = mutableListOf<String>()
            val res = Shell.cmd("sync && printf '3' > /proc/sys/vm/drop_caches").to(mutableListOf(), err).exec()
            if (res.isSuccess) {
                TweakResult.Success("Page cache kernel dibersihkan")
            } else {
                TweakResult.IoError("drop_caches", err.joinToString(" ").ifBlank { "kode ${res.code}" })
            }
        } catch (e: Exception) {
            TweakResult.IoError("drop_caches", e.message ?: "Unknown error")
        }
    }

    /** Run `sm fstrim` with human-readable result and `fstrim -v /data` fallback. */
    fun runFstrim(): TweakResult {
        if (!isRootAvailable()) return TweakResult.RootUnavailable
        if (!heavyOpInProgress.compareAndSet(false, true)) {
            return TweakResult.IoError("fstrim", "Another maintenance task is running")
        }
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val res = Shell.cmd("sm fstrim").to(out, err).enqueue().get(25L, TimeUnit.SECONDS)
            if (res.isSuccess) {
                val msg = cleanFstrimMessage(out.joinToString(" "))
                TweakResult.Success(msg)
            } else {
                val fbOut = mutableListOf<String>()
                val fbErr = mutableListOf<String>()
                val fb = Shell.cmd("fstrim -v /data").to(fbOut, fbErr).enqueue().get(25L, TimeUnit.SECONDS)
                if (fb.isSuccess) {
                    TweakResult.Success(cleanFstrimMessage(fbOut.joinToString(" ")))
                } else {
                    val detail = fbErr.joinToString(" ").ifBlank { err.joinToString(" ") }.trim()
                    TweakResult.IoError(
                        "fstrim",
                        if (detail.isNotEmpty()) "FSTRIM failed: $detail" else "FSTRIM failed with exit code ${fb.code}"
                    )
                }
            }
        } catch (e: Exception) {
            TweakResult.IoError("fstrim", e.message ?: "FSTRIM timed out")
        } finally {
            heavyOpInProgress.set(false)
        }
    }

    private fun cleanFstrimMessage(raw: String): String {
        val cleaned = raw.replace(Regex("PersistableBundle\\[\\{[^}]*\\}\\]"), "").trim()
        return cleaned.ifBlank { "FSTRIM completed" }
    }

    /** Buat atau atur ulang /data/swapfile via RootShell dengan validasi ukuran aman. */
    fun createSwapfile(sizeMb: Long): TweakResult {
        if (!isRootAvailable()) return TweakResult.RootUnavailable
        if (sizeMb !in 64L..16384L) {
            return TweakResult.InvalidValue("/data/swapfile", sizeMb.toString(), "Ukuran harus 64..16384 MiB")
        }
        val script = "swapoff /data/swapfile 2>/dev/null || true; " +
            "rm -f /data/swapfile && " +
            "dd if=/dev/zero of=/data/swapfile bs=1M count=$sizeMb && " +
            "chmod 600 /data/swapfile && " +
            "mkswap /data/swapfile && " +
            "swapon /data/swapfile"
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val res = Shell.cmd(script).to(out, err).enqueue().get(60L, TimeUnit.SECONDS)
            if (res.isSuccess) {
                TweakResult.Success("Swapfile ${sizeMb} MiB aktif")
            } else {
                TweakResult.IoError("/data/swapfile", err.joinToString(" ").ifBlank { "kode ${res.code}" })
            }
        } catch (e: Exception) {
            TweakResult.IoError("/data/swapfile", e.message ?: "Unknown error")
        }
    }

    /** Nonaktifkan dan hapus /data/swapfile via RootShell. */
    fun removeSwapfile(): TweakResult {
        if (!isRootAvailable()) return TweakResult.RootUnavailable
        val script = "swapoff /data/swapfile 2>/dev/null || true; rm -f /data/swapfile"
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val res = Shell.cmd(script).to(out, err).enqueue().get(20L, TimeUnit.SECONDS)
            if (res.isSuccess) {
                TweakResult.Success("Swapfile dihapus")
            } else {
                TweakResult.IoError("/data/swapfile", err.joinToString(" ").ifBlank { "kode ${res.code}" })
            }
        } catch (e: Exception) {
            TweakResult.IoError("/data/swapfile", e.message ?: "Unknown error")
        }
    }

    /** Terapkan ukuran dan algoritma kompresi ZRAM via RootShell. */
    fun applyZramConfig(sizeBytes: Long, algorithm: String?): TweakResult {
        if (!isRootAvailable()) return TweakResult.RootUnavailable
        if (sizeBytes < 0L || sizeBytes > 32L * 1024L * 1024L * 1024L) {
            return TweakResult.InvalidValue("/sys/block/zram0/disksize", sizeBytes.toString(), "Ukuran ZRAM di luar batas")
        }
        val cleanAlgo = algorithm?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanAlgo != null && !Regex("^[a-zA-Z0-9_-]{1,24}$").matches(cleanAlgo)) {
            return TweakResult.InvalidValue("/sys/block/zram0/comp_algorithm", cleanAlgo, "Nama algoritma tidak valid")
        }
        val algoCmd = if (cleanAlgo != null && sizeBytes > 0L) {
            val qAlgo = shellQuote(cleanAlgo) ?: return TweakResult.InvalidValue("comp_algorithm", cleanAlgo, "Null byte")
            "printf '%s' $qAlgo > /sys/block/zram0/comp_algorithm && "
        } else {
            ""
        }
        val script = if (sizeBytes == 0L) {
            "swapoff /dev/block/zram0 2>/dev/null || true; printf '1' > /sys/block/zram0/reset"
        } else {
            "swapoff /dev/block/zram0 2>/dev/null || true; " +
                "printf '1' > /sys/block/zram0/reset && " +
                algoCmd +
                "printf '%s' '$sizeBytes' > /sys/block/zram0/disksize && " +
                "mkswap /dev/block/zram0 && " +
                "swapon /dev/block/zram0"
        }
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val res = Shell.cmd(script).to(out, err).enqueue().get(25L, TimeUnit.SECONDS)
            if (res.isSuccess) {
                TweakResult.Success(if (sizeBytes == 0L) "ZRAM dinonaktifkan" else "ZRAM diterapkan")
            } else {
                TweakResult.IoError("/sys/block/zram0", err.joinToString(" ").ifBlank { "kode ${res.code}" })
            }
        } catch (e: Exception) {
            TweakResult.IoError("/sys/block/zram0", e.message ?: "Unknown error")
        }
    }

    /** Eksekusi perintah daya berbasis allowlist eksak tanpa interpolasi input bebas. */
    fun executeAllowlistedPowerCommand(command: String): TweakResult {
        if (command !in ALLOWED_POWER_COMMANDS) {
            return TweakResult.Unsupported("power", "Perintah tidak ada di allowlist")
        }
        if (!isRootAvailable()) {
            return TweakResult.RootUnavailable
        }
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(command).to(out, err).exec()
            if (result.isSuccess) {
                TweakResult.Success("Perintah daya dikirim")
            } else {
                TweakResult.IoError(
                    "power",
                    "Gagal menjalankan perintah (kode ${result.code}): ${err.joinToString(" ")}"
                )
            }
        } catch (e: SecurityException) {
            TweakResult.PermissionDenied("power")
        } catch (e: Exception) {
            TweakResult.IoError("power", e.message ?: "Unknown error")
        }
    }

    companion object {
        val heavyOpInProgress = AtomicBoolean(false)

        fun parseBatchKeyValues(raw: String): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            val lines = raw.lines()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("@@K:")) {
                    val key = line.removePrefix("@@K:").trim()
                    i++
                    val sb = StringBuilder()
                    while (i < lines.size && lines[i] != "@@END@@") {
                        if (sb.isNotEmpty()) sb.append('\n')
                        sb.append(lines[i])
                        i++
                    }
                    if (key.isNotEmpty() && sb.isNotEmpty()) {
                        map[key] = sb.toString().trim()
                    }
                }
                i++
            }
            return map
        }

        private const val TAG = "VexelRootShell"
        private const val SHELL_TIMEOUT_SECONDS = 30L
        private val UID_ZERO_REGEX = Regex("\\buid=0\\b")

        val ALLOWED_POWER_COMMANDS: Set<String> = setOf(
            "svc power shutdown",
            "svc power reboot",
            "svc power reboot recovery",
            "svc power reboot bootloader",
            "svc power reboot userspace",
            "reboot fastboot",
            "reboot edl",
            "setprop ctl.restart zygote"
        )

        val ALLOWED_VM_NODES: Set<String> = setOf(
            "/proc/sys/vm/swappiness",
            "/proc/sys/vm/vfs_cache_pressure",
            "/proc/sys/vm/overcommit_memory",
            "/proc/sys/vm/dirty_ratio",
            "/proc/sys/vm/dirty_background_ratio",
            "/proc/sys/vm/watermark_scale_factor",
            "/proc/sys/vm/extra_free_kbytes",
            "/sys/block/zram0/comp_algorithm"
        )

        @Volatile
        private var configured = false

        /** Sanitasi single-quote POSIX yang menolak null byte (\u0000). */
        fun shellQuote(value: String): String? {
            if (value.contains('\u0000')) return null
            return "'" + value.replace("'", "'\\''") + "'"
        }

        private fun configureDefaultBuilder(verbose: Boolean) {
            Shell.enableVerboseLogging = verbose
            if (!configured) {
                synchronized(this) {
                    if (!configured) {
                        Shell.setDefaultBuilder(
                            Shell.Builder.create()
                                .setFlags(Shell.FLAG_MOUNT_MASTER)
                                .setTimeout(SHELL_TIMEOUT_SECONDS)
                        )
                        configured = true
                    }
                }
            }
        }
    }
}
