package com.pikoforge.vexel.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.pikoforge.vexel.R
import com.pikoforge.vexel.VexelApplication
import com.pikoforge.vexel.core.logging.VexelLogManager
import com.pikoforge.vexel.core.telemetry.BatterySnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

/**
 * Layanan pencatat baterai latar belakang opt-in berbasis event OS murni.
 * - foregroundServiceType="specialUse" (battery_event_logging).
 * - Nol WakeLock, nol loop polling 1 detik.
 * - Menulis sampel saat delta >= 1%, status charger berubah, layar mati, atau >= 30 detik.
 */
class PowerStatsService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var receiverRegistered = false
    private var isScreenOn = true
    private var lastNotifyMs = 0L
    private var lastRecordMs = 0L
    private var lastLevel = -1
    private var lastCharging: Boolean? = null

    private val eventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                }
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    handleBatterySnapshot(forceWrite = true)
                }
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED -> {
                    handleBatterySnapshot(forceWrite = true)
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    handleBatterySnapshot(forceWrite = false, batteryIntent = intent)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForegroundCompat(buildNotification(getString(R.string.bg_power_notif_starting)))
        registerReceivers()
        VexelLogManager.event(TAG, "PowerStatsService active event-driven")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(eventReceiver) }
            receiverRegistered = false
        }
        scope.cancel()
        VexelApplication.instance.powerStatsStore.onServiceStopped()
        VexelLogManager.event(TAG, "PowerStatsService stopped")
        super.onDestroy()
    }

    private fun registerReceivers() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(eventReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(eventReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun handleBatterySnapshot(forceWrite: Boolean, batteryIntent: Intent? = null) {
        val intent = batteryIntent ?: registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100) else return
        val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
        val voltageV = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000.0
        val tech = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "Li-ion" }
        val statusInt = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val isCharging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING
        val statusLabel = when (statusInt) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Standby"
            else -> "Unknown"
        }

        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val rawNow = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = if (rawNow != Long.MIN_VALUE && rawNow != Int.MIN_VALUE.toLong() && rawNow != 0L) {
            val absRaw = abs(rawNow.toDouble())
            if (absRaw > 20_000.0) absRaw / 1000.0 else absRaw
        } else {
            null
        }
        val powerWatts = if (currentMa != null && voltageV > 0.0) {
            ((currentMa / 1000.0) * voltageV).coerceIn(0.0, 120.0)
        } else {
            null
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val levelChanged = lastLevel < 0 || abs(pct - lastLevel) >= 1
        val chargerChanged = lastCharging != isCharging
        val intervalElapsed = (nowElapsed - lastRecordMs) >= RECORD_INTERVAL_MS

        if (forceWrite || levelChanged || chargerChanged || intervalElapsed) {
            lastRecordMs = nowElapsed
            lastLevel = pct
            lastCharging = isCharging
            val snap = BatterySnapshot(
                levelPercent = pct,
                temperatureC = tempC,
                voltageV = voltageV,
                currentMa = currentMa,
                powerWatts = powerWatts,
                isCharging = isCharging,
                statusLabel = statusLabel,
                technology = tech,
                estimatedMinutesRemaining = null
            )
            scope.launch {
                try {
                    VexelApplication.instance.powerStatsStore.recordSample(snap)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    VexelLogManager.warn(TAG, "Failed to save background battery sample", e)
                }
            }
        }

        if (isScreenOn && (chargerChanged || (nowElapsed - lastNotifyMs) >= NOTIFY_THROTTLE_MS)) {
            lastNotifyMs = nowElapsed
            val wattText = powerWatts?.let { String.format(Locale.US, "%.2f W", it) } ?: "-- W"
            val text = "$pct% · $wattText · ${String.format(Locale.US, "%.1f", tempC)}°C"
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.bg_power_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.bg_power_channel_desc)
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, com.pikoforge.vexel.ui.MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, PowerStatsService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(R.drawable.ic_vexel_logo_transparent)
            .setContentTitle(getString(R.string.bg_power_notif_title))
            .setContentText(contentText)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.action_close),
                    stopPending
                ).build()
            )
            .build()
    }

    companion object {
        private const val TAG = "PowerStatsService"
        private const val CHANNEL_ID = "vexel_power_stats_logger"
        private const val NOTIFICATION_ID = 4102
        private const val RECORD_INTERVAL_MS = 30_000L
        private const val NOTIFY_THROTTLE_MS = 12_000L
        private const val ACTION_STOP = "com.pikoforge.vexel.action.STOP_POWER_LOGGER"

        fun start(context: Context): Boolean {
            val intent = Intent(context, PowerStatsService::class.java)
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (e: Exception) {
                VexelLogManager.warn(TAG, "Failed to start PowerStatsService", e)
                false
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PowerStatsService::class.java))
        }
    }
}
