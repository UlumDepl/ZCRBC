package com.pikoforge.vexel.daemon

import android.content.Context
import android.os.Process
import android.util.Log
import com.pikoforge.vexel.core.NativeEngine
import kotlin.system.exitProcess

/**
 * Implementasi Shizuku UserService yang meng-extend IVexelDaemonService.Stub() langsung.
 * Dijalankan oleh Shizuku di proses app_process terpisah (uid=2000 atau uid=0) tanpa
 * lifecycle android.app.Service. Tidak menggunakan shell string bebas.
 */
class VexelDaemonService() : IVexelDaemonService.Stub() {

    private var serviceContext: Context? = null
    private val nativeEngine: NativeEngine by lazy { NativeEngine() }

    /** Konstruktor opsional untuk Shizuku 12+/13+ yang menyuntikkan Context. */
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
        if (targetPackage.isNotEmpty() && !PACKAGE_REGEX.matches(targetPackage)) {
            return "error=invalid_package_name"
        }
        return ShellRunner.run(listOf("dumpsys", "SurfaceFlinger", "--list"))
    }

    override fun sampleSurfaceFlingerLatency(layerName: String): String {
        if (!LAYER_NAME_REGEX.matches(layerName)) {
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

    /** Runner perintah berbasis daftar argumen tanpa shell interpreter. */
    private object ShellRunner {
        fun run(command: List<String>): String {
            return try {
                val process = ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start()
                val output = process.inputStream.bufferedReader().use { it.readText() }
                process.waitFor()
                output
            } catch (e: Exception) {
                Log.w(TAG, "ShellRunner failed for ${command.firstOrNull()}", e)
                "error=${e.message ?: "unknown"}"
            }
        }
    }

    companion object {
        const val TAG = "VexelDaemonService"
        private val LAYER_NAME_REGEX = Regex("^[A-Za-z0-9_.\\[\\]()/#-]+$")
        private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
        private val SAFE_ARG_REGEX = Regex("^[A-Za-z0-9_.\\-]+$")
        private val ALLOWED_GAME_MODES = setOf("0", "1", "2", "3")
    }
}
