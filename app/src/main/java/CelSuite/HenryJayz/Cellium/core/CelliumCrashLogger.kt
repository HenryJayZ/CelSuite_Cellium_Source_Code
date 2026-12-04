package CelSuite.HenryJayz.Cellium.core

import android.content.Context
import android.os.Build
import CelSuite.HenryJayz.Cellium.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Persistent internal runtime & crash logger stored strictly in app-private storage
 * (`filesDir/logs/cellium_runtime.log` and `filesDir/logs/last_crash.log`).
 *
 * Captures both uncaught crashes (with full stack trace + device metadata) and live
 * `DevLogBuffer` events so users can inspect or copy logs straight from Settings -> System & About.
 */
object CelliumCrashLogger {
    private const val LOG_DIR_NAME = "logs"
    private const val RUNTIME_LOG_FILE = "cellium_runtime.log"
    private const val CRASH_LOG_FILE = "last_crash.log"
    private const val MAX_RUNTIME_BYTES = 512L * 1024L

    private val installed = AtomicBoolean(false)
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "CelliumLogWriter").apply { isDaemon = true }
    }
    private val fullDateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var logDir: File? = null

    fun install(context: Context) {
        val dir = File(context.applicationContext.filesDir, LOG_DIR_NAME).apply { mkdirs() }
        logDir = dir
        if (!installed.compareAndSet(false, true)) return

        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                writeCrashSync(dir, thread, throwable)
            }
            prevHandler?.uncaughtException(thread, throwable)
        }

        appendLine(
            timestamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()),
            level = "INFO",
            tag = "CrashLogger",
            message = "Initialized Cel.Cellium ${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE} / SDK ${Build.VERSION.SDK_INT})",
        )
    }

    fun appendLine(timestamp: String, level: String, tag: String, message: String) {
        val dir = logDir ?: return
        val cleanMsg = message.replace('\n', ' ').take(600)
        val line = "$timestamp [$level/$tag] $cleanMsg\n"
        ioExecutor.execute {
            runCatching {
                val f = File(dir, RUNTIME_LOG_FILE)
                if (f.exists() && f.length() > MAX_RUNTIME_BYTES) {
                    val tail = runCatching {
                        val all = f.readText()
                        all.takeLast((MAX_RUNTIME_BYTES / 2L).toInt())
                    }.getOrDefault("")
                    f.writeText("... [log rotated] ...\n$tail")
                }
                f.appendText(line)
            }
        }
    }

    private fun writeCrashSync(dir: File, thread: Thread, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val header = buildString {
            append("=== CEL.CELLIUM CRASH REPORT ===\n")
            append("Time: ").append(fullDateFmt.format(Date())).append('\n')
            append("Version: ").append(BuildConfig.VERSION_NAME).append(" (code ").append(BuildConfig.VERSION_CODE).append(")\n")
            append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
            append("Thread: ").append(thread.name).append(" (id=").append(thread.id).append(")\n")
            append("Exception: ").append(throwable.javaClass.name).append(": ").append(throwable.message).append('\n')
            append("--- Stack Trace ---\n")
            append(sw.toString())
            append("\n--- Recent Runtime Tail ---\n")
            DevLogBuffer.entries.value.takeLast(35).forEach { e ->
                append(e.timestamp).append(" [").append(e.level).append('/').append(e.tag).append("] ").append(e.message).append('\n')
            }
            append("=== END CRASH REPORT ===\n")
        }
        File(dir, CRASH_LOG_FILE).writeText(header)
        File(dir, RUNTIME_LOG_FILE).appendText("\n$header\n")
    }

    fun hasCrashLog(context: Context): Boolean {
        val dir = logDir ?: File(context.applicationContext.filesDir, LOG_DIR_NAME)
        val f = File(dir, CRASH_LOG_FILE)
        return f.exists() && f.length() > 0L
    }

    fun readLastCrash(context: Context): String {
        val dir = logDir ?: File(context.applicationContext.filesDir, LOG_DIR_NAME)
        val f = File(dir, CRASH_LOG_FILE)
        return if (f.exists()) runCatching { f.readText() }.getOrDefault("") else ""
    }

    fun readCombinedLogs(context: Context, maxChars: Int = 24_000): String {
        val dir = logDir ?: File(context.applicationContext.filesDir, LOG_DIR_NAME)
        val crash = readLastCrash(context).trim()
        val runtimeFile = File(dir, RUNTIME_LOG_FILE)
        val runtime = if (runtimeFile.exists()) {
            runCatching { runtimeFile.readText().takeLast(maxChars) }.getOrDefault("")
        } else {
            DevLogBuffer.entries.value.joinToString("\n") { "${it.timestamp} [${it.level}/${it.tag}] ${it.message}" }
        }
        return buildString {
            append("Cel.Cellium ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
            if (crash.isNotBlank()) {
                append("\n").append(crash).append("\n")
            }
            if (runtime.isNotBlank()) {
                append("\n--- Runtime Log ---\n").append(runtime.trim())
            } else {
                append("\n(No runtime log entries recorded yet.)")
            }
        }
    }

    fun clearAllLogs(context: Context) {
        val dir = logDir ?: File(context.applicationContext.filesDir, LOG_DIR_NAME)
        DevLogBuffer.clear()
        ioExecutor.execute {
            runCatching { File(dir, CRASH_LOG_FILE).delete() }
            runCatching { File(dir, RUNTIME_LOG_FILE).delete() }
        }
    }
}
