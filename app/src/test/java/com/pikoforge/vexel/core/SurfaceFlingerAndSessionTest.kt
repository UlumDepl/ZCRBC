package com.pikoforge.vexel.core

import com.pikoforge.vexel.data.GameSessionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.absoluteValue

class SurfaceFlingerAndSessionTest {

    @Test
    fun parseSurfaceFlingerTimestatsExtractsAverageAndTotal() {
        val dump = """
            BLAST
              averageFPS: 59.8
              totalFrames: 1794
              presentToPresent: 16667 16667 16667 16667 16667
            """.trimIndent()
        val result = SurfaceFlingerParser.parseTimestats(dump, "BLAST")
        assertEquals("BLAST", result.layerName)
        assertEquals(59.8, result.averageFps, 0.001)
        assertEquals(1794L, result.totalFrames)
    }

    @Test
    fun parseSurfaceFlingerTimestatsCalculatesP99AndSlowFrame() {
        val presentToPresent = List(99) { 16667L } + listOf(100000L)
        val dump = """
            BLAST
              averageFPS: 59.5
              totalFrames: 100
              presentToPresent: ${presentToPresent.joinToString(" ")}
            """.trimIndent()
        val result = SurfaceFlingerParser.parseTimestats(dump, "BLAST")
        assertTrue("P99 should be > 0", result.p99Fps > 0.0)
        assertTrue("Slow frame % should be approx 1%", result.slowFramePercent > 0.5 && result.slowFramePercent < 2.0)
    }

    @Test
    fun parseSurfaceFlingerTimestatsEmptyReturnsZeros() {
        val result = SurfaceFlingerParser.parseTimestats("", "BLAST")
        assertEquals(0.0, result.averageFps, 0.001)
        assertEquals(0L, result.totalFrames)
        assertEquals(0.0, result.p99Fps, 0.001)
        assertEquals(0.0, result.slowFramePercent, 0.001)
    }

    @Test
    fun parseSurfaceFlingerTimestatsIgnoresNonTargetLayers() {
        val dump = """
            SurfaceView
              averageFPS: 30.0
              totalFrames: 100
            BLAST
              averageFPS: 59.9
              totalFrames: 200
            """.trimIndent()
        val result = SurfaceFlingerParser.parseTimestats(dump, "BLAST")
        assertEquals(59.9, result.averageFps, 0.001)
        assertEquals(200L, result.totalFrames)
    }

    @Test
    fun batteryPowerFromUvUaCalculatesMw() {
        // 4_200_000 uV (4.2 V) * 2_000_000 uA (2.0 A) = 8.4 W = 8_400 mW
        val voltageUv = 4_200_000L
        val currentUa = 2_000_000L
        val powerMw = (voltageUv * currentUa) / 1_000_000_000L
        assertEquals(8_400L, powerMw)
    }

    @Test
    fun batteryPowerNegativeCurrentNormalizesToPositive() {
        val voltageUv = 4_200_000L
        val currentUa = -1_500_000L
        val powerMw = (voltageUv * currentUa).absoluteValue / 1_000_000_000L
        assertEquals(6_300L, powerMw)
    }

    @Test
    fun sessionDeltaCalculatesFpsAndPowerDelta() {
        val baseline = GameSessionSummary(
            packageName = "com.example.game",
            durationSeconds = 300,
            presetName = "balanced",
            avgFps = 50.0,
            low1PercentFps = 30.0,
            avgPowerMw = 4000.0,
            fpsPerWatt = 0.0125,
            peakTempC = 40.0,
            endTimestampMillis = 1000L
        )
        val optimized = GameSessionSummary(
            packageName = "com.example.game",
            durationSeconds = 300,
            presetName = "performance",
            avgFps = 55.0,
            low1PercentFps = 35.0,
            avgPowerMw = 4500.0,
            fpsPerWatt = 0.0122,
            peakTempC = 42.0,
            endTimestampMillis = 2000L
        )
        val delta = optimized.deltaVs(baseline)
        assertEquals(5.0, delta.fpsDelta, 0.001)
        assertEquals(5.0, delta.low1PercentDelta, 0.001)
        assertEquals(500.0, delta.powerDeltaMw, 0.001)
        assertEquals(-0.0003, delta.fpsPerWattDelta, 0.0001)
    }

    @Test
    fun validatorFollowsAllowedPrefixesAndRejectsTraversal() {
        assertTrue(NodeValidator.isPathValid("/proc/loadavg"))
        assertTrue(NodeValidator.isPathValid("/proc/stat"))
        assertTrue(NodeValidator.isPathValid("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor"))
        assertTrue(NodeValidator.isPathValid("/sys/devices/platform/13000000.mali/utilization"))
        assertFalse(NodeValidator.isPathValid("/sys/devices/platform/evil/secret"))
        assertFalse(NodeValidator.isPathValid("/proc/../etc/passwd"))
        assertFalse(NodeValidator.isPathValid("/sys/class/thermal/../../etc/shadow"))
    }

    @Test
    fun validatorRejectsShellInjectionCharacters() {
        assertFalse(NodeValidator.isValueValid("; reboot"))
        assertFalse(NodeValidator.isValueValid("&& rm -rf /"))
        assertFalse(NodeValidator.isValueValid("| sh"))
        assertFalse(NodeValidator.isValueValid("`id`"))
        assertTrue(NodeValidator.isValueValid("schedutil"))
        assertTrue(NodeValidator.isValueValid("performance"))
    }
}
