package com.pikoforge.vexel.service

import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService

/**
 * RootService berbasis libsu 6.0.0 yang berjalan sebagai proses root (uid=0).
 * Menyediakan eksekusi root ringan untuk Tier 1 deteksi foreground.
 */
class VexelRootService : RootService() {

    private val localBinder = LocalBinder()

    inner class LocalBinder : Binder() {
        fun getService(): VexelRootService = this@VexelRootService
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "VexelRootService started")
    }

    override fun onDestroy() {
        Log.i(TAG, "VexelRootService destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder = localBinder

    /** Cek apakah root tersedia via libsu 6.0.0. */
    fun isRootAvailable(): Boolean {
        return try {
            Shell.isAppGrantedRoot() == true
        } catch (e: Exception) {
            Log.w(TAG, "Root availability check failed", e)
            false
        }
    }

    /** Jalankan perintah root dan ambil output stdout sebagai String. */
    fun runRootCommand(vararg cmd: String): String? {
        return try {
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd(*cmd).to(out, err).exec()
            if (result.isSuccess) out.joinToString("\n") else null
        } catch (e: Exception) {
            Log.w(TAG, "runRootCommand failed", e)
            null
        }
    }

    companion object {
        const val TAG = "VexelRootService"
    }
}
