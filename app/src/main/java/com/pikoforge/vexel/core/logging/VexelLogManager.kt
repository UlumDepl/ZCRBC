package com.pikoforge.vexel.core.logging

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Looper
import android.util.Log
import com.pikoforge.vexel.BuildConfig
import com.pikoforge.vexel.core.capability.DeviceCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

enum class LogFilter {
    ALL, CRASH, RUNTIME
}

data class LogSummaryStats(
    val crashCount: Int = 0,
    val runtimeBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val totalFileCount: Int = 0,
    val lastCrashTimestampMs: Long? = null
)

data class CachedMetadataSnapshot(
    val appName: String = "Vexel",
    val packageName: String = "com.pikoforge.vexel",
    val versionName: String = BuildConfig.VERSION_NAME,
    val versionCode: Int = BuildConfig.VERSION_CODE,
    val isDebug: Boolean = BuildConfig.DEBUG,
    val manufacturer: String = Build.MANUFACTURER.orEmpty(),
    val model: String = Build.MODEL.orEmpty(),
    val brand: String = Build.BRAND.orEmpty(),
    val device: String = Build.DEVICE.orEmpty(),
    val board: String = Build.BOARD.orEmpty(),
    val hardware: String = Build.HARDWARE.orEmpty(),
    val soc: String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE.orEmpty(),
    val abis: String = Build.SUPPORTED_ABIS.joinToString(", "),
    val androidVersion: String = Build.VERSION.RELEASE.orEmpty(),
    val apiLevel: Int = Build.VERSION.SDK_INT,
    val securityPatch: String = Build.VERSION.SECURITY_PATCH.orEmpty(),
    val buildId: String = Build.ID.orEmpty(),
    val kernelRelease: String = "memuat...",
    val activeLanguage: String = "Sistem",
    val activeTheme: String = "Sistem",
    val memInfoSummary: String = "N/A"
)

/**
 * Pengelola Log Debug dan Laporan Crash Vexel (`filesDir/logs/`).
 * - Diinisialisasi di baris paling awal Application.onCreate() dengan penjaga AtomicBoolean.
 * - Crash fatal ditulis SINKRON via FileOutputStream + flush() + fd.sync() sebelum mendelegasikan handler OS.
 * - API 30+ memeriksa ApplicationExitInfo untuk melacak crash native C++/JNI & ANR.
 * - Ring buffer 50 breadcrumb in-memory, rotasi runtime.log -> runtime.prev.log (512 KB),
 *   maksimal 8 file crash (<= 128 KB/file), serta penyamaran rahasia sebelum simpan/ekspor.
 */
object VexelLogManager {

    private const val TAG = "VexelLogManager"
    private const val LOGS_DIR = "logs"
    private const val EXPORTS_DIR = "exports"
    private const val RUNTIME_LOG_NAME = "runtime.log"
    private const val RUNTIME_PREV_NAME = "runtime.prev.log"
    private const val LAST_EXIT_TS_FILE = ".last_exit_ts"
    private const val MAX_BREADCRUMBS = 50
    private const val MAX_CRASH_FILES = 8
    private const val MAX_CRASH_BYTES = 128 * 1024
    private const val MAX_RUNTIME_BYTES = 512 * 1024
    private const val DEFAULT_CLIPBOARD_MAX_BYTES = 150 * 1024

    private val SECRET_REGEX = Regex(
        "(?i)\\b(token|secret|password|passwd|apikey|api_key|bearer|authorization|cookie|set-cookie|x-api-key)\\s*[:=]\\s*\\S+"
    )
    private val AUTH_HEADER_REGEX = Regex(
        "(?i)(authorization\\s*:\\s*(?:bearer|basic|token)\\s+)\\S+"
    )

    private val handlingCrash = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)
    private val breadcrumbLock = Any()
    private val fileLock = Any()
    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Volatile
    private var isDebugEnabledProvider: () -> Boolean = { false }

    @Volatile
    private var capabilitiesProvider: () -> DeviceCapabilities = { DeviceCapabilities() }

    @Volatile
    private var rootServiceStatusProvider: () -> String = { "tidak terikat" }

    @Volatile
    private var metaSnapshot = CachedMetadataSnapshot()

    private val _statsFlow = MutableStateFlow(LogSummaryStats())
    val statsFlow: StateFlow<LogSummaryStats> = _statsFlow.asStateFlow()

    /**
     * Pasang handler paling awal di Application.onCreate() sebelum komponen lain berjalan.
     */
    fun init(context: Context) {
        appContext = context.applicationContext
        if (initialized.compareAndSet(false, true)) {
            metaSnapshot = CachedMetadataSnapshot(packageName = context.packageName)
            previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                if (!handlingCrash.compareAndSet(false, true)) {
                    previousHandler?.uncaughtException(thread, throwable)
                    return@setDefaultUncaughtExceptionHandler
                }
                try {
                    recordCrashSync(thread, throwable)
                } catch (t: Throwable) {
                    Log.e(TAG, "Gagal menulis laporan crash sinkron", t)
                } finally {
                    previousHandler?.uncaughtException(thread, throwable)
                }
            }
            refreshCachedSystemMetaAsync()
            checkHistoricalExitsAsync()
            refreshStatsAsync()
        }
    }

    /**
     * Hubungkan provider runtime setelah SettingsStore & CapabilityRepository dibuat.
     */
    fun bindProviders(
        debugEnabled: () -> Boolean,
        capabilities: () -> DeviceCapabilities,
        rootServiceStatus: () -> String,
        activeLanguageProvider: () -> String,
        activeThemeProvider: () -> String
    ) {
        isDebugEnabledProvider = debugEnabled
        capabilitiesProvider = capabilities
        rootServiceStatusProvider = rootServiceStatus
        metaSnapshot = metaSnapshot.copy(
            activeLanguage = activeLanguageProvider(),
            activeTheme = activeThemeProvider()
        )
        refreshCachedSystemMetaAsync()
    }

    fun updateUiPreferences(languageLabel: String, themeLabel: String) {
        metaSnapshot = metaSnapshot.copy(
            activeLanguage = languageLabel,
            activeTheme = themeLabel
        )
    }

    fun event(tag: String, message: String) {
        record("INFO", tag, message, forceDisk = false)
    }

    fun warn(tag: String, message: String, throwable: Throwable? = null) {
        val full = if (throwable != null) "$message (${throwable::class.java.simpleName}: ${throwable.message})" else message
        record("WARN", tag, full, forceDisk = false)
    }

    fun error(tag: String, message: String, throwable: Throwable? = null) {
        val full = if (throwable != null) "$message (${throwable::class.java.simpleName}: ${throwable.message})" else message
        record("ERROR", tag, full, forceDisk = false)
    }

    private fun record(level: String, tag: String, message: String, forceDisk: Boolean) {
        val ts = System.currentTimeMillis()
        val safeMsg = sanitize(message)
        val line = "${isoStamp(ts)} [$level/$tag] $safeMsg"
        synchronized(breadcrumbLock) {
            if (breadcrumbs.size >= MAX_BREADCRUMBS) {
                breadcrumbs.removeFirst()
            }
            breadcrumbs.addLast(line)
        }
        if (forceDisk || isDebugEnabledProvider()) {
            ioScope.launch {
                try {
                    appendRuntimeLine(line)
                    refreshStatsInternal()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Jangan pernah memicu loop exception saat menulis log
                }
            }
        }
    }

    private fun recordCrashSync(thread: Thread, throwable: Throwable) {
        val ctx = appContext ?: return
        val dir = ensureLogsDir(ctx) ?: return
        val ts = System.currentTimeMillis()
        val fileName = "crash_${fileStamp(ts)}.log"
        val report = buildCrashReport(ts, thread, throwable)

        synchronized(fileLock) {
            val target = File(dir, fileName)
            FileOutputStream(target, false).use { fos ->
                fos.write(report.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            trimCrashFilesLocked(dir)
        }
    }

    private fun buildCrashReport(ts: Long, thread: Thread, throwable: Throwable): String {
        val meta = metaSnapshot
        val caps = runCatching { capabilitiesProvider() }.getOrElse { DeviceCapabilities() }
        val rt = Runtime.getRuntime()
        val heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
        val heapMaxMb = rt.maxMemory() / (1024.0 * 1024.0)
        val isMain = runCatching { Looper.getMainLooper().thread === thread }.getOrDefault(false)

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val causeChain = buildCauseChain(throwable)
        val crumbs = snapshotBreadcrumbs()

        val full = buildString {
            appendLine("==================================================")
            appendLine("VEXEL CRASH REPORT")
            appendLine("==================================================")
            appendLine()
            appendLine("[APPLICATION]")
            appendLine("Name: ${meta.appName}")
            appendLine("Package: ${meta.packageName}")
            appendLine("Version: ${meta.versionName} (${meta.versionCode})")
            appendLine("DebugBuild: ${meta.isDebug}")
            appendLine()
            appendLine("[DEVICE]")
            appendLine("Manufacturer: ${meta.manufacturer}")
            appendLine("Model: ${meta.model}")
            appendLine("Brand: ${meta.brand}")
            appendLine("Device: ${meta.device}")
            appendLine("Board: ${meta.board}")
            appendLine("Hardware: ${meta.hardware}")
            appendLine("SoC: ${meta.soc}")
            appendLine("ABIs: ${meta.abis}")
            appendLine("Language: ${meta.activeLanguage}")
            appendLine("Theme: ${meta.activeTheme}")
            appendLine()
            appendLine("[OS & KERNEL]")
            appendLine("Android: ${meta.androidVersion} (API ${meta.apiLevel})")
            appendLine("SecurityPatch: ${meta.securityPatch}")
            appendLine("BuildId: ${meta.buildId}")
            appendLine("Kernel: ${meta.kernelRelease}")
            appendLine()
            appendLine("[PRIVILEGE]")
            appendLine("Mode: ${caps.level.name} (${caps.statusLabel})")
            appendLine("RootManager: ${caps.rootManagerName ?: "Tidak terdeteksi"}")
            appendLine("RootServiceVsShell: ${runCatching { rootServiceStatusProvider() }.getOrDefault("unknown")}")
            appendLine("DiagCode: ${caps.diagCode.name} (${sanitize(caps.diagDetail)})")
            appendLine()
            appendLine("[RUNTIME]")
            appendLine("Timestamp: ${isoStamp(ts)}")
            appendLine("Thread: ${thread.name} (id=${threadIdCompat(thread)}, main=$isMain)")
            appendLine("JavaHeap: ${String.format(Locale.US, "%.1f", heapUsedMb)} / ${String.format(Locale.US, "%.1f", heapMaxMb)} MB")
            appendLine("MemoryCached: ${meta.memInfoSummary}")
            appendLine()
            appendLine("[EXCEPTION]")
            appendLine("Type: ${throwable::class.java.name}")
            appendLine("Message: ${sanitize(throwable.message ?: "<none>")}")
            if (causeChain.isNotEmpty()) {
                appendLine("CauseAndSuppressed:")
                causeChain.forEach { appendLine("  - $it") }
            }
            appendLine("StackTrace:")
            appendLine(sanitize(sw.toString().trimEnd()))
            appendLine()
            appendLine("[RECENT BREADCRUMBS]")
            if (crumbs.isEmpty()) {
                appendLine("(kosong)")
            } else {
                crumbs.forEach { appendLine(it) }
            }
        }
        return clampUtf8Bytes(full, MAX_CRASH_BYTES)
    }

    private fun threadIdCompat(thread: Thread): Long {
        return if (Build.VERSION.SDK_INT >= 36) {
            thread.threadId()
        } else {
            @Suppress("DEPRECATION")
            thread.id
        }
    }

    private fun buildCauseChain(root: Throwable): List<String> {
        val out = mutableListOf<String>()
        val visited = HashSet<Throwable>()
        var cur: Throwable? = root.cause
        var depth = 0
        while (cur != null && visited.add(cur) && depth < 12) {
            out.add("Cause: ${cur::class.java.name}: ${sanitize(cur.message ?: "")}")
            cur.suppressed.forEach { sup ->
                out.add("Suppressed: ${sup::class.java.name}: ${sanitize(sup.message ?: "")}")
            }
            cur = cur.cause
            depth++
        }
        root.suppressed.forEach { sup ->
            out.add("Suppressed: ${sup::class.java.name}: ${sanitize(sup.message ?: "")}")
        }
        return out
    }

    private fun appendRuntimeLine(line: String) {
        val ctx = appContext ?: return
        val dir = ensureLogsDir(ctx) ?: return
        synchronized(fileLock) {
            val runtimeFile = File(dir, RUNTIME_LOG_NAME)
            val prevFile = File(dir, RUNTIME_PREV_NAME)
            if (runtimeFile.exists() && runtimeFile.length() >= MAX_RUNTIME_BYTES) {
                if (prevFile.exists()) runCatching { prevFile.delete() }
                if (!runtimeFile.renameTo(prevFile)) {
                    runCatching { runtimeFile.delete() }
                }
            }
            FileOutputStream(runtimeFile, true).use { fos ->
                fos.write((line + "\n").toByteArray(Charsets.UTF_8))
                fos.flush()
            }
        }
    }

    private fun trimCrashFilesLocked(dir: File) {
        val crashFiles = dir.listFiles { f ->
            f.isFile && f.name.startsWith("crash_") && f.name.endsWith(".log")
        }?.sortedByDescending { it.lastModified() } ?: return
        if (crashFiles.size > MAX_CRASH_FILES) {
            crashFiles.drop(MAX_CRASH_FILES).forEach { runCatching { it.delete() } }
        }
    }

    private fun refreshCachedSystemMetaAsync() {
        val ctx = appContext ?: return
        ioScope.launch {
            try {
                val kernel = runCatching { File("/proc/version").readText(Charsets.UTF_8).trim() }
                    .getOrDefault("unknown")
                var memTotalMb = -1L
                var memAvailMb = -1L
                runCatching {
                    File("/proc/meminfo").bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            when {
                                line.startsWith("MemTotal:") -> memTotalMb = extractKb(line) / 1024L
                                line.startsWith("MemAvailable:") -> memAvailMb = extractKb(line) / 1024L
                            }
                        }
                    }
                }
                val memStr = if (memTotalMb > 0L && memAvailMb >= 0L) {
                    "MemAvailable ${memAvailMb} MB / MemTotal ${memTotalMb} MB"
                } else {
                    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                    val mi = ActivityManager.MemoryInfo()
                    am?.getMemoryInfo(mi)
                    if (mi.totalMem > 0L) {
                        "MemAvailable ${mi.availMem / (1024 * 1024)} MB / MemTotal ${mi.totalMem / (1024 * 1024)} MB"
                    } else {
                        "N/A"
                    }
                }
                metaSnapshot = metaSnapshot.copy(
                    kernelRelease = sanitize(kernel),
                    memInfoSummary = memStr
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep defaults
            }
        }
    }

    private fun checkHistoricalExitsAsync() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val ctx = appContext ?: return
        ioScope.launch {
            try {
                val dir = ensureLogsDir(ctx) ?: return@launch
                val tsFile = File(dir, LAST_EXIT_TS_FILE)
                val lastTs = runCatching { tsFile.readText(Charsets.UTF_8).trim().toLongOrNull() }.getOrNull() ?: 0L
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@launch
                val reasons = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5)
                var newestTs = lastTs
                val recordedLines = mutableListOf<String>()
                for (info in reasons.sortedBy { it.timestamp }) {
                    if (info.timestamp <= lastTs) continue
                    if (info.timestamp > newestTs) newestTs = info.timestamp
                    if (!isTrackedExitReason(info.reason)) continue
                    val reasonLabel = exitReasonName(info.reason)
                    val desc = sanitize(info.description.orEmpty().ifBlank { "-" })
                    val traceSnippet = runCatching {
                        info.traceInputStream?.bufferedReader()?.use { reader ->
                            reader.lineSequence().take(18).joinToString(" | ")
                        }
                    }.getOrNull()?.let { sanitize(it) }.orEmpty()
                    val summary = "${isoStamp(info.timestamp)} [EXIT/$reasonLabel] imp=${info.importance} " +
                        "pss=${info.pss}KB rss=${info.rss}KB desc=$desc" +
                        if (traceSnippet.isNotBlank()) " trace=[$traceSnippet]" else ""
                    recordedLines.add(summary)
                }
                if (recordedLines.isNotEmpty()) {
                    recordedLines.forEach { appendRuntimeLine(it) }
                }
                if (newestTs > lastTs) {
                    runCatching { tsFile.writeText(newestTs.toString(), Charsets.UTF_8) }
                }
                refreshStatsInternal()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Jangan ganggu startup bila API exit info terbatas OEM
            }
        }
    }

    private fun isTrackedExitReason(reason: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return reason == ApplicationExitInfo.REASON_CRASH ||
            reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            reason == ApplicationExitInfo.REASON_ANR ||
            reason == ApplicationExitInfo.REASON_LOW_MEMORY ||
            reason == ApplicationExitInfo.REASON_SIGNALED
    }

    private fun exitReasonName(reason: Int): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return reason.toString()
        return when (reason) {
            ApplicationExitInfo.REASON_CRASH -> "CRASH"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
            ApplicationExitInfo.REASON_ANR -> "ANR"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
            ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
            else -> "OTHER($reason)"
        }
    }

    fun refreshStatsAsync() {
        ioScope.launch {
            try {
                refreshStatsInternal()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Ignore
            }
        }
    }

    fun computeStats(): LogSummaryStats {
        val ctx = appContext ?: return LogSummaryStats()
        val dir = File(ctx.filesDir, LOGS_DIR)
        if (!dir.exists()) return LogSummaryStats()
        synchronized(fileLock) {
            val crashes = listCrashFilesLocked(dir)
            val runtimes = listRuntimeFilesLocked(dir)
            val runtimeBytes = runtimes.sumOf { it.length() }
            val crashBytes = crashes.sumOf { it.length() }
            val lastCrash = crashes.firstOrNull()?.lastModified()?.takeIf { it > 0L }
            return LogSummaryStats(
                crashCount = crashes.size,
                runtimeBytes = runtimeBytes,
                totalBytes = runtimeBytes + crashBytes,
                totalFileCount = crashes.size + runtimes.size,
                lastCrashTimestampMs = lastCrash
            )
        }
    }

    private fun refreshStatsInternal() {
        _statsFlow.value = computeStats()
    }

    fun readLogs(filter: LogFilter = LogFilter.ALL): String {
        val ctx = appContext ?: return ""
        val dir = File(ctx.filesDir, LOGS_DIR)
        if (!dir.exists()) return ""
        synchronized(fileLock) {
            val files = when (filter) {
                LogFilter.CRASH -> listCrashFilesLocked(dir)
                LogFilter.RUNTIME -> listRuntimeFilesLocked(dir)
                LogFilter.ALL -> listCrashFilesLocked(dir) + listRuntimeFilesLocked(dir)
            }
            if (files.isEmpty()) return ""
            return files.joinToString("\n\n") { f ->
                val body = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
                "--- ${f.name} ---\n${sanitize(body.trimEnd())}"
            }
        }
    }

    fun buildClipboardText(maxBytes: Int = DEFAULT_CLIPBOARD_MAX_BYTES): String {
        val raw = readLogs(LogFilter.ALL)
        if (raw.isBlank()) return ""
        val rawBytes = raw.toByteArray(Charsets.UTF_8)
        if (rawBytes.size <= maxBytes) return raw

        val marker = "[... dipotong karena batas clipboard 150 KB; menampilkan log terbaru ...]\n"
        val budget = (maxBytes - marker.toByteArray(Charsets.UTF_8).size).coerceAtLeast(1024)
        val lines = raw.lines()
        val kept = ArrayDeque<String>()
        var used = 0
        for (line in lines.asReversed()) {
            val size = line.toByteArray(Charsets.UTF_8).size + 1
            if (used + size > budget) break
            kept.addFirst(line)
            used += size
        }
        return marker + kept.joinToString("\n")
    }

    fun createExportFile(): File? {
        val ctx = appContext ?: return null
        val content = readLogs(LogFilter.ALL)
        if (content.isBlank()) return null
        val exportsDir = File(ctx.cacheDir, EXPORTS_DIR).apply { if (!exists()) mkdirs() }
        val fileName = "vexel_log_${fileStamp(System.currentTimeMillis())}.txt"
        val target = File(exportsDir, fileName)
        FileOutputStream(target, false).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.flush()
        }
        return target
    }

    fun clearAllLogs() {
        val ctx = appContext ?: return
        val dir = File(ctx.filesDir, LOGS_DIR)
        synchronized(fileLock) {
            if (dir.exists()) {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.name != LAST_EXIT_TS_FILE) {
                        runCatching { f.delete() }
                    }
                }
            }
            val exportsDir = File(ctx.cacheDir, EXPORTS_DIR)
            if (exportsDir.exists()) {
                exportsDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
            }
        }
        synchronized(breadcrumbLock) {
            breadcrumbs.clear()
        }
        refreshStatsInternal()
    }

    private fun listCrashFilesLocked(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith("crash_") && f.name.endsWith(".log") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    private fun listRuntimeFilesLocked(dir: File): List<File> =
        listOf(RUNTIME_LOG_NAME, RUNTIME_PREV_NAME)
            .map { File(dir, it) }
            .filter { it.exists() && it.isFile && it.length() > 0L }

    private fun ensureLogsDir(ctx: Context): File? {
        val dir = File(ctx.filesDir, LOGS_DIR)
        if (!dir.exists() && !dir.mkdirs()) return null
        return dir
    }

    private fun snapshotBreadcrumbs(): List<String> = synchronized(breadcrumbLock) {
        breadcrumbs.toList()
    }

    private fun sanitize(input: String): String {
        val step1 = AUTH_HEADER_REGEX.replace(input) { m -> "${m.groupValues[1]}[REDACTED]" }
        return SECRET_REGEX.replace(step1) { m -> "${m.groupValues[1]}=[REDACTED]" }
    }

    private fun clampUtf8Bytes(text: String, maxBytes: Int): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        return String(bytes, 0, maxBytes, Charsets.UTF_8)
    }

    private fun extractKb(line: String): Long {
        val parts = line.trim().split(Regex("\\s+"))
        return parts.getOrNull(1)?.toLongOrNull() ?: 0L
    }

    private fun isoStamp(ms: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        fmt.timeZone = TimeZone.getDefault()
        val raw = fmt.format(Date(ms))
        return if (raw.length >= 5) {
            raw.substring(0, raw.length - 2) + ":" + raw.substring(raw.length - 2)
        } else {
            raw
        }
    }

    private fun fileStamp(ms: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date(ms))
    }
}
