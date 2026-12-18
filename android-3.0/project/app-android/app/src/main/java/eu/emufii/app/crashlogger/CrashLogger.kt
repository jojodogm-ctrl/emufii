package eu.emufii.app.crashlogger

import android.content.Context
import android.util.Log
import eu.emufii.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashLog(
    val fileName: String,
    val timestamp: Long,
    val content: String,
    val preview: String
)

/** Writes uncaught exceptions to filesDir/crashes/ (ten kept), then defers to the platform handler. */
object CrashLogger {
    private const val TAG = "CrashLogger"
    private const val CRASH_DIR = "crashes"
    private const val MAX_CRASH_FILES = 10

    private lateinit var defaultHandler: Thread.UncaughtExceptionHandler
    private lateinit var appContext: Context

    fun initialize(context: Context) {
        appContext = context.applicationContext
        defaultHandler = requireNotNull(Thread.getDefaultUncaughtExceptionHandler()) {
            "Default exception handler cannot be null"
        }

        CrashReporting.initialize(appContext)
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                logCrash(throwable, thread)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to log crash", e)
            }
            runCatching { eu.emufii.app.theme.ThemeStore.noteCrash(appContext) }
            defaultHandler.uncaughtException(thread, throwable)
        }
    }

    private fun logCrash(throwable: Throwable, thread: Thread) {
        val timestamp = System.currentTimeMillis()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
        val fileName = "crash_${dateFormat.format(Date(timestamp))}.txt"

        val crashDir = File(appContext.filesDir, CRASH_DIR)
        if (!crashDir.exists()) crashDir.mkdirs()

        val crashFile = File(crashDir, fileName)

        try {
            val stackTrace = getStackTraceString(throwable)
            val crashReport = buildCrashReport(timestamp, thread, stackTrace)
            crashFile.writeText(crashReport)
            cleanupOldCrashes(crashDir)
            writePublicCopy(fileName, crashReport)
            if (CrashReporting.available) {
                val event = pendingCrash(throwable, android.os.Build.VERSION.SDK_INT)
                CrashReporting.pending(appContext).save(fileName, event, CrashReporting.enabled)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write crash log", e)
        }
    }

    // Android/media/eu.emufii.app/crashes: reachable from any file manager or over USB, no permission needed.
    private fun publicCrashDir(): File? =
        appContext.externalMediaDirs.firstOrNull()?.let { File(it, CRASH_DIR) }

    private fun writePublicCopy(fileName: String, crashReport: String) {
        try {
            val dir = publicCrashDir() ?: return
            if (!dir.exists()) dir.mkdirs()
            File(dir, fileName).writeText(crashReport)
            cleanupOldCrashes(dir)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write public crash copy", e)
        }
    }

    private fun buildCrashReport(timestamp: Long, thread: Thread, stackTrace: String): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("=== CRASH REPORT ===")
            appendLine("Timestamp: ${dateFormat.format(Date(timestamp))}")
            appendLine("App: ${appContext.getString(R.string.app_name)}")
            appendLine("Version: ${getAppVersion()}")
            appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine()
            appendLine("=== STACK TRACE ===")
            appendLine(stackTrace)
        }
    }

    private fun getStackTraceString(throwable: Throwable): String {
        val stringWriter = StringWriter()
        val printWriter = PrintWriter(stringWriter)
        throwable.printStackTrace(printWriter)
        return stringWriter.toString()
    }

    private fun getAppVersion(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "Unknown"
    } catch (_: Exception) {
        "Unknown"
    }

    private fun cleanupOldCrashes(crashDir: File) {
        val crashFiles = crashDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (crashFiles.size > MAX_CRASH_FILES) {
            crashFiles.drop(MAX_CRASH_FILES).forEach { it.delete() }
        }
    }

    suspend fun getCrashLogs(): List<CrashLog> = withContext(Dispatchers.IO) {
        val crashDir = File(appContext.filesDir, CRASH_DIR)
        if (!crashDir.exists()) return@withContext emptyList()

        val crashFiles = crashDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()

        crashFiles.mapNotNull { file ->
            try {
                val content = file.readText()
                CrashLog(
                    fileName = file.name,
                    timestamp = file.lastModified(),
                    content = content,
                    preview = extractPreview(content)
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read crash file: ${file.name}", e)
                null
            }
        }
    }

    private fun extractPreview(content: String): String {
        val lines = content.lines()
        val stackTraceIndex = lines.indexOfFirst { it.contains("=== STACK TRACE ===") }
        if (stackTraceIndex != -1 && stackTraceIndex + 1 < lines.size) {
            val firstErrorLine = lines[stackTraceIndex + 1]
            return firstErrorLine.take(100) + if (firstErrorLine.length > 100) "..." else ""
        }
        return ""
    }

    suspend fun deleteCrashLog(fileName: String) = withContext(Dispatchers.IO) {
        val file = File(File(appContext.filesDir, CRASH_DIR), fileName)
        if (file.exists()) file.delete()
        publicCrashDir()?.let { File(it, fileName).delete() }
        CrashReporting.pending(appContext).discard(fileName)
    }

    suspend fun clearAllCrashLogs() = withContext(Dispatchers.IO) {
        File(appContext.filesDir, CRASH_DIR).listFiles()?.forEach { it.delete() }
        publicCrashDir()?.listFiles()?.forEach { it.delete() }
        CrashReporting.pending(appContext).discard()
    }
}
