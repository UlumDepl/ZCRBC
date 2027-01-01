package com.pikoforge.vexel.core.logging

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.core.capability.DeviceCapabilities
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pengelola log debug dan crash lokal yang disimpan terpisah di filesDir/logs/.
 * Aman terhadap pembersihan cacheDir, menerapkan rotasi ukuran, serta menyensor pola rahasia.
 */
class CrashLogManager(
    private val context: Context,
    private val isDebugEnabledProvider: () -> Boolean,
    private val capabilitiesProvider: () -> DeviceCapabilities
) {
    private val logsDir: File
        get() = File(context.filesDir, LOGS_DIR_NAME).apply { if (!exists()) mkdirs() }

    private var previousHandler: Thread.UncaughtExceptionHandler? = null
    private var installed = false

    fun installGlobalHandler() {
        if (installed) return
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                recordCrash(thread, throwable)
            } catch (_: Exception) {
                // Jangan mengganggu delegasi handler asli saat proses akan berhenti.
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        installed = true
    }

    fun recordCrash(thread: Thread, throwable: Throwable) {
        val ts = System.currentTimeMillis()
        val fileName = "crash_${fileStamp(ts)}.txt"
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val rawTrace = sw.toString()

        val report = buildString {
            appendLine("=== Vexel Crash Report ===")
            appendLine("Timestamp: ${isoStamp(ts)}")
            appendLine("App: Vexel ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Thread: ${thread.name}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            val caps = capabilitiesProvider()
            appendLine("Capability: ${caps.level.name} (${caps.statusLabel})")
            appendLine("DebugLogEnabled: ${isDebugEnabledProvider()}")
            appendLine("StackTrace:")
            appendLine(sanitize(rawTrace))
        }.take(MAX_FILE_BYTES)

        val target = File(logsDir, fileName)
        target.writeText(report, Charsets.UTF_8)
        rotateLogs()
    }

    fun recordDebugEvent(tag: String, message: String) {
        if (!isDebugEnabledProvider()) return
        val ts = System.currentTimeMillis()
        val line = "${isoStamp(ts)} [$tag] ${sanitize(message)}\n"
        val file = File(logsDir, DEBUG_LOG_FILE_NAME)
        if (file.exists() && file.length() > MAX_FILE_BYTES) {
            file.writeText(line, Charsets.UTF_8)
        } else {
            file.appendText(line, Charsets.UTF_8)
        }
        rotateLogs()
    }

    fun listLogFiles(): List<File> {
        return logsDir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun totalLogBytes(): Long = listLogFiles().sumOf { it.length() }

    fun readCombinedLogs(): String {
        val files = listLogFiles()
        if (files.isEmpty()) return ""
        return files.joinToString("\n\n") { f ->
            "--- ${f.name} ---\n${sanitize(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault(""))}"
        }
    }

    fun createExportFile(): File? {
        val combined = readCombinedLogs()
        if (combined.isBlank()) return null
        val exportFile = File(logsDir, "vexel_log_export.txt")
        exportFile.writeText(combined, Charsets.UTF_8)
        return exportFile
    }

    fun createShareUri(file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun clearLogs() {
        listLogFiles().forEach { runCatching { it.delete() } }
    }

    private fun rotateLogs() {
        val files = listLogFiles()
        if (files.size > MAX_LOG_FILES) {
            files.drop(MAX_LOG_FILES).forEach { runCatching { it.delete() } }
        }
        var total = totalLogBytes()
        if (total > MAX_TOTAL_BYTES) {
            for (old in files.asReversed()) {
                if (total <= MAX_TOTAL_BYTES) break
                val len = old.length()
                if (old.delete()) {
                    total -= len
                }
            }
        }
    }

    private fun sanitize(input: String): String {
        return SECRET_REDACT_REGEX.replace(input) { m ->
            "${m.groupValues[1]}=[REDACTED]"
        }
    }

    private fun isoStamp(ms: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(ms))
    }

    private fun fileStamp(ms: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(ms))
    }

    companion object {
        private const val LOGS_DIR_NAME = "logs"
        private const val DEBUG_LOG_FILE_NAME = "debug_events.txt"
        private const val MAX_LOG_FILES = 10
        private const val MAX_FILE_BYTES = 256 * 1024
        private const val MAX_TOTAL_BYTES = 1024 * 1024
        private val SECRET_REDACT_REGEX =
            Regex("(?i)\\b(token|secret|password|passwd|apikey|api_key|bearer|authorization)\\s*[:=]\\s*\\S+")
    }
}
