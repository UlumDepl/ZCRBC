package com.pikoforge.vexel.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.pikoforge.vexel.core.FixedFrameHistogram
import com.pikoforge.vexel.core.LatencyBatchResult
import com.pikoforge.vexel.core.NativeEngine
import com.pikoforge.vexel.core.PrivilegeManager
import com.pikoforge.vexel.core.TweakPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Snapshot metrik FPS langsung untuk Dashboard. */
data class LiveFpsMetrics(
    val avgFps: Double,
    val low1PercentFps: Double,
    val frameTimeMs: Double,
    val fpsMethod: String
)

/**
 * Pelacak sesi game dengan FixedFrameHistogram O(1).
 * Menggunakan coroutine delay di background scope tanpa Thread.sleep.
 */
class GameSessionTracker(
    private val context: Context,
    private val store: GameSessionStore,
    private val nativeEngine: NativeEngine?,
    private val privilegeManager: PrivilegeManager,
    private val fpsCollector: (String, Long) -> LatencyBatchResult?
) {

    private var currentPackage: String? = null
    private var sessionStartTime: Long = 0L
    private var lastCursorNs: Long = 0L
    private var presetAtStart: TweakPreset = TweakPreset.Balanced
    private var fpsMethod: String = "IDLE"

    private val fpsHistogram = FixedFrameHistogram()
    private val powerSamples = mutableListOf<Double>()
    private val tempSamplesC = mutableListOf<Double>()

    private var trackingJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun currentFpsMetrics(): LiveFpsMetrics? {
        if (currentPackage == null || fpsHistogram.totalFrames() == 0L) {
            return null
        }
        val avg = fpsHistogram.avgFps()
        return LiveFpsMetrics(
            avgFps = avg,
            low1PercentFps = fpsHistogram.p99Fps(),
            frameTimeMs = if (avg > 0.0) 1000.0 / avg else 0.0,
            fpsMethod = fpsMethod
        )
    }

    /** Deteksi paket game yang sedang foreground via UsageStatsManager. */
    fun detectForegroundGamePackage(): String? {
        return try {
            val usageStatsManager =
                context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usageStatsManager.queryEvents(now - 60_000L, now)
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
            Log.w(TAG, "detectForegroundGamePackage failed", e)
            null
        }
    }

    /** Cek apakah paket terdeteksi adalah game. */
    fun isLikelyGamePackage(packageName: String): Boolean {
        return try {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            appInfo.category == ApplicationInfo.CATEGORY_GAME
        } catch (e: Exception) {
            val lower = packageName.lowercase()
            lower.contains("game") || lower.contains("com.epicgames") ||
                lower.contains("com.activision") || lower.contains("com.riotgames") ||
                lower.contains("mihoyo") || lower.contains("hoyoverse")
        }
    }

    /** Mulai pelacakan sesi baru jika paket game berubah. */
    fun maybeStartSession(packageName: String, currentPreset: TweakPreset) {
        if (currentPackage == packageName) return
        endCurrentSession()
        currentPackage = packageName
        sessionStartTime = System.currentTimeMillis()
        lastCursorNs = 0L
        presetAtStart = currentPreset
        fpsMethod = "IDLE"
        fpsHistogram.reset()
        powerSamples.clear()
        tempSamplesC.clear()
        startTrackingLoop()
    }

    /** Akhiri sesi saat ini dan simpan jika durasi >= minimal. */
    fun endCurrentSession() {
        stopTrackingLoop()
        val pkg = currentPackage ?: return
        val durationSeconds = ((System.currentTimeMillis() - sessionStartTime) / 1000L).toInt()

        if (durationSeconds >= MIN_SESSION_SECONDS) {
            val avgFps = fpsHistogram.avgFps()
            val low1Fps = fpsHistogram.p99Fps()
            val avgPower = if (powerSamples.isNotEmpty()) powerSamples.average() else 0.0
            val peakTempC = tempSamplesC.maxOrNull() ?: 0.0
            val fpsPerWatt = if (avgPower > 0.0) avgFps / (avgPower / 1000.0) else 0.0

            store.saveSession(
                GameSessionSummary(
                    packageName = pkg,
                    durationSeconds = durationSeconds,
                    presetName = presetAtStart.name,
                    avgFps = avgFps,
                    low1PercentFps = low1Fps,
                    avgPowerMw = avgPower,
                    fpsPerWatt = fpsPerWatt,
                    peakTempC = peakTempC,
                    endTimestampMillis = System.currentTimeMillis(),
                    fpsMethod = fpsMethod
                )
            )
        }

        currentPackage = null
        sessionStartTime = 0L
        lastCursorNs = 0L
        presetAtStart = TweakPreset.Balanced
        fpsMethod = "IDLE"
        fpsHistogram.reset()
        powerSamples.clear()
        tempSamplesC.clear()
    }

    /** Ambil sesi terakhir dan delta vs sesi sebelumnya. */
    fun getLastSessionWithDelta(): Pair<GameSessionSummary, SessionDelta>? {
        val sessions = store.loadSessions()
        if (sessions.size < 2) {
            return sessions.firstOrNull()?.let { it to SessionDelta() }
        }
        return sessions[0] to sessions[0].deltaVs(sessions[1])
    }

    private fun startTrackingLoop() {
        stopTrackingLoop()
        trackingJob = scope.launch {
            while (isActive && currentPackage != null) {
                val pkg = currentPackage ?: break
                fpsCollector(pkg, lastCursorNs)?.let { result ->
                    fpsMethod = result.fpsMethod
                    lastCursorNs = result.newCursorNs
                    if (!result.paused) {
                        for (delta in result.frameDeltasMs) {
                            fpsHistogram.addFrameDeltaMs(delta)
                        }
                    }
                }

                if (nativeEngine != null && NativeEngine.isAvailable && privilegeManager.isFullAccess()) {
                    val telemetry = nativeEngine.nativeSampleFastTelemetry()
                    parseTelemetryValue(telemetry, "battery_power_mw")?.let { powerSamples.add(it) }
                    parsePeakThermalCelsius(telemetry)?.let { tempSamplesC.add(it) }
                }

                delay(SAMPLE_INTERVAL_MS)
            }
        }
    }

    private fun stopTrackingLoop() {
        trackingJob?.cancel()
        trackingJob = null
    }

    private fun parseTelemetryValue(telemetry: String, key: String): Double? {
        val line = telemetry.lineSequence().firstOrNull { it.startsWith("$key=") } ?: return null
        return line.substringAfter("=").toDoubleOrNull()
    }

    private fun parsePeakThermalCelsius(telemetry: String): Double? {
        var maxMillic: Double? = null
        for (line in telemetry.lineSequence()) {
            if (line.startsWith("thermal_") && line.contains("_max_temp_millic=")) {
                val v = line.substringAfter("=").toDoubleOrNull() ?: continue
                if (maxMillic == null || v > maxMillic) {
                    maxMillic = v
                }
            }
        }
        return maxMillic?.div(1000.0)
    }

    fun release() {
        endCurrentSession()
        scope.cancel()
    }

    companion object {
        private const val TAG = "GameSessionTracker"
        const val MIN_SESSION_SECONDS = 30
        private const val SAMPLE_INTERVAL_MS = 2000L
    }
}
