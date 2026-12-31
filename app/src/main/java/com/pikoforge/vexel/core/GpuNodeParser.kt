package com.pikoforge.vexel.core

/**
 * Parser teks murni Kotlin untuk format node GPU lintas vendor (KGSL, MediaTek GED/gpufreqv2,
 * Mali0/Exynos, dan devfreq) yang selaras dengan logika C++ `core/sysfs_reader.cpp`.
 */
object GpuNodeParser {

    fun parseKgslBusyPercent(raw: String): Pair<Double?, ReadStatus> {
        val text = raw.trim()
        if (text.isEmpty()) return null to ReadStatus.UNSUPPORTED
        val pct = text.toDoubleOrNull()
        if (pct != null && pct in 0.0..100.0) {
            return pct to ReadStatus.OK
        }
        return parseRatioPercent(text)
    }

    fun parseRatioPercent(raw: String): Pair<Double?, ReadStatus> {
        val parts = raw.trim().split(Regex("\\s+"))
        if (parts.size < 2) return null to ReadStatus.IO_ERROR
        val busy = parts[0].toLongOrNull() ?: return null to ReadStatus.IO_ERROR
        val total = parts[1].toLongOrNull() ?: return null to ReadStatus.IO_ERROR
        if (total <= 0L || busy < 0L) return null to ReadStatus.IO_ERROR
        val pct = (100.0 * busy / total).coerceIn(0.0, 100.0)
        return pct to ReadStatus.OK
    }

    fun normalizeClockToMhz(rawValue: Double): Double {
        return when {
            rawValue > 10_000_000.0 -> rawValue / 1_000_000.0  // Hz -> MHz
            rawValue > 10_000.0 -> rawValue / 1_000.0          // kHz -> MHz
            else -> rawValue                                   // MHz
        }
    }

    fun parseKgslClockMhz(raw: String): Pair<Double?, ReadStatus> {
        val text = raw.trim()
        if (text.isEmpty()) return null to ReadStatus.UNSUPPORTED
        val v = text.toDoubleOrNull() ?: return null to ReadStatus.IO_ERROR
        if (v < 0.0) return null to ReadStatus.IO_ERROR
        return normalizeClockToMhz(v) to ReadStatus.OK
    }

    fun parseGedHalUtilization(raw: String): Pair<Double?, ReadStatus> {
        val text = raw.trim()
        if (text.isEmpty()) return null to ReadStatus.UNSUPPORTED
        val parts = text.split(Regex("\\s+"))
        if (parts.size >= 2) {
            val active = parts[0].toLongOrNull()
            val idle = parts[1].toLongOrNull()
            if (active != null && idle != null && (active + idle) > 0L) {
                return (100.0 * active / (active + idle)).coerceIn(0.0, 100.0) to ReadStatus.OK
            }
        }
        val single = text.toDoubleOrNull()
        if (single != null && single in 0.0..100.0) {
            return single to ReadStatus.OK
        }
        return null to ReadStatus.IO_ERROR
    }

    fun parseGpufreqFreqTextMhz(content: String): Pair<Double?, ReadStatus> {
        if (content.isBlank()) return null to ReadStatus.UNSUPPORTED
        val match = Regex("freq\\s*[=:]\\s*([0-9]+(?:\\.[0-9]+)?)").find(content)
            ?: return null to ReadStatus.IO_ERROR
        val raw = match.groupValues[1].toDoubleOrNull() ?: return null to ReadStatus.IO_ERROR
        return normalizeClockToMhz(raw) to ReadStatus.OK
    }

    fun parseDevfreqLoad(raw: String): Pair<Double?, ReadStatus> {
        val text = raw.trim()
        if (text.isEmpty()) return null to ReadStatus.UNSUPPORTED
        val pctPart = text.substringBefore('@').trim()
        val pct = pctPart.toDoubleOrNull() ?: return null to ReadStatus.IO_ERROR
        if (pct !in 0.0..100.0) return null to ReadStatus.IO_ERROR
        return pct to ReadStatus.OK
    }
}
