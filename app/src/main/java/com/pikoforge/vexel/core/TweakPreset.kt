package com.pikoforge.vexel.core

/**
 * Tweak preset definitions. Each preset specifies target governor, min/max
 * frequency and I/O scheduler per cluster.
 */
sealed class TweakPreset(val name: String, val label: String) {

    object Balanced : TweakPreset("balanced", "Seimbang")
    object Performance : TweakPreset("performance", "Performa")
    object BatterySaver : TweakPreset("battery_saver", "Hemat Baterai")
    object RestoreDefault : TweakPreset("restore", "Pulihkan Default")

    companion object {
        fun fromString(str: String): TweakPreset {
            return when (str) {
                "performance" -> Performance
                "battery_saver" -> BatterySaver
                "restore" -> RestoreDefault
                else -> Balanced
            }
        }

        val all: List<TweakPreset> by lazy { listOf(Balanced, Performance, BatterySaver) }
    }
}

/**
 * Describes a single tweak target: node path, desired value, and validation
 * against the device's currently available options.
 */
data class TweakTarget(
    val node: String,
    val value: String,
    val allowedValues: List<String> = emptyList(),
    val validator: (String) -> Boolean = { NodeValidator.isValueValid(it) }
)
