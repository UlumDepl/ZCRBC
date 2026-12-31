package com.pikoforge.vexel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpuParserTest {

    // ========================================================================
    // SurfaceFlinger --list ranking tests
    // ========================================================================

    @Test
    fun rankCandidateLayersPrioritizesBlastSurfaceView() {
        val list = """
            com.pikoforge.vexel/com.pikoforge.vexel.ui.MainActivity (type=APPLICATION)
            SurfaceView[com.pikoforge.vexel/com.pikoforge.vexel.ui.MainActivity] (BLAST)
            Background for com.pikoforge.vexel/com.pikoforge.vexel.ui.MainActivity
            StatusBar
            """.trimIndent()
        val result = SurfaceFlingerParser.rankCandidateLayers(list, "com.pikoforge.vexel")
        assertTrue(result.isNotEmpty())
        assertEquals(
            "SurfaceView[com.pikoforge.vexel/com.pikoforge.vexel.ui.MainActivity]",
            result.first()
        )
    }

    @Test
    fun rankCandidateLayersExcludesSystemLayers() {
        val list = """
            SurfaceView[com.android.systemui/statusbar] (BLAST)
            NavigationBar
            IME
            Splash
            com.pikoforge.vexel/com.pikoforge.vexel.ui.MainActivity (type=APPLICATION)
            """.trimIndent()
        val result = SurfaceFlingerParser.rankCandidateLayers(list, "com.pikoforge.vexel")
        assertFalse(result.any { it.contains("systemui", ignoreCase = true) })
        assertFalse(result.any { it.contains("NavigationBar", ignoreCase = true) })
        assertFalse(result.any { it.contains("IME", ignoreCase = true) })
        assertFalse(result.any { it.contains("Splash", ignoreCase = true) })
    }

    @Test
    fun rankCandidateLayersEmptyWhenNoTargetPackage() {
        val list = "SurfaceView[com.other.app/com.other.app.Main] (BLAST)"
        val result = SurfaceFlingerParser.rankCandidateLayers(list, "com.pikoforge.vexel")
        assertTrue(result.isEmpty())
    }

    // ========================================================================
    // SurfaceFlinger --latency ring buffer tests
    // ========================================================================

    @Test
    fun parseLatencyBufferNormalFrames() {
        val dump = """
            16666666
            1000 1000000 2000
            2000 17666666 3000
            3000 34333333 4000
            """.trimIndent()
        val result = SurfaceFlingerParser.parseLatencyBuffer(dump, 0L)
        assertFalse(result.paused)
        assertEquals(3, result.validFrames)
        assertEquals(2, result.frameDeltasMs.size)
        assertTrue(result.instantFps > 55.0 && result.instantFps < 65.0)
        assertEquals(34333333L, result.newCursorNs)
        assertEquals("LATENCY", result.fpsMethod)
    }

    @Test
    fun parseLatencyBufferDeduplicatesCursor() {
        val dump = """
            16666666
            1000 1000000 2000
            2000 1000000 3000
            3000 21666666 4000
            """.trimIndent()
        val result = SurfaceFlingerParser.parseLatencyBuffer(dump, 1000000L)
        assertEquals(1, result.validFrames)
        assertEquals(21666666L, result.newCursorNs)
        assertTrue(result.paused)
    }

    @Test
    fun parseLatencyBufferRejectsZeroAndInt64Max() {
        val dump = """
            16666666
            1000 0 2000
            2000 9223372036854775807 3000
            3000 21666666 4000
            """.trimIndent()
        val result = SurfaceFlingerParser.parseLatencyBuffer(dump, 0L)
        assertEquals(1, result.validFrames)
        assertEquals(21666666L, result.newCursorNs)
    }

    @Test
    fun parseLatencyBufferPausedWhenNoValidFrames() {
        val dump = """
            16666666
            1000 0 2000
            """.trimIndent()
        val result = SurfaceFlingerParser.parseLatencyBuffer(dump, 0L)
        assertTrue(result.paused)
        assertEquals(0, result.validFrames)
        assertEquals("IDLE", result.fpsMethod)
    }

    @Test
    fun parseLatencyBufferFiltersIdleSpike() {
        val dump = """
            16666666
            1000 1000000 2000
            2000 12000000000 3000
            3000 12016666666 4000
            """.trimIndent()
        val result = SurfaceFlingerParser.parseLatencyBuffer(dump, 0L)
        assertEquals(1, result.frameDeltasMs.size)
    }

    // ========================================================================
    // FixedFrameHistogram O(1) tests
    // ========================================================================

    @Test
    fun fixedFrameHistogramCalculatesAvgFps() {
        val hist = FixedFrameHistogram()
        repeat(100) { hist.addFrameDeltaMs(16.67) }
        assertTrue(hist.avgFps() > 55.0 && hist.avgFps() < 65.0)
        assertEquals(100L, hist.totalFrames())
    }

    @Test
    fun fixedFrameHistogramCalculatesP99Low() {
        val hist = FixedFrameHistogram()
        repeat(99) { hist.addFrameDeltaMs(16.0) }
        hist.addFrameDeltaMs(100.0)
        val p99 = hist.p99Fps()
        assertTrue("P99 should reflect slow frame", p99 > 0.0 && p99 < 60.0)
    }

    @Test
    fun fixedFrameHistogramCalculatesSlowFramePercent() {
        val hist = FixedFrameHistogram()
        repeat(90) { hist.addFrameDeltaMs(16.0) }
        repeat(10) { hist.addFrameDeltaMs(100.0) }
        assertEquals(10.0, hist.slowFramePercent(), 0.01)
    }

    @Test
    fun fixedFrameHistogramResetClears() {
        val hist = FixedFrameHistogram()
        hist.addFrameDeltaMs(16.0)
        assertEquals(1L, hist.totalFrames())
        hist.reset()
        assertEquals(0L, hist.totalFrames())
        assertEquals(0.0, hist.avgFps(), 0.001)
    }

    // ========================================================================
    // Multi-vendor GPU text parser tests (KGSL, MediaTek GED/gpufreqv2, devfreq)
    // ========================================================================

    @Test
    fun kgslBusyPercentageAndRatioParseCorrectly() {
        val (pctDirect, stDirect) = GpuNodeParser.parseKgslBusyPercent("67.5\n")
        assertEquals(ReadStatus.OK, stDirect)
        assertNotNull(pctDirect)
        assertEquals(67.5, pctDirect ?: Double.NaN, 0.001)

        val (pctRatio, stRatio) = GpuNodeParser.parseRatioPercent("250 1000")
        assertEquals(ReadStatus.OK, stRatio)
        assertNotNull(pctRatio)
        assertEquals(25.0, pctRatio ?: Double.NaN, 0.001)
    }

    @Test
    fun kgslGpuClockNormalizesHzKhzAndMhz() {
        val (fromHz, stHz) = GpuNodeParser.parseKgslClockMhz("600000000")
        assertEquals(ReadStatus.OK, stHz)
        assertNotNull(fromHz)
        assertEquals(600.0, fromHz ?: Double.NaN, 0.001)

        val (fromKhz, stKhz) = GpuNodeParser.parseKgslClockMhz("600000")
        assertEquals(ReadStatus.OK, stKhz)
        assertNotNull(fromKhz)
        assertEquals(600.0, fromKhz ?: Double.NaN, 0.001)

        val (fromMhz, stMhz) = GpuNodeParser.parseKgslClockMhz("540")
        assertEquals(ReadStatus.OK, stMhz)
        assertNotNull(fromMhz)
        assertEquals(540.0, fromMhz ?: Double.NaN, 0.001)
    }

    @Test
    fun mediatekGpufreqv2AndGedHalParseCorrectly() {
        val (mtkFreq, mtkStatus) = GpuNodeParser.parseGpufreqFreqTextMhz(
            "[0] freq = 845000, volt = 71250"
        )
        assertEquals(ReadStatus.OK, mtkStatus)
        assertNotNull(mtkFreq)
        assertEquals(845.0, mtkFreq ?: Double.NaN, 0.001)

        val (gedUtil, gedStatus) = GpuNodeParser.parseGedHalUtilization("30 70")
        assertEquals(ReadStatus.OK, gedStatus)
        assertNotNull(gedUtil)
        assertEquals(30.0, gedUtil ?: Double.NaN, 0.001)
    }

    @Test
    fun devfreqLoadParsesAtFormatAndRejectsGarbage() {
        val (load, status) = GpuNodeParser.parseDevfreqLoad("42@800000000")
        assertEquals(ReadStatus.OK, status)
        assertNotNull(load)
        assertEquals(42.0, load ?: Double.NaN, 0.001)

        val (bad, badStatus) = GpuNodeParser.parseDevfreqLoad("not_a_number")
        assertEquals(null, bad)
        assertEquals(ReadStatus.IO_ERROR, badStatus)
    }

    // ========================================================================
    // ReadStatus wire & errno mapping tests
    // ========================================================================

    @Test
    fun readStatusWireMapping() {
        assertEquals(ReadStatus.OK, ReadStatus.fromWire("ok"))
        assertEquals(ReadStatus.UNSUPPORTED, ReadStatus.fromWire("unsupported"))
        assertEquals(ReadStatus.DENIED, ReadStatus.fromWire("denied"))
        assertEquals(ReadStatus.IO_ERROR, ReadStatus.fromWire("io_error"))
        assertEquals(ReadStatus.IO_ERROR, ReadStatus.fromWire("unexpected"))
    }

    @Test
    fun readStatusErrnoClassification() {
        assertEquals(ReadStatus.UNSUPPORTED, ReadStatus.fromErrno(2))
        assertEquals(ReadStatus.UNSUPPORTED, ReadStatus.fromErrno(20))
        assertEquals(ReadStatus.DENIED, ReadStatus.fromErrno(13))
        assertEquals(ReadStatus.DENIED, ReadStatus.fromErrno(1))
        assertEquals(ReadStatus.IO_ERROR, ReadStatus.fromErrno(5))
    }

    // ========================================================================
    // GPU card visibility & access level tests
    // ========================================================================

    @Test
    fun gpuCardVisibilityTransitions() {
        assertEquals(GpuCardVisibility.HIDDEN, resolveGpuCardVisibility(ReadStatus.UNSUPPORTED, ReadStatus.UNSUPPORTED, true))
        assertEquals(GpuCardVisibility.HIDDEN, resolveGpuCardVisibility(ReadStatus.DENIED, ReadStatus.DENIED, true))
        assertEquals(GpuCardVisibility.PARTIAL_LOAD, resolveGpuCardVisibility(ReadStatus.OK, ReadStatus.UNSUPPORTED, true))
        assertEquals(GpuCardVisibility.PARTIAL_FREQ, resolveGpuCardVisibility(ReadStatus.DENIED, ReadStatus.OK, true))
        assertEquals(GpuCardVisibility.FULL, resolveGpuCardVisibility(ReadStatus.OK, ReadStatus.OK, true))
        assertEquals(GpuCardVisibility.HIDDEN, resolveGpuCardVisibility(ReadStatus.OK, ReadStatus.OK, false))
    }

    @Test
    fun gpuCardVisibilityLabelHasNoParens() {
        assertEquals("Tersembunyi", gpuCardVisibilityLabel(GpuCardVisibility.HIDDEN))
        assertEquals("Parsial Beban", gpuCardVisibilityLabel(GpuCardVisibility.PARTIAL_LOAD))
        assertEquals("Parsial Frekuensi", gpuCardVisibilityLabel(GpuCardVisibility.PARTIAL_FREQ))
        assertEquals("Penuh", gpuCardVisibilityLabel(GpuCardVisibility.FULL))
    }

    @Test
    fun accessLevelEnumValues() {
        assertEquals("FULL_ACCESS", AccessLevel.FULL_ACCESS.name)
        assertEquals("LITE_SHIZUKU", AccessLevel.LITE_SHIZUKU.name)
        assertEquals("READ_ONLY", AccessLevel.READ_ONLY.name)
    }
}
