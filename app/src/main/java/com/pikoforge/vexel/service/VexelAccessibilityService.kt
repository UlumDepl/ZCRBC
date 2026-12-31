package com.pikoforge.vexel.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * AccessibilityService opsional untuk Tier 3 deteksi foreground.
 * Mendengarkan TYPE_WINDOW_STATE_CHANGED untuk mendapatkan paket foreground
 * tanpa polling UsageStatsManager berulang kali.
 */
class VexelAccessibilityService : AccessibilityService() {

    private var accessibilityManager: AccessibilityManager? = null

    override fun onCreate() {
        super.onCreate()
        accessibilityManager = getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }

    override fun onDestroy() {
        accessibilityManager = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            val transient = pkg != null && isTransientSystem(pkg)
            foregroundCallback?.invoke(pkg, transient)
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "VexelAccessibilityService interrupted")
    }

    private fun isTransientSystem(packageName: String): Boolean {
        return packageName.startsWith("com.android.systemui") ||
            packageName.startsWith("com.android.server") ||
            packageName == "com.android.settings" ||
            packageName.startsWith("com.android.packageinstaller") ||
            packageName == "com.pikoforge.vexel"
    }

    fun isAccessibilityEnabled(): Boolean {
        return accessibilityManager?.isEnabled ?: false
    }

    companion object {
        const val TAG = "VexelAccessibilityService"
        @Volatile
        private var foregroundCallback: ((String?, Boolean) -> Unit)? = null

        fun setOnForegroundChanged(callback: ((String?, Boolean) -> Unit)?) {
            foregroundCallback = callback
        }
    }
}
