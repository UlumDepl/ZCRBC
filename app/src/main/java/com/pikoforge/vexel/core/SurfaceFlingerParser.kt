package com.pikoforge.vexel.core

/**
 * Hasil parsing output `dumpsys SurfaceFlinger --timestats` sebagai fallback.
 */
data class SurfaceFlingerFpsResult(
    val layerName: String,
    val averageFps: Double,
    val totalFrames: Long,
    val p90Fps: Double,
    val p99Fps: Double,
    val slowFramePercent: Double,
    val presentToPresentValues: List<Long> = emptyList(),
    val fpsMethod: String = "TIMESTATS"
)

/**
 * Hasil parsing buffer `dumpsys SurfaceFlinger --latency <layer>`.
 */
data class LatencyBatchResult(
    val layerName: String,
    val refreshPeriodNs: Long = 0L,
    val newCursorNs: Long = 0L,
    val instantFps: Double = 0.0,
    val avgFrameTimeMs: Double = 0.0,
    val frameDeltasMs: List<Double> = emptyList(),
    val validFrames: Int = 0,
    val paused: Boolean = false,
    val fpsMethod: String = "LATENCY"
)

/**
 * Histogram frame tetap dengan memori konstan O(1).
 * Bucket 1 ms untuk 0..200 ms, 10 ms untuk 201..1000 ms.
 */
class FixedFrameHistogram {

    private val fineCounts = IntArray(FINE_BUCKET_COUNT)
    private val coarseCounts = IntArray(COARSE_BUCKET_COUNT)
    private var totalFrames = 0L
    private var totalFrameTimeMs = 0.0

    /** Tambahkan satu frame delta (ms) ke histogram. O(1). */
    fun addFrameDeltaMs(deltaMs: Double) {
        if (deltaMs < 0.0) return
        totalFrames++
        totalFrameTimeMs += deltaMs
        if (deltaMs <= 200.0) {
            val idx = deltaMs.toInt().coerceAtMost(FINE_BUCKET_COUNT - 1)
            fineCounts[idx]++
        } else if (deltaMs <= 1000.0) {
            val idx = ((deltaMs - 200.0) / 10.0).toInt().coerceAtMost(COARSE_BUCKET_COUNT - 1)
            coarseCounts[idx]++
        }
    }

    /** Rata-rata FPS selama sesi. */
    fun avgFps(): Double {
        return if (totalFrameTimeMs > 0.0) {
            1000.0 * totalFrames / totalFrameTimeMs
        } else {
            0.0
        }
    }

    /** Persentil FPS dari histogram. */
    fun percentileFps(rank: Double): Double {
        if (totalFrames == 0L) return 0.0
        val target = ((totalFrames * rank).toLong() + 1L).coerceIn(1L, totalFrames)
        var cumulative = 0L

        for (i in 0 until FINE_BUCKET_COUNT) {
            cumulative += fineCounts[i]
            if (cumulative >= target) {
                val midMs = i + 0.5
                return if (midMs > 0.0) 1000.0 / midMs else 0.0
            }
        }

        for (i in 0 until COARSE_BUCKET_COUNT) {
            cumulative += coarseCounts[i]
            if (cumulative >= target) {
                val midMs = 200.0 + (i + 0.5) * 10.0
                return if (midMs > 0.0) 1000.0 / midMs else 0.0
            }
        }

        return 0.0
    }

    /** P90 FPS. */
    fun p90Fps(): Double = percentileFps(0.90)

    /** P99 FPS atau 1% low. */
    fun p99Fps(): Double = percentileFps(0.99)

    /** Persentase frame lambat >= 54 ms. */
    fun slowFramePercent(): Double {
        if (totalFrames == 0L) return 0.0
        var slowCount = 0L
        for (i in SLOW_FRAME_THRESHOLD_MS.toInt() until FINE_BUCKET_COUNT) {
            slowCount += fineCounts[i]
        }
        for (i in 0 until COARSE_BUCKET_COUNT) {
            slowCount += coarseCounts[i]
        }
        return 100.0 * slowCount / totalFrames
    }

    fun totalFrames(): Long = totalFrames

    fun reset() {
        totalFrames = 0L
        totalFrameTimeMs = 0.0
        for (i in fineCounts.indices) fineCounts[i] = 0
        for (i in coarseCounts.indices) coarseCounts[i] = 0
    }

    companion object {
        private const val FINE_BUCKET_COUNT = 201
        private const val COARSE_BUCKET_COUNT = 80
        private const val SLOW_FRAME_THRESHOLD_MS = 54.0
    }
}

/**
 * Parser murni Kotlin untuk SurfaceFlinger --list, --latency, dan --timestats.
 * Tidak bergantung Android atau Binder sehingga aman diuji di JVM.
 */
object SurfaceFlingerParser {

    private const val SLOW_FRAME_THRESHOLD_MS = 54.0
    private val LAYER_NAME_REGEX = Regex("^[A-Za-z0-9_.\\[\\]()/#-]+$")

    /**
     * Ranking candidate layer dari output `dumpsys SurfaceFlinger --list`.
     * Prioritas tertinggi: SurfaceView BLAST milik targetPackage, lalu SurfaceView,
     * lalu window Activity utama.
     */
    fun rankCandidateLayers(rawList: String, targetPackage: String): List<String> {
        val scored = mutableListOf<Pair<String, Int>>()

        for (line in rawList.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            if (trimmed.contains("Background for", ignoreCase = true) ||
                trimmed.contains("Bounds for", ignoreCase = true) ||
                trimmed.contains("StatusBar", ignoreCase = true) ||
                trimmed.contains("NavigationBar", ignoreCase = true) ||
                trimmed.contains("IME", ignoreCase = true) ||
                trimmed.contains("Splash", ignoreCase = true)
            ) {
                continue
            }

            if (!trimmed.contains(targetPackage, ignoreCase = true)) {
                continue
            }

            val layerName = extractLayerName(trimmed)
            if (layerName.isEmpty() || !LAYER_NAME_REGEX.matches(layerName)) {
                continue
            }

            val lower = trimmed.lowercase()
            var score = when {
                lower.contains("surfaceview") && lower.contains("blast") -> 100
                lower.contains("surfaceview") -> 50
                lower.contains("activity") -> 30
                else -> 10
            }
            if (!lower.contains("system")) {
                score += 20
            }

            scored.add(layerName to score)
        }

        scored.sortByDescending { it.second }
        return scored.map { it.first }
    }

    private fun extractLayerName(line: String): String {
        val nameMarker = "name="
        val idx = line.indexOf(nameMarker, ignoreCase = true)
        if (idx != -1) {
            val start = idx + nameMarker.length
            var end = start
            while (end < line.length && line[end] != ' ' && line[end] != '(') {
                end++
            }
            val candidate = line.substring(start, end).trim()
            if (candidate.isNotEmpty()) return candidate
        }
        val beforeParen = line.substringBefore(" (").trim()
        val firstToken = beforeParen.split(Regex("\\s+")).firstOrNull()?.trim().orEmpty()
        return firstToken
    }

    /**
     * Parsing buffer `dumpsys SurfaceFlinger --latency <layer>`.
     */
    fun parseLatencyBuffer(
        rawDump: String,
        lastSeenActualPresentNs: Long,
        layerName: String = "unknown"
    ): LatencyBatchResult {
        val lines = rawDump.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) {
            return LatencyBatchResult(layerName = layerName, paused = true, fpsMethod = "IDLE")
        }

        val refreshPeriodNs = lines[0].trim().toLongOrNull() ?: 0L
        val validActualPresents = mutableListOf<Long>()

        for (i in 1 until lines.size) {
            val parts = lines[i].trim().split(Regex("\\s+"))
            if (parts.size < 2) continue
            val actualPresent = parts[1].toLongOrNull() ?: continue
            if (actualPresent <= 0L || actualPresent >= Long.MAX_VALUE - 1024L) continue
            if (actualPresent <= lastSeenActualPresentNs) continue
            validActualPresents.add(actualPresent)
        }

        if (validActualPresents.isEmpty()) {
            return LatencyBatchResult(
                layerName = layerName,
                refreshPeriodNs = refreshPeriodNs,
                newCursorNs = lastSeenActualPresentNs,
                paused = true,
                fpsMethod = "IDLE"
            )
        }

        val newCursorNs = validActualPresents.last()
        val frameDeltasMs = mutableListOf<Double>()
        var prev: Long? = null
        for (ap in validActualPresents) {
            if (prev != null) {
                val deltaMs = (ap - prev) / 1_000_000.0
                if (deltaMs > 0.0 && deltaMs <= 1000.0) {
                    frameDeltasMs.add(deltaMs)
                }
            }
            prev = ap
        }

        val instantFps = frameDeltasMs.lastOrNull()?.let { if (it > 0.0) 1000.0 / it else 0.0 } ?: 0.0
        val avgFrameTimeMs = if (frameDeltasMs.isNotEmpty()) frameDeltasMs.average() else 0.0

        return LatencyBatchResult(
            layerName = layerName,
            refreshPeriodNs = refreshPeriodNs,
            newCursorNs = newCursorNs,
            instantFps = instantFps,
            avgFrameTimeMs = avgFrameTimeMs,
            frameDeltasMs = frameDeltasMs,
            validFrames = validActualPresents.size,
            paused = frameDeltasMs.isEmpty(),
            fpsMethod = if (frameDeltasMs.isNotEmpty()) "LATENCY" else "IDLE"
        )
    }

    /**
     * Parsing output `dumpsys SurfaceFlinger --timestats` sebagai fallback.
     */
    fun parseTimestats(dumpText: String, targetLayerSubstring: String = "BLAST"): SurfaceFlingerFpsResult {
        var matchedLayer = ""
        var averageFps = 0.0
        var totalFrames = 0L
        val presentToPresent = mutableListOf<Long>()

        var inTargetLayer = false
        var currentLayer = ""

        for (line in dumpText.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            if (!trimmed.contains(":") && trimmed.length < 100) {
                currentLayer = trimmed
                inTargetLayer = trimmed.contains(targetLayerSubstring, ignoreCase = true)
                if (inTargetLayer) {
                    matchedLayer = currentLayer
                }
                continue
            }

            if (!inTargetLayer) continue

            when {
                trimmed.startsWith("averageFPS:") -> {
                    averageFps = parseDoubleAfterColon(trimmed)
                }
                trimmed.startsWith("totalFrames:") -> {
                    totalFrames = parseLongAfterColon(trimmed)
                }
                trimmed.startsWith("presentToPresent:") -> {
                    val values = trimmed.substringAfter(":").trim().split(Regex("\\s+"))
                    for (v in values) {
                        v.toLongOrNull()?.let { presentToPresent.add(it) }
                    }
                }
            }
        }

        val (p90, p99) = computePercentiles(presentToPresent)
        val slowFramePercent = if (presentToPresent.isNotEmpty()) {
            val slowCount = presentToPresent.count { it >= SLOW_FRAME_THRESHOLD_MS * 1000.0 }
            (slowCount * 100.0) / presentToPresent.size
        } else {
            0.0
        }

        return SurfaceFlingerFpsResult(
            layerName = matchedLayer.ifEmpty { targetLayerSubstring },
            averageFps = averageFps,
            totalFrames = totalFrames,
            p90Fps = p90,
            p99Fps = p99,
            slowFramePercent = slowFramePercent,
            presentToPresentValues = presentToPresent,
            fpsMethod = "TIMESTATS"
        )
    }

    private fun parseDoubleAfterColon(line: String): Double {
        val parts = line.split(":", limit = 2)
        return if (parts.size == 2) parts[1].trim().toDoubleOrNull() ?: 0.0 else 0.0
    }

    private fun parseLongAfterColon(line: String): Long {
        val parts = line.split(":", limit = 2)
        return if (parts.size == 2) parts[1].trim().toLongOrNull() ?: 0L else 0L
    }

    private fun computePercentiles(values: List<Long>): Pair<Double, Double> {
        if (values.isEmpty()) return 0.0 to 0.0
        val sorted = values.sorted()
        val n = sorted.size

        fun percentile(rank: Double): Double {
            if (n == 1) return sorted[0].toDouble()
            val pos = rank * (n - 1)
            val lo = pos.toInt()
            val hi = if (lo + 1 < n) lo + 1 else lo
            val frac = pos - lo
            return sorted[lo] + frac * (sorted[hi] - sorted[lo])
        }

        // Nilai presentToPresent dari timestats dalam mikrodetik.
        val p90Ms = percentile(0.90) / 1000.0
        val p99Ms = percentile(0.99) / 1000.0
        val p90Fps = if (p90Ms > 0.0) 1000.0 / p90Ms else 0.0
        val p99Fps = if (p99Ms > 0.0) 1000.0 / p99Ms else 0.0
        return p90Fps to p99Fps
    }
}
