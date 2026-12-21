package com.example.util

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Synchronous persistent crash report & unhandled exception logger.
 * Writes fatal uncaught exceptions and unhandled coroutine/player errors synchronously to
 * `log/crash_report.txt` before process termination so users can view or share full stack traces
 * from Help Center on next launch.
 */
object AniLabCrashReporter {

    const val CRASH_FILE_NAME = "crash_report.txt"
    private const val UNREAD_MARKER_FILE = ".crash_unread"
    private const val MAX_CRASH_BYTES = 256L * 1024L
    private const val TRIM_KEEP_BYTES = 128L * 1024L
    private const val MAX_BREADCRUMBS = 18

    private val writeLock = Any()
    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS)

    @Volatile
    private var logDir: File? = null

    @Volatile
    private var installed = false

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    private val _hasUnreadCrash = MutableStateFlow(false)
    val hasUnreadCrash: StateFlow<Boolean> = _hasUnreadCrash.asStateFlow()

    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    private val shortTimeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    fun init(context: Context) {
        synchronized(writeLock) {
            if (logDir == null) {
                val baseDir = runCatching { context.getExternalFilesDir(null) }.getOrNull() ?: context.filesDir
                val dir = File(baseDir, "log")
                runCatching { dir.mkdirs() }
                logDir = dir
            }
            refreshUnreadStateLocked()
            if (!installed) {
                installUncaughtHandlerLocked()
            }
        }
    }

    internal fun initForTesting(customLogDir: File) {
        synchronized(writeLock) {
            customLogDir.mkdirs()
            logDir = customLogDir
            breadcrumbs.clear()
            refreshUnreadStateLocked()
        }
    }

    private fun installUncaughtHandlerLocked() {
        val currentDefault = Thread.getDefaultUncaughtExceptionHandler()
        previousHandler = currentDefault
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                recordCrashSync(
                    threadName = thread.name,
                    throwable = throwable,
                    fatal = true,
                    sourceTag = "UNCAUGHT_EXCEPTION"
                )
            } catch (_: Throwable) {
                // Never mask original exception inside handler
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        installed = true
    }

    fun addBreadcrumb(tag: String, details: String = "") {
        val stamp = shortTimeFormat.get()?.format(Date()).orEmpty()
        val cleanDetails = details.replace('\n', ' ').trim().take(140)
        val entry = if (cleanDetails.isEmpty()) "[$stamp] $tag" else "[$stamp] $tag: $cleanDetails"
        synchronized(breadcrumbs) {
            while (breadcrumbs.size >= MAX_BREADCRUMBS) {
                breadcrumbs.removeFirst()
            }
            breadcrumbs.addLast(entry)
        }
    }

    fun recordHandledException(
        sourceTag: String,
        throwable: Throwable,
        details: String = ""
    ) {
        recordCrashSync(
            threadName = Thread.currentThread().name,
            throwable = throwable,
            fatal = false,
            sourceTag = sourceTag,
            extraDetails = details
        )
    }

    fun recordCrashSync(
        threadName: String,
        throwable: Throwable,
        fatal: Boolean = true,
        sourceTag: String = "UNCAUGHT_EXCEPTION",
        extraDetails: String = ""
    ) {
        val dir = logDir ?: return
        val report = buildCrashEntry(
            threadName = threadName,
            throwable = throwable,
            fatal = fatal,
            sourceTag = sourceTag,
            extraDetails = extraDetails
        )

        synchronized(writeLock) {
            runCatching {
                if (!dir.exists()) {
                    dir.mkdirs()
                }
                val target = File(dir, CRASH_FILE_NAME)
                if (target.exists() && target.length() > MAX_CRASH_BYTES) {
                    val bytes = target.readBytes()
                    val start = (bytes.size - TRIM_KEEP_BYTES.toInt()).coerceAtLeast(0)
                    val firstNewline = (start until bytes.size)
                        .firstOrNull { bytes[it] == '\n'.code.toByte() }
                        ?.plus(1)
                        ?: start
                    target.writeBytes(bytes.copyOfRange(firstNewline, bytes.size))
                }
                FileOutputStream(target, true).use { fos ->
                    fos.write(report.toByteArray(Charsets.UTF_8))
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                if (fatal) {
                    val marker = File(dir, UNREAD_MARKER_FILE)
                    marker.writeText("${System.currentTimeMillis()}\n")
                    _hasUnreadCrash.value = true
                }
            }
        }
    }

    private fun buildCrashEntry(
        threadName: String,
        throwable: Throwable,
        fatal: Boolean,
        sourceTag: String,
        extraDetails: String
    ): String {
        val stamp = timestampFormat.get()?.format(Date()).orEmpty()
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        val recentCrumbs = synchronized(breadcrumbs) { breadcrumbs.toList() }
        val stackTraceText = StringWriter().use { sw ->
            PrintWriter(sw).use { pw ->
                throwable.printStackTrace(pw)
                pw.flush()
            }
            sw.toString().trimEnd()
        }

        val kind = if (fatal) "FATAL CRASH" else "NON-FATAL ERROR"
        return buildString {
            appendLine("============================================================")
            appendLine("[$stamp] $kind (v${BuildConfig.VERSION_NAME} / code ${BuildConfig.VERSION_CODE})")
            appendLine("Thread: $threadName | Source: $sourceTag")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
            appendLine("Screen: ${AniLabDiagnosticLogger.activeScreenTag} | ScrollSource: ${AniLabDiagnosticLogger.activeScrollSource} | Scrolling: ${AniLabDiagnosticLogger.isScrolling}")
            appendLine("PerfConfig: ${AniLabPerfConfig.summaryTag()}")
            appendLine("Heap: ${usedMb}/${maxMb}MB")
            if (extraDetails.isNotBlank()) {
                appendLine("Details: $extraDetails")
            }
            if (recentCrumbs.isNotEmpty()) {
                appendLine("Breadcrumbs:")
                recentCrumbs.takeLast(10).forEach { crumb ->
                    appendLine("  $crumb")
                }
            }
            appendLine("Stack Trace:")
            appendLine(stackTraceText)
            appendLine("============================================================")
            appendLine()
        }
    }

    fun readCrashReport(): String = synchronized(writeLock) {
        val dir = logDir ?: return ""
        val file = File(dir, CRASH_FILE_NAME)
        if (!file.exists()) return ""
        runCatching { file.readText() }.getOrDefault("")
    }

    fun getLatestCrashExcerpt(maxLines: Int = 24): String {
        val content = readCrashReport()
        if (content.isBlank()) return ""
        val marker = "============================================================"
        val sections = content.split(marker).map { it.trim() }.filter { it.isNotBlank() }
        val latest = sections.lastOrNull() ?: content.trim()
        val lines = latest.lines()
        return if (lines.size > maxLines) {
            lines.take(maxLines).joinToString("\n") + "\n... (open Crash Report Log for full trace)"
        } else {
            latest
        }
    }

    fun hasCrashReports(): Boolean = synchronized(writeLock) {
        val dir = logDir ?: return false
        val file = File(dir, CRASH_FILE_NAME)
        file.exists() && file.length() > 0L
    }

    fun getCrashFilePath(): String {
        val dir = logDir ?: return "(not initialized)"
        return File(dir, CRASH_FILE_NAME).absolutePath
    }

    fun markCrashRead() {
        synchronized(writeLock) {
            val dir = logDir ?: return
            runCatching { File(dir, UNREAD_MARKER_FILE).delete() }
            _hasUnreadCrash.value = false
        }
    }

    fun clearCrashReports() {
        synchronized(writeLock) {
            val dir = logDir ?: return
            runCatching { File(dir, CRASH_FILE_NAME).delete() }
            runCatching { File(dir, UNREAD_MARKER_FILE).delete() }
            _hasUnreadCrash.value = false
        }
    }

    fun buildShareableCrashText(): String {
        val report = readCrashReport()
        val sb = StringBuilder()
        sb.appendLine("AniLab Crash Report (v${BuildConfig.VERSION_NAME} / code ${BuildConfig.VERSION_CODE})")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("PerfConfig: ${AniLabPerfConfig.summaryTag()}")
        sb.appendLine("File: ${getCrashFilePath()}")
        sb.appendLine()
        if (report.isBlank()) {
            sb.appendLine("No crash reports recorded.")
        } else {
            sb.appendLine(report.trimEnd())
        }
        return sb.toString()
    }

    private fun refreshUnreadStateLocked() {
        val dir = logDir
        _hasUnreadCrash.value = if (dir == null) {
            false
        } else {
            val marker = File(dir, UNREAD_MARKER_FILE)
            val file = File(dir, CRASH_FILE_NAME)
            marker.exists() && file.exists() && file.length() > 0L
        }
    }
}
