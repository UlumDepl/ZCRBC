package com.pikoforge.vexel.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * Optional AccessibilityService for real-time foreground app tracking.
 * Listens strictly to TYPE_WINDOW_STATE_CHANGED (never TYPE_WINDOW_CONTENT_CHANGED),
 * throttled to avoid CPU overhead, ignoring system overlays and self package.
 */
class VexelAccessibilityService : AccessibilityService() {

    private var accessibilityManager: AccessibilityManager? = null
    private var lastDispatchedPkg: String? = null
    private var lastDispatchElapsedMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        accessibilityManager = getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }

    override fun onDestroy() {
        accessibilityManager = null
        lastDispatchedPkg = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (pkg == SELF_PACKAGE) return
        val now = SystemClock.elapsedRealtime()
        if (pkg == lastDispatchedPkg && (now - lastDispatchElapsedMs) < THROTTLE_MS) return
        val transient = isTransientSystem(pkg)
        if (!transient && (now - lastDispatchElapsedMs) < MIN_EVENT_GAP_MS && pkg == lastDispatchedPkg) return
        lastDispatchedPkg = pkg
        lastDispatchElapsedMs = now

        foregroundCallback?.invoke(pkg, transient)
        if (!transient) {
            powerForegroundCallback?.invoke(pkg)
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "VexelAccessibilityService interrupted")
    }

    private fun isTransientSystem(packageName: String): Boolean {
        return packageName == SELF_PACKAGE ||
            packageName.startsWith("com.android.systemui") ||
            packageName.startsWith("com.android.server") ||
            packageName == "com.android.settings" ||
            packageName.startsWith("com.android.packageinstaller") ||
            packageName.startsWith("com.google.android.packageinstaller") ||
            packageName.startsWith("com.google.android.permissioncontroller") ||
            packageName.startsWith("com.android.permissioncontroller") ||
            packageName.contains("inputmethod") ||
            packageName.contains("honeyboard") ||
            packageName.contains("gboard")
    }

    fun isAccessibilityEnabled(): Boolean {
        return accessibilityManager?.isEnabled ?: false
    }

    companion object {
        const val TAG = "VexelAccessibilityService"
        private const val SELF_PACKAGE = "com.pikoforge.vexel"
        private const val THROTTLE_MS = 800L
        private const val MIN_EVENT_GAP_MS = 300L

        @Volatile
        private var foregroundCallback: ((String?, Boolean) -> Unit)? = null

        @Volatile
        private var powerForegroundCallback: ((String) -> Unit)? = null

        fun setOnForegroundChanged(callback: ((String?, Boolean) -> Unit)?) {
            foregroundCallback = callback
        }

        fun setOnPowerForegroundChanged(callback: ((String) -> Unit)?) {
            powerForegroundCallback = callback
        }
    }
}
