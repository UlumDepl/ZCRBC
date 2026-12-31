package com.pikoforge.vexel.core

import android.util.Log
import com.topjohnwu.superuser.Shell

/**
 * Root-shell wrapper based on libsu 6.0.0. Every write is validated by [NodeValidator]
 * before reaching the shell, and verified by read-back after writing.
 * When root is unavailable, all write operations return [TweakResult.RootUnavailable]
 * while reads still work in read-only mode.
 */
class RootShell(private val verbose: Boolean = false) {

    init {
        configureDefaultBuilder(verbose)
    }

    /** Returns true when a root shell has been granted. */
    fun isRootAvailable(): Boolean {
        return try {
            Shell.isAppGrantedRoot() == true
        } catch (e: Exception) {
            Log.w(TAG, "Root check failed", e)
            false
        }
    }

    /**
 * Verifikasi Root sungguhan: uid=0 dari `id` plus tulis-baca uji di
 * /data/local/tmp. Dipakai hanya mode Root; tidak ada fallback Shizuku.
 */
fun probeRoot(): RootProbe {
    val granted = try {
        Shell.isAppGrantedRoot() == true
    } catch (e: Exception) {
        Log.w(TAG, "Root check failed", e)
        false
    }
    if (!granted) {
        return RootProbe(false, "", false, "Akses root belum diizinkan")
    }
    val uidLine = runShell("id")
    if (!uidLine.contains("uid=0")) {
        return RootProbe(false, uidLine, false, "Shell bukan UID 0")
    }
    val probePath = "/data/local/tmp/vexel_rw_probe"
    val token = System.currentTimeMillis().toString()
    val written = runShell("printf '%s' '$token' > '$probePath' && cat '$probePath'")
    val writable = written == token
    runShell("rm -f '$probePath'")
    return RootProbe(
        granted = true,
        uidLine = uidLine,
        writable = writable,
        detail = if (writable) "uid=0 dan baca-tulis terverifikasi" else "Proses baca-tulis gagal"
    )
}

private fun runShell(command: String): String = try {
    val out = mutableListOf<String>()
    val err = mutableListOf<String>()
    val result = Shell.cmd(command).to(out, err).exec()
    if (result.isSuccess) out.joinToString("\n").trim() else err.joinToString(" ").trim()
} catch (e: Exception) {
    Log.w(TAG, "Shell command failed: $command", e)
    ""
}

/**
 * Read a sysfs/proc node value. Returns empty string on failure.
 */
    fun readNode(path: String): String {
        if (!NodeValidator.isPathValid(path)) {
            return ""
        }
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd("cat '$path'").to(out, err).exec()
            if (result.isSuccess) {
                out.joinToString("\n").trim()
            } else {
                ""
            }
        } catch (e: Exception) {
            Log.w(TAG, "readNode failed for $path", e)
            ""
        }
    }

    /**
     * Baca banyak node dalam satu proses shell. Hanya memakai path yang lolos
     * NodeValidator; hasil berpasangan path + isi. Kosong jika root tidak ada.
     */
    fun readNodes(paths: List<String>): Map<String, String> {
        if (!isRootAvailable()) return emptyMap()
        val valid = paths.filter { NodeValidator.isPathValid(it) }
        if (valid.isEmpty()) return emptyMap()
        val script = valid.joinToString("\n") { path ->
            "printf '%s\\n' '$path'; cat '$path'"
        }
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(script).to(out, err).exec()
            if (!result.isSuccess) return emptyMap()
            val lines = out.joinToString("\n").trim().lines()
            val resultMap = linkedMapOf<String, String>()
            var index = 0
            while (index < lines.size) {
                val path = lines[index].trim()
                if (path in valid && index + 1 < lines.size) {
                    resultMap[path] = lines[index + 1].trim()
                    index += 2
                } else {
                    index++
                }
            }
            resultMap
        } catch (e: Exception) {
            Log.w(TAG, "readNodes failed", e)
            emptyMap()
        }
    }

    /**
     * Write [value] to [path]. Validates path and value via [NodeValidator],
     * writes through libsu command API, then reads back to verify.
     */
    fun writeNode(path: String, value: String): TweakResult {
        if (!isRootAvailable()) {
            return TweakResult.RootUnavailable
        }
        if (!NodeValidator.isPathValid(path)) {
            return TweakResult.Unsupported(path, "Path not in allowlist")
        }
        if (!NodeValidator.isValueValid(value)) {
            return TweakResult.InvalidValue(path, value, "Value contains unsafe characters")
        }

        val before = readNode(path)
        val escapedValue = value.replace("'", "'\\''")
        val cmd = "printf '%s' '$escapedValue' > '$path'"

        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(cmd).to(out, err).exec()
            if (!result.isSuccess) {
                return TweakResult.IoError(
                    path,
                    "Shell command failed (code ${result.code}): ${err.joinToString(" ")}"
                )
            }
            val after = readNode(path)
            if (after == value) {
                TweakResult.Success("Wrote $value to $path (before: $before)")
            } else {
                TweakResult.IoError(path, "Read-back mismatch: expected '$value', got '$after'")
            }
        } catch (e: SecurityException) {
            TweakResult.PermissionDenied(path)
        } catch (e: Exception) {
            TweakResult.IoError(path, e.message ?: "Unknown error")
        }
    }

    companion object {
        private const val TAG = "VexelRootShell"
        private const val SHELL_TIMEOUT_SECONDS = 10L
        @Volatile
        private var configured = false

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
