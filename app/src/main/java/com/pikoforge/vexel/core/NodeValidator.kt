package com.pikoforge.vexel.core

/**
 * Pure-Kotlin validator for sysfs/proc node paths and values.
 * No Android or JNI dependency: safe to unit test on the JVM.
 */
object NodeValidator {

    // Allowed sysfs/proc prefixes (must match app/src/main/cpp/utils/file_fd.hpp exactly).
    private val ALLOWED_PREFIXES = listOf(
        "/sys/devices/system/cpu/",
        "/sys/class/thermal/",
        "/sys/class/kgsl/kgsl-3d0/",
        "/sys/class/devfreq/",
        "/sys/block/",
        "/sys/kernel/ged/hal/",
        "/proc/gpufreqv2/",
        "/proc/gpufreq/",
        "/sys/class/misc/mali0/device/",
        "/sys/kernel/gpu/",
        "/sys/class/power_supply/battery/",
        "/proc/swaps",
        "/proc/sys/vm/",
        "/sys/block/zram0/",
        "/sys/block/zram0",
        "/proc/meminfo",
        "/proc/version",
        "/proc/cpuinfo",
        "/proc/loadavg",
        "/proc/stat",
        "/proc/diskstats",
    )

    // Value characters allowed: alphanumeric, dot, underscore, hyphen.
    private val VALUE_REGEX = "^[A-Za-z0-9_.\\-]+$".toRegex()

    /**
     * Returns true when [path] starts with an allowed prefix, contains no
     * path traversal ("..") and no null byte.
     */
    fun isPathValid(path: String): Boolean {
        if (path.isBlank()) return false
        if (path.contains("..")) return false
        if (path.contains('\u0000')) return false
        return ALLOWED_PREFIXES.any { path.startsWith(it) } || isPlatformGpuUtilPath(path)
    }

    private fun isPlatformGpuUtilPath(path: String): Boolean {
        if (!path.startsWith("/sys/devices/platform/")) return false
        return path.endsWith(".mali/utilization") || path.endsWith(".gpu/utilization")
    }

    /**
     * Returns true when [value] contains only characters safe for writing
     * to a sysfs node via a single shell command.
     */
    fun isValueValid(value: String): Boolean {
        return value.isNotBlank() && VALUE_REGEX.matches(value)
    }

    /**
     * Checks whether a candidate governor is present in the device's
     * [availableGovernors] list.
     */
    fun isGovernorSupported(governor: String, availableGovernors: List<String>): Boolean {
        return isValueValid(governor) && availableGovernors.contains(governor)
    }

    /**
     * Checks whether a candidate I/O scheduler is present in the
     * [availableSchedulers] list.
     */
    fun isSchedulerSupported(scheduler: String, availableSchedulers: List<String>): Boolean {
        return isValueValid(scheduler) && availableSchedulers.contains(scheduler)
    }

    /**
     * Checks whether [frequencyKHz] is present in [availableFrequenciesKHz].
     */
    fun isFrequencySupported(frequencyKHz: Long, availableFrequenciesKHz: List<Long>): Boolean {
        return frequencyKHz > 0 && availableFrequenciesKHz.contains(frequencyKHz)
    }

    /**
     * Parses a comma-separated list of longs. Returns empty list on bad input.
     */
    fun parseLongList(csv: String): List<Long> {
        return csv.split(",").mapNotNull { s ->
            s.trim().toLongOrNull()
        }
    }

    /**
     * Parses a comma-separated list of strings.
     */
    fun parseStringList(csv: String): List<String> {
        return csv.split(",").map { it.trim() }.filter { it.isNotBlank() }
    }
}
