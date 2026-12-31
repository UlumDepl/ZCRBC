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
        if (!SAFE_ARG_REGEX.matches(arg)) {
            return "error=invalid_arg"
        }
        val cmd = when (commandKey) {
            "grant_usage_stats" -> {
                if (!PACKAGE_REGEX.matches(arg)) return "error=invalid_package"
                listOf("appops", "set", arg, "android:usage_stats", "allow")
            }
            "set_game_mode" -> {
                if (arg !in ALLOWED_GAME_MODES) return "error=invalid_game_mode"
                listOf("settings", "put", "global", "game_mode", arg)
            }
            "trim_cache" -> {
                if (!PACKAGE_REGEX.matches(arg)) return "error=invalid_package"
                listOf("cmd", "activity", "trim-processes", arg)
            }
            else -> return "error=unknown_command_key"
        }
        return ShellRunner.run(cmd)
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

        fun run(command: List<String>): String {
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

                val finished = proc.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    readerThread.join(500L)
                    return "error=timeout"
                }
                readerThread.join(1000L)
                buffer.toString(Charsets.UTF_8.name())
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
        private val ALLOWED_GAME_MODES = setOf("0", "1", "2", "3")
    }
}
