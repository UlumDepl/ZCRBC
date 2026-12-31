package com.pikoforge.vexel.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeValidatorTest {

    @Test
    fun allowedPathReturnsTrue() {
        assertTrue(NodeValidator.isPathValid("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor"))
        assertTrue(NodeValidator.isPathValid("/sys/class/thermal/thermal_zone0/temp"))
        assertTrue(NodeValidator.isPathValid("/sys/class/devfreq/cpufreq/df_cur_freq"))
        assertTrue(NodeValidator.isPathValid("/sys/block/mmcblk0/queue/scheduler"))
        assertTrue(NodeValidator.isPathValid("/proc/meminfo"))
        assertTrue(NodeValidator.isPathValid("/proc/version"))
        assertTrue(NodeValidator.isPathValid("/proc/cpuinfo"))
        assertTrue(NodeValidator.isPathValid("/proc/loadavg"))
        assertTrue(NodeValidator.isPathValid("/proc/stat"))
        assertTrue(NodeValidator.isPathValid("/sys/devices/platform/13000000.mali/utilization"))
        assertTrue(NodeValidator.isPathValid("/sys/devices/platform/12340000.gpu/utilization"))
    }

    @Test
    fun pathTraversalIsRejected() {
        assertFalse(NodeValidator.isPathValid("/sys/devices/system/cpu/../etc/passwd"))
        assertFalse(NodeValidator.isPathValid("/proc/../etc/shadow"))
        assertFalse(NodeValidator.isPathValid("/sys/class/thermal/../../etc/passwd"))
    }

    @Test
    fun nullByteIsRejected() {
        assertFalse(NodeValidator.isPathValid("/sys/devices/system/cpu/cpu0\u0000/cpufreq/scaling_governor"))
    }

    @Test
    fun disallowedPathIsRejected() {
        assertFalse(NodeValidator.isPathValid("/etc/passwd"))
        assertFalse(NodeValidator.isPathValid("/data/local/tmp/secret"))
        assertFalse(NodeValidator.isPathValid("/sys/kernel/debug/something"))
        assertFalse(NodeValidator.isPathValid("/sys/devices/platform/evil/secret"))
        assertFalse(NodeValidator.isPathValid(""))
        assertFalse(NodeValidator.isPathValid(" "))
    }

    @Test
    fun validValueReturnsTrue() {
        assertTrue(NodeValidator.isValueValid("schedutil"))
        assertTrue(NodeValidator.isValueValid("performance"))
        assertTrue(NodeValidator.isValueValid("noop"))
        assertTrue(NodeValidator.isValueValid("1000000"))
        assertTrue(NodeValidator.isValueValid("1.2.3"))
        assertTrue(NodeValidator.isValueValid("a-b_c.d"))
    }

    @Test
    fun shellInjectionCharactersAreRejected() {
        assertFalse(NodeValidator.isValueValid("; reboot"))
        assertFalse(NodeValidator.isValueValid("&& reboot"))
        assertFalse(NodeValidator.isValueValid("| reboot"))
        assertFalse(NodeValidator.isValueValid("`reboot`"))
        assertFalse(NodeValidator.isValueValid("schedutil "))
        assertFalse(NodeValidator.isValueValid("schedutil\nreboot"))
        assertFalse(NodeValidator.isValueValid(""))
        assertFalse(NodeValidator.isValueValid(" "))
    }

    @Test
    fun governorSupportedAgainstAvailableList() {
        val available = listOf("performance", "powersave", "schedutil", "ondemand")
        assertTrue(NodeValidator.isGovernorSupported("schedutil", available))
        assertTrue(NodeValidator.isGovernorSupported("performance", available))
        assertFalse(NodeValidator.isGovernorSupported("unknown", available))
        assertFalse(NodeValidator.isGovernorSupported("; rm -rf /", available))
    }

    @Test
    fun schedulerSupportedAgainstAvailableList() {
        val available = listOf("noop", "cfq", "deadline", "kyber")
        assertTrue(NodeValidator.isSchedulerSupported("kyber", available))
        assertFalse(NodeValidator.isSchedulerSupported("nonexistent", available))
    }

    @Test
    fun frequencySupportedAgainstAvailableList() {
        val available = listOf(384000L, 1000000L, 1800000L, 2400000L)
        assertTrue(NodeValidator.isFrequencySupported(1000000L, available))
        assertFalse(NodeValidator.isFrequencySupported(999999L, available))
        assertFalse(NodeValidator.isFrequencySupported(0L, available))
        assertFalse(NodeValidator.isFrequencySupported(-1L, available))
    }

    @Test
    fun parseLongListHandlesValidAndInvalid() {
        assertTrue(NodeValidator.parseLongList("384000,1000000,2400000") == listOf(384000L, 1000000L, 2400000L))
        assertTrue(NodeValidator.parseLongList("") == emptyList<Long>())
        assertTrue(NodeValidator.parseLongList("abc,def") == emptyList<Long>())
        assertTrue(NodeValidator.parseLongList("100,abc,200") == listOf(100L, 200L))
    }

    @Test
    fun parseStringListHandlesValidAndInvalid() {
        assertTrue(NodeValidator.parseStringList("noop,cfq,deadline") == listOf("noop", "cfq", "deadline"))
        assertTrue(NodeValidator.parseStringList("") == emptyList<String>())
        assertTrue(NodeValidator.parseStringList("noop,,cfq") == listOf("noop", "cfq"))
    }
}
