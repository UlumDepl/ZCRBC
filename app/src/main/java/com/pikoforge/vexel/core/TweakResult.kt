package com.pikoforge.vexel.core

import android.content.Context
import android.widget.Toast

/**
 * Result of a tweak or power operation. Sealed so every caller must handle each outcome.
 */
sealed interface TweakResult {
    data class Success(val message: String = "Applied") : TweakResult
    data class Unsupported(val node: String, val reason: String) : TweakResult
    data class PermissionDenied(val node: String) : TweakResult
    object RootUnavailable : TweakResult
    data class InvalidValue(val node: String, val value: String, val reason: String) : TweakResult
    data class IoError(val node: String, val message: String) : TweakResult

    companion object {
        const val NOT_SUPPORT_TOAST = "not support!"

        fun showNotSupportToast(context: Context) {
            Toast.makeText(context, NOT_SUPPORT_TOAST, Toast.LENGTH_SHORT).show()
        }

        fun toastMessageFor(result: TweakResult): String = when (result) {
            is Success -> result.message
            is Unsupported,
            is PermissionDenied,
            RootUnavailable -> NOT_SUPPORT_TOAST
            is InvalidValue -> result.reason
            is IoError -> result.message
        }

        fun isUnsupported(result: TweakResult): Boolean =
            result is Unsupported || result is PermissionDenied || result is RootUnavailable
    }
}
