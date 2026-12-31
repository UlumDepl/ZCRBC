package com.pikoforge.vexel.core.detector

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import com.pikoforge.vexel.service.VexelAccessibilityService
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

/**
 * Detektor aplikasi foreground 3-tier tanpa polling brutal:
 *   Tier 1: Root via libsu 6.0.0
 *   Tier 2: Shizuku UserService Binder
 *   Tier 3: AccessibilityService callback + fallback adaptif UsageStatsManager
 */
class ForegroundDetector(
    private val context: Context,
    private val onForegroundChanged: (String?, Boolean) -> Unit
) {

    private val handlerThread = HandlerThread("ForegroundDetector", Process.THREAD_PRIORITY_BACKGROUND).apply {
        start()
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var trackingJob: Job? = null
    private var currentPackage: String? = null
    private var isScreenOn = true
    private var monitoringEnabled = false

    /** Tier yang aktif saat ini. */
    var activeTier: DetectionTier = DetectionTier.NONE
        private set

    enum class DetectionTier { NONE, ROOT_BINDER, SHIZUKU_BINDER, ACCESSIBILITY, USAGE_STATS_FALLBACK }

    fun start() {
        if (monitoringEnabled) return
        monitoringEnabled = true
        VexelAccessibilityService.setOnForegroundChanged { pkg, transient ->
            if (monitoringEnabled && pkg != currentPackage) {
                currentPackage = pkg
                mainHandler.post { onForegroundChanged(pkg, transient) }
            }
        }
        scope.launch {
            detectBestTier()
            if (activeTier == DetectionTier.USAGE_STATS_FALLBACK && isScreenOn) {
                startUsageStatsPolling()
            }
        }
    }

    fun stop() {
        monitoringEnabled = false
        trackingJob?.cancel()
        trackingJob = null
        VexelAccessibilityService.setOnForegroundChanged(null)
        activeTier = DetectionTier.NONE
    }

    fun setScreenOn(on: Boolean) {
        isScreenOn = on
        if (!on) {
            trackingJob?.cancel()
            trackingJob = null
        } else if (monitoringEnabled && activeTier == DetectionTier.USAGE_STATS_FALLBACK) {
            startUsageStatsPolling()
        }
    }

    private fun detectBestTier() {
        if (tryRootBinder()) {
            activeTier = DetectionTier.ROOT_BINDER
            return
        }
        if (tryShizukuBinder()) {
            activeTier = DetectionTier.SHIZUKU_BINDER
            return
        }
        activeTier = DetectionTier.USAGE_STATS_FALLBACK
    }

    private fun tryRootBinder(): Boolean {
        return try {
            if (Shell.isAppGrantedRoot() != true) return false
            val out = mutableListOf<String>()
            val err = mutableListOf<String>()
            val result = Shell.cmd("service", "check", "activity").to(out, err).exec()
            result.isSuccess && out.any { it.contains("ActivityManager") }
        } catch (e: Exception) {
            Log.w(TAG, "tryRootBinder failed", e)
            false
        }
    }

    private fun tryShizukuBinder(): Boolean {
        return try {
            Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            Log.w(TAG, "tryShizukuBinder failed", e)
            false
        }
    }

    private fun startUsageStatsPolling() {
        trackingJob?.cancel()
        trackingJob = scope.launch {
            while (isActive && monitoringEnabled && isScreenOn) {
                val pkg = queryForegroundPackage()
                if (pkg != currentPackage) {
                    val transient = pkg != null && isTransientSystem(pkg)
                    currentPackage = pkg
                    mainHandler.post { onForegroundChanged(pkg, transient) }
                }
                delay(FALLBACK_POLL_INTERVAL_MS)
            }
        }
    }

    private fun queryForegroundPackage(): String? {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 60_000L, now)
            var lastResumed: String? = null
            var lastResumedTime = 0L
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    lastResumed = event.packageName
                    lastResumedTime = event.timeStamp
                }
            }
            if (lastResumed != null && now - lastResumedTime < 30_000L) {
                lastResumed
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "queryForegroundPackage failed", e)
            null
        }
    }

    fun isTransientSystem(packageName: String): Boolean {
        return packageName.startsWith("com.android.systemui") ||
            packageName.startsWith("com.android.server") ||
            packageName == "com.android.settings" ||
            packageName.startsWith("com.android.packageinstaller") ||
            packageName == "com.pikoforge.vexel"
    }

    fun release() {
        stop()
        scope.cancel()
        handlerThread.quitSafely()
    }

    companion object {
        private const val TAG = "ForegroundDetector"
        private const val FALLBACK_POLL_INTERVAL_MS = 2000L
    }
}
