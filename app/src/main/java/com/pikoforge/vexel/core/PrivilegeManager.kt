package com.pikoforge.vexel.core

import android.content.Context
import com.pikoforge.vexel.core.ShizukuConnectionStatus.Binding
import com.pikoforge.vexel.core.ShizukuConnectionStatus.Connected
import com.pikoforge.vexel.core.ShizukuConnectionStatus.Error
import com.pikoforge.vexel.core.ShizukuConnectionStatus.NotEnabled
import com.pikoforge.vexel.core.ShizukuConnectionStatus.NotInstalled
import com.pikoforge.vexel.core.ShizukuConnectionStatus.ShizukuPermissionDenied
import com.pikoforge.vexel.core.ShizukuConnectionStatus.Unknown

/**
 * Tingkat akses paket aplikasi.
 */
enum class AccessLevel {
    FULL_ACCESS,    // ROOT atau SHIZUKU serverUid == 0: pembacaan /sys /proc penuh + kontrol kernel
    LITE_SHIZUKU,   // SHIZUKU serverUid == 2000: non-root ringan, sumber langsung saja
    READ_ONLY       // Tanpa root maupun Shizuku: fallback API Android
}

/**
 * Menyimpan status hak akses berjenjang dengan perbedaan serverUid Shizuku (0 vs 2000).
 */
class PrivilegeManager(
    private val context: Context,
    private val rootShell: RootShell,
    private val shizukuBridge: ShizukuBridge
) {

    var accessLevel: AccessLevel = AccessLevel.READ_ONLY
        private set

    /** UID server Shizuku (0 = root, 2000 = shell, -1 = tidak diketahui/tidak terhubung). */
    var serverUid: Int = -1
        private set

    init {
        evaluateLevel()
        shizukuBridge.setStatusCallback { status ->
            when (status) {
                is Connected -> {
                    serverUid = status.serverUid
                    accessLevel = when {
                        rootShell.isRootAvailable() || serverUid == 0 -> AccessLevel.FULL_ACCESS
                        serverUid == 2000 -> AccessLevel.LITE_SHIZUKU
                        else -> AccessLevel.READ_ONLY
                    }
                }
                is ShizukuPermissionDenied,
                is NotEnabled,
                is NotInstalled,
                is Error,
                is Binding,
                is Unknown -> {
                    serverUid = -1
                    accessLevel = if (rootShell.isRootAvailable()) {
                        AccessLevel.FULL_ACCESS
                    } else {
                        AccessLevel.READ_ONLY
                    }
                }
            }
        }
    }

    private fun evaluateLevel() {
        accessLevel = when {
            rootShell.isRootAvailable() -> {
                serverUid = 0
                AccessLevel.FULL_ACCESS
            }
            shizukuBridge.isDaemonBound() && serverUid == 0 -> AccessLevel.FULL_ACCESS
            shizukuBridge.isDaemonBound() && serverUid == 2000 -> AccessLevel.LITE_SHIZUKU
            else -> AccessLevel.READ_ONLY
        }
    }

    fun getLevel(): AccessLevel = accessLevel
    fun isFullAccess(): Boolean = accessLevel == AccessLevel.FULL_ACCESS
    fun isLiteShizuku(): Boolean = accessLevel == AccessLevel.LITE_SHIZUKU
    fun isReadOnly(): Boolean = accessLevel == AccessLevel.READ_ONLY

    /** Label ringkas untuk mode akses tanpa keterangan dalam kurung. */
    fun modeLabel(): String = when (accessLevel) {
        AccessLevel.FULL_ACCESS -> when (serverUid) {
            0 -> if (rootShell.isRootAvailable()) "Root Engine" else "Shizuku Root"
            else -> "Shizuku Root"
        }
        AccessLevel.LITE_SHIZUKU -> "Shizuku UID 2000"
        AccessLevel.READ_ONLY -> "Read-Only"
    }

    companion object {
        @Volatile
        private var instance: PrivilegeManager? = null

        fun init(context: Context, rootShell: RootShell, shizukuBridge: ShizukuBridge) {
            instance = PrivilegeManager(context, rootShell, shizukuBridge)
        }

        val level: AccessLevel
            get() = instance?.accessLevel ?: AccessLevel.READ_ONLY

        val currentServerUid: Int
            get() = instance?.serverUid ?: -1
    }
}

/**
 * Tingkat visibilitas kartu GPU berdasarkan status beban dan frekuensi GPU.
 */
enum class GpuCardVisibility {
    HIDDEN,        // Sembunyikan sepenuhnya tanpa spacer kosong atau label error
    PARTIAL_LOAD,  // Hanya beban GPU yang valid
    PARTIAL_FREQ,  // Hanya frekuensi GPU yang valid
    FULL           // Keduanya valid
}

/**
 * Fungsi murni untuk menentukan visibilitas kartu GPU.
 * Dapat diuji di JVM tanpa dependensi Android.
 */
fun resolveGpuCardVisibility(
    gpuLoadStatus: ReadStatus,
    gpuFreqStatus: ReadStatus,
    probeCompleted: Boolean
): GpuCardVisibility {
    if (!probeCompleted) {
        return GpuCardVisibility.HIDDEN
    }
    val loadUnsupported = gpuLoadStatus == ReadStatus.UNSUPPORTED ||
        gpuLoadStatus == ReadStatus.DENIED
    val freqUnsupported = gpuFreqStatus == ReadStatus.UNSUPPORTED ||
        gpuFreqStatus == ReadStatus.DENIED
    if (loadUnsupported && freqUnsupported) {
        return GpuCardVisibility.HIDDEN
    }
    if (gpuLoadStatus == ReadStatus.OK && gpuFreqStatus != ReadStatus.OK) {
        return GpuCardVisibility.PARTIAL_LOAD
    }
    if (gpuFreqStatus == ReadStatus.OK && gpuLoadStatus != ReadStatus.OK) {
        return GpuCardVisibility.PARTIAL_FREQ
    }
    if (gpuLoadStatus == ReadStatus.OK && gpuFreqStatus == ReadStatus.OK) {
        return GpuCardVisibility.FULL
    }
    return GpuCardVisibility.HIDDEN
}

/** Label ringkas untuk visibilitas kartu GPU tanpa keterangan dalam kurung. */
fun gpuCardVisibilityLabel(v: GpuCardVisibility): String = when (v) {
    GpuCardVisibility.HIDDEN -> "Tersembunyi"
    GpuCardVisibility.PARTIAL_LOAD -> "Parsial Beban"
    GpuCardVisibility.PARTIAL_FREQ -> "Parsial Frekuensi"
    GpuCardVisibility.FULL -> "Penuh"
}
