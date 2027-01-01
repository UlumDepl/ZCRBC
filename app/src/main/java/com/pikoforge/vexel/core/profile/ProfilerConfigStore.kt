package com.pikoforge.vexel.core.profile

import android.content.Context
import com.pikoforge.vexel.core.logging.VexelLogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class GameProfilerConfig(
    val governorCpu: String? = null,
    val ioScheduler: String? = null,
    val updatedAtMs: Long = 0L
)

/**
 * Kontrak penyimpanan profil tuning game secara atomik ke `filesDir/profiles/game/`.
 *
 * File ini TIDAK menulis langsung ke `/sys/`. File `governor_cpu`, `io_scheduler`,
 * dan `updated_at` menjadi kontrak bacaan library/daemon profiler bertahap saat
 * aplikasi di daftar `optimized_games` berjalan.
 *
 * Bila pengguna memilih "Ikuti Sistem", nilai bernilai null dan file dihapus.
 */
class ProfilerConfigStore(private val context: Context) {

    private val profileDir: File
        get() = File(context.filesDir, "profiles/game").apply { if (!exists()) mkdirs() }

    suspend fun load(): GameProfilerConfig = withContext(Dispatchers.IO) {
        GameProfilerConfig(
            governorCpu = readKey(KEY_GOVERNOR),
            ioScheduler = readKey(KEY_IO_SCHEDULER),
            updatedAtMs = readKey(KEY_UPDATED_AT)?.toLongOrNull() ?: 0L
        )
    }

    suspend fun saveGovernorCpu(governor: String?) = withContext(Dispatchers.IO) {
        writeAtomic(KEY_GOVERNOR, governor?.takeIf { it.isNotBlank() })
        writeAtomic(KEY_UPDATED_AT, System.currentTimeMillis().toString())
        VexelLogManager.event("ProfilerConfigStore", "Governor disimpan: ${governor ?: "Ikuti Sistem"}")
    }

    suspend fun saveIoScheduler(scheduler: String?) = withContext(Dispatchers.IO) {
        writeAtomic(KEY_IO_SCHEDULER, scheduler?.takeIf { it.isNotBlank() })
        writeAtomic(KEY_UPDATED_AT, System.currentTimeMillis().toString())
        VexelLogManager.event("ProfilerConfigStore", "I/O Scheduler disimpan: ${scheduler ?: "Ikuti Sistem"}")
    }

    private fun readKey(name: String): String? {
        return try {
            val f = File(profileDir, name)
            if (f.exists() && f.isFile) f.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun writeAtomic(name: String, value: String?) {
        val target = File(profileDir, name)
        if (value == null) {
            if (target.exists()) runCatching { target.delete() }
            return
        }
        val tmp = File(profileDir, "$name.tmp")
        try {
            tmp.writeText(value, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(value, Charsets.UTF_8)
                runCatching { tmp.delete() }
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            VexelLogManager.error("ProfilerConfigStore", "Gagal tulis atomik $name", e)
        }
    }

    companion object {
        const val KEY_GOVERNOR = "governor_cpu"
        const val KEY_IO_SCHEDULER = "io_scheduler"
        const val KEY_UPDATED_AT = "updated_at"
    }
}
