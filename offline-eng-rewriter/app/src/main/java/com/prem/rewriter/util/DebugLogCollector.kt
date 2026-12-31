package com.prem.rewriter.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DebugLogCollector(
    private val maxEvents: Int = DEFAULT_MAX_EVENTS,
) {
    private val lock = Any()
    private val events = ArrayDeque<String>(maxEvents)

    fun record(tag: String, message: String, throwable: Throwable? = null) {
        val timestamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val errorSuffix = throwable?.let {
            " | ${it.javaClass.simpleName}: ${it.message ?: "no message"}"
        }.orEmpty()
        val entry = "$timestamp [$tag] $message$errorSuffix"
        synchronized(lock) {
            if (events.size >= maxEvents) {
                events.removeFirst()
            }
            events.addLast(entry)
        }
    }

    fun snapshotEvents(): List<String> = synchronized(lock) { events.toList() }

    fun formatReport(
        deviceSummary: String,
        engineLabel: String,
        nativeLogLines: List<String>,
    ): String = buildString {
        appendLine("=== Offline English Rewriter Diagnostics ===")
        appendLine(deviceSummary)
        appendLine("Engine: $engineLabel")
        appendLine()
        appendLine("--- App Events ---")
        val recorded = snapshotEvents()
        if (recorded.isEmpty()) {
            appendLine("(none recorded yet)")
        } else {
            recorded.forEach(::appendLine)
        }
        appendLine()
        appendLine("--- Native / Process Logs ---")
        if (nativeLogLines.isEmpty()) {
            appendLine("(no matching native logs captured)")
        } else {
            nativeLogLines.forEach(::appendLine)
        }
    }.trimEnd()

    suspend fun collectReport(
        context: Context,
        engineLabel: String,
    ): String = withContext(Dispatchers.IO) {
        val deviceSummary = buildDeviceSummary(context)
        val filteredLogs = readOwnProcessLogcat()
        formatReport(
            deviceSummary = deviceSummary,
            engineLabel = engineLabel,
            nativeLogLines = filteredLogs,
        )
    }

    private fun buildDeviceSummary(context: Context): String {
        val abis = Build.SUPPORTED_ABIS.joinToString(", ")
        val ramSummary = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                val totalMb = memInfo.totalMem / (1024L * 1024L)
                val availMb = memInfo.availMem / (1024L * 1024L)
                "RAM: ${availMb} MB free / ${totalMb} MB total (lowMem=${memInfo.lowMemory})"
            } else {
                null
            }
        }.getOrNull()

        return buildString {
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL} ")
            append("(Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine()
            append("ABIs: $abis")
            if (ramSummary != null) {
                appendLine()
                append(ramSummary)
            }
        }
    }

    private fun readOwnProcessLogcat(): List<String> {
        return runCatching {
            val pid = Process.myPid().toString()
            val process = ProcessBuilder(
                "logcat",
                "-d",
                "--pid=$pid",
                "-v",
                "time",
            ).redirectErrorStream(true).start()

            val filtered = process.inputStream.bufferedReader().useLines { seq ->
                filterLogcatLines(seq.toList(), maxLines = MAX_NATIVE_LOG_LINES)
            }
            process.waitFor()
            filtered
        }.getOrElse { error ->
            listOf("Failed to read process logcat: ${error.localizedMessage ?: error.javaClass.simpleName}")
        }
    }

    companion object {
        private const val DEFAULT_MAX_EVENTS = 60
        private const val MAX_NATIVE_LOG_LINES = 120

        val shared = DebugLogCollector()

        private val INCLUDED_PATTERNS = listOf(
            "native",
            "tflite",
            "litert",
            "LiteRtRewriteEngine",
            "MlKitRewriteEngine",
            "CompositeRewriteEngine",
            "Adreno",
            "OpenCL",
            "nativeloader",
            "mldrift",
            "clEnqueue",
            "GenAi",
        )

        private val EXCLUDED_PATTERNS = listOf(
            "Replacing ",
            "OpenGLRenderer",
            "Choreographer",
            "InsetsController",
            "InputMethodManager",
            "Autofill Status",
        )

        fun filterLogcatLines(lines: List<String>, maxLines: Int = MAX_NATIVE_LOG_LINES): List<String> {
            return lines
                .asSequence()
                .filter { line ->
                    line.isNotBlank() &&
                        EXCLUDED_PATTERNS.none { excluded -> line.contains(excluded, ignoreCase = false) } &&
                        INCLUDED_PATTERNS.any { included -> line.contains(included, ignoreCase = true) }
                }
                .toList()
                .takeLast(maxLines)
        }
    }
}
