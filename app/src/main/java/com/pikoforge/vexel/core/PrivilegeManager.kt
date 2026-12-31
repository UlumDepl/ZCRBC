package com.pikoforge.vexel.core

import android.content.Context
import android.util.Log
import com.pikoforge.vexel.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.pikoforge.vexel.core.ShizukuConnectionStatus.Connected

/**
 * Tingkat akses paket aplikasi.
 */
enum class AccessLevel {
    FULL_ACCESS,
    LITE_SHIZUKU,
    READ_ONLY
}

/**
 * Hasil verifikasi Root: uid=0 nyata plus probe baca-tulis, tanpa jalur Shizuku.
 */
data class RootProbe(
    val granted: Boolean,
    val uidLine: String,
    val writable: Boolean,
    val detail: String
)

/**
 * Mesin hak akses tiga mode. Mode dipilih pengguna dan disimpan permanen.
 * Dasar: hanya API Android, tanpa probe root/Shizuku.
 * Shizuku: hanya binder Shizuku, tanpa su.
 * Root: hanya su, verifikasi uid=0 dan tulis, tidak pernah jatuh ke Shizuku.
 */
class PrivilegeManager(
    private val context: Context,
    private val rootShell: RootShell,
    private val shizukuBridge: ShizukuBridge,
    private val settings: SettingsStore
) {

    var accessLevel: AccessLevel = AccessLevel.READ_ONLY
        private set

    var serverUid: Int = -1
        private set

    var canWrite: Boolean = false
        private set

    var lastStatus: String = "Belum diverifikasi"
        private set

    private val _accessLevelFlow = MutableStateFlow(accessLevel)
    val accessLevelFlow: StateFlow<AccessLevel> = _accessLevelFlow.asStateFlow()

    private val _canWriteFlow = MutableStateFlow(false)
    val canWriteFlow: StateFlow<Boolean> = _canWriteFlow.asStateFlow()

    private val _statusFlow = MutableStateFlow(lastStatus)
    val statusFlow: StateFlow<String> = _statusFlow.asStateFlow()

    val modeFlow = settings.privilegeModeFlow

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        evaluate()
        scope.launch {
            settings.privilegeModeFlow.collect { evaluate() }
        }
        shizukuBridge.setStatusCallback {
            // Root tidak pernah memakai Shizuku. Dasar tidak pernah memakai keduanya.
            if (settings.getPrivilegeMode() == PrivilegeMode.SHIZUKU ||
                settings.getPrivilegeMode() == PrivilegeMode.ROOT
            ) {
                evaluate()
            }
        }
    }

    fun setMode(mode: PrivilegeMode) {
        settings.setPrivilegeMode(mode)
        evaluate()
    }

    fun refresh() = evaluate()

    fun evaluate() {
        val mode = settings.getPrivilegeMode()
        when (mode) {
            PrivilegeMode.BASIC -> {
                accessLevel = AccessLevel.READ_ONLY
                serverUid = -1
                canWrite = false
                lastStatus = "Dasar: API standar, tanpa su atau Shizuku"
            }
            PrivilegeMode.SHIZUKU -> {
                val status = shizukuBridge.connectionStatus
                if (status is Connected) {
                    serverUid = status.serverUid
                    canWrite = status.serverUid == 0
                    accessLevel = if (canWrite) AccessLevel.FULL_ACCESS else AccessLevel.LITE_SHIZUKU
                    lastStatus = if (canWrite) "Shizuku baca-tulis" else "Shizuku baca-saja"
                } else {
                    serverUid = -1
                    canWrite = false
                    accessLevel = AccessLevel.READ_ONLY
                    lastStatus = when (status) {
                        com.pikoforge.vexel.core.ShizukuConnectionStatus.NotInstalled -> "Shizuku belum terpasang"
                        com.pikoforge.vexel.core.ShizukuConnectionStatus.NotEnabled -> "Shizuku belum diaktifkan"
                        com.pikoforge.vexel.core.ShizukuConnectionStatus.ShizukuPermissionDenied -> "Izin Shizuku ditolak"
                        is com.pikoforge.vexel.core.ShizukuConnectionStatus.Error -> "Shizuku gagal terhubung"
                        else -> "Shizuku belum terhubung"
                    }
                }
            }
            PrivilegeMode.ROOT -> {
                val probe = rootShell.probeRoot()
                if (probe.granted && probe.writable) {
                    accessLevel = AccessLevel.FULL_ACCESS
                    serverUid = 0
                    canWrite = true
                    lastStatus = probe.detail
                } else if (probe.granted) {
                    accessLevel = AccessLevel.READ_ONLY
                    serverUid = 0
                    canWrite = false
                    lastStatus = "Root terbaca, tulis gagal: ${probe.detail}"
                } else {
                    accessLevel = AccessLevel.READ_ONLY
                    serverUid = -1
                    canWrite = false
                    lastStatus = "Root belum terakses: ${probe.detail}"
                }
            }
        }
        _accessLevelFlow.value = accessLevel
        _canWriteFlow.value = canWrite
        _statusFlow.value = lastStatus
    }

    fun isFullAccess(): Boolean = accessLevel == AccessLevel.FULL_ACCESS

    fun isLiteShizuku(): Boolean = accessLevel == AccessLevel.LITE_SHIZUKU

    fun getLevel(): AccessLevel = accessLevel

    fun modeName(): String = settings.getPrivilegeMode().displayName

    fun modeLabel(): String = "${settings.getPrivilegeMode().displayName} ${if (canWrite) "Baca-Tulis" else "Baca-Saja"}"

    fun release() {
        scope.cancel()
    }

    companion object {
        @Volatile
        private var instance: PrivilegeManager? = null

        fun init(
            context: Context,
            rootShell: RootShell,
            shizukuBridge: ShizukuBridge,
            settings: SettingsStore
        ): PrivilegeManager {
            return instance ?: synchronized(this) {
                instance ?: PrivilegeManager(context, rootShell, shizukuBridge, settings).also {
                    instance = it
                }
            }
        }

        val level: AccessLevel
            get() = instance?.accessLevel ?: AccessLevel.READ_ONLY

        val currentServerUid: Int
            get() = instance?.serverUid ?: -1
    }
}

/**
 * Visibilitas kartu GPU berdasarkan status beban dan frekuensi GPU.
 */
enum class GpuCardVisibility {
    HIDDEN,
    PARTIAL_LOAD,
    PARTIAL_FREQ,
    FULL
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
