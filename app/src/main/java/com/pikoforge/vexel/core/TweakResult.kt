package com.pikoforge.vexel.core

/**
 * Result of a tweak operation. Sealed so every caller must handle each outcome.
 */
sealed interface TweakResult {
    data class Success(val message: String = "Applied") : TweakResult
    data class Unsupported(val node: String, val reason: String) : TweakResult
    data class PermissionDenied(val node: String) : TweakResult
    object RootUnavailable : TweakResult
    data class InvalidValue(val node: String, val value: String, val reason: String) : TweakResult
    data class IoError(val node: String, val message: String) : TweakResult
}
