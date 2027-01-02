package com.pikoforge.vexel.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pikoforge.vexel.VexelApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receiver ringan untuk menandai batas sesi sambung/cabut pengisi daya
 * saat PowerStatsService belum aktif.
 */
class PowerEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val isCharging = when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> true
            Intent.ACTION_POWER_DISCONNECTED -> false
            else -> return
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                VexelApplication.instance.powerStatsStore.recordPowerEvent(isCharging)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Abaikan bila proses belum penuh
            } finally {
                pending.finish()
            }
        }
    }
}
