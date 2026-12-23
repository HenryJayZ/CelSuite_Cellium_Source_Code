package CelSuite.HenryJayz.Cellium.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.IBinder
import android.os.Process
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File
import java.util.Random
import java.util.concurrent.TimeUnit

enum class ShizukuStatus {
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    BINDING,
    CONNECTED_SHELL,
    CONNECTED_ROOT,
}

class ShizukuBridge(private val context: Context) {
    private val appContext = context.applicationContext

    private val _status = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val _antiKillApplied = MutableStateFlow(false)
    val antiKillApplied: StateFlow<Boolean> = _antiKillApplied.asStateFlow()

    private val _lastReport = MutableStateFlow("Shizuku standby")
    val lastReport: StateFlow<String> = _lastReport.asStateFlow()

    @Volatile
    private var shellService: IShizukuShellService? = null

    /** Full-resolution display size of the most recent screencap (for coordinate mapping). */
    @Volatile var lastCaptureFullWidth: Int = 0
        private set
    @Volatile var lastCaptureFullHeight: Int = 0
        private set

    private val userServiceArgs by lazy {
        val isDebug = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        Shizuku.UserServiceArgs(ComponentName(appContext, ShizukuShellService::class.java))
            .daemon(false)
            .processNameSuffix("cel_shizuku")
            .tag("cel_cellium_shell_v1")
            .debuggable(isDebug)
            .version(1)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val stub = IShizukuShellService.Stub.asInterface(service)
            shellService = stub
            val uid = runCatching { stub.serverUid }.getOrDefault(2000)
            _status.value = if (uid == 0) ShizukuStatus.CONNECTED_ROOT else ShizukuStatus.CONNECTED_SHELL
            _lastReport.value = if (uid == 0) "Connected (Root UID 0)" else "Connected (ADB Shell UID $uid)"
            DevLogBuffer.add("INFO", "Shizuku", "UserService bound: ${_lastReport.value}")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            _antiKillApplied.value = false
            refreshStatus()
            DevLogBuffer.add("WARN", "Shizuku", "UserService disconnected.")
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        if (hasPermission()) bindService()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shellService = null
        _antiKillApplied.value = false
        _status.value = ShizukuStatus.NOT_RUNNING
        _lastReport.value = "Shizuku binder disconnected"
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_CODE_SHIZUKU) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                DevLogBuffer.add("INFO", "Shizuku", "Permission granted by user.")
                bindService()
            } else {
                _status.value = ShizukuStatus.PERMISSION_REQUIRED
                _lastReport.value = "Shizuku permission denied"
            }
        }
    }

    fun registerListeners() {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        refreshStatus()
        if (isBinderAlive() && hasPermission() && shellService == null) {
            bindService()
        }
    }

    fun unregisterListeners() {
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        }
    }

    fun isBinderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        if (!isBinderAlive()) return false
        if (Shizuku.isPreV11()) return false
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun refreshStatus() {
        if (!isBinderAlive()) {
            _status.value = ShizukuStatus.NOT_RUNNING
            _lastReport.value = "Shizuku app not running"
            return
        }
        if (!hasPermission()) {
            _status.value = ShizukuStatus.PERMISSION_REQUIRED
            _lastReport.value = "Tap to grant Shizuku access"
            return
        }
        if (shellService != null) {
            val uid = runCatching { shellService?.serverUid ?: 2000 }.getOrDefault(2000)
            _status.value = if (uid == 0) ShizukuStatus.CONNECTED_ROOT else ShizukuStatus.CONNECTED_SHELL
        } else {
            _status.value = ShizukuStatus.BINDING
            bindService()
        }
    }

    fun requestPermission() {
        if (!isBinderAlive()) {
            _status.value = ShizukuStatus.NOT_RUNNING
            _lastReport.value = "Start Shizuku service first"
            return
        }
        if (hasPermission()) {
            bindService()
            return
        }
        runCatching {
            Shizuku.requestPermission(REQ_CODE_SHIZUKU)
        }.onFailure { err ->
            _lastReport.value = err.localizedMessage ?: "Could not request Shizuku permission"
            DevLogBuffer.add("ERROR", "Shizuku", _lastReport.value)
        }
    }

    fun bindService() {
        if (!isBinderAlive() || !hasPermission()) {
            refreshStatus()
            return
        }
        if (shellService != null) return
        _status.value = ShizukuStatus.BINDING
        runCatching {
            Shizuku.bindUserService(userServiceArgs, connection)
        }.onFailure { err ->
            _lastReport.value = "Bind failed: ${err.localizedMessage}"
            DevLogBuffer.add("ERROR", "Shizuku", _lastReport.value)
        }
    }

    suspend fun runCommand(command: String, timeoutSec: Int = 20): Result<String> = withContext(Dispatchers.IO) {
        val svc = shellService
        if (svc == null) {
            if (isBinderAlive() && hasPermission()) {
                bindService()
            }
            return@withContext Result.failure(
                IllegalStateException("Shizuku UserService is not connected. Open Settings → Shizuku to authorize.")
            )
        }
        runCatching {
            DevLogBuffer.add("INFO", "ShizukuShell", "$ $command")
            val out = svc.execCommand(command, timeoutSec)
            out
        }.onFailure { err ->
            DevLogBuffer.add("ERROR", "ShizukuShell", err.localizedMessage ?: "Command failed")
        }
    }

    fun isConnected(): Boolean = shellService != null

    /**
     * Captures the current Android display silently via Shizuku `screencap -p` (zero MediaProjection
     * consent dialog!), decodes to a downscaled Bitmap, and deletes the temporary PNG immediately.
     */
    suspend fun captureScreenBitmap(maxDim: Int = 1080): Bitmap? = withContext(Dispatchers.IO) {
        if (shellService == null) {
            if (isBinderAlive() && hasPermission()) bindService()
            return@withContext null
        }
        val dir = appContext.externalCacheDir ?: appContext.cacheDir
        val outFile = File(dir, "cel_shizuku_cap_${System.currentTimeMillis()}.png")
        try {
            val res = runCommand("screencap -p \"${outFile.absolutePath}\"", timeoutSec = 8)
            if (res.isFailure || !outFile.exists() || outFile.length() < 128L) {
                return@withContext null
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(outFile.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return@withContext null
            lastCaptureFullWidth = w
            lastCaptureFullHeight = h
            var sample = 1
            while (maxOf(w / sample, h / sample) > maxDim * 2) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeFile(outFile.absolutePath, decodeOpts) ?: return@withContext null
            val longest = maxOf(decoded.width, decoded.height)
            if (longest <= maxDim) {
                decoded
            } else {
                val scale = maxDim.toFloat() / longest.toFloat()
                val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                if (scaled !== decoded) decoded.recycle()
                scaled
            }
        } catch (e: Exception) {
            DevLogBuffer.add("WARN", "ShizukuScreen", "Shizuku screencap failed: ${e.localizedMessage}")
            null
        } finally {
            runCatching { outFile.delete() }
        }
    }

    /**
     * Executes a finger-like screen tap at real display pixel coordinates via Shizuku.
     *
     * `input tap` injects a zero-duration down+up pair that apps can (and do) spot
     * as a bot click. A tiny same-point-ish `input touchscreen swipe` gives the
     * gesture a real press duration (55-115 ms), a 0-2 px micro-slip, a random
     * sub-pixel variance and the TOUCHSCREEN source tool type, so targets treat
     * it like a quick finger tap. Falls back to `input tap` only if swipe fails.
     */
    suspend fun tapScreen(x: Int, y: Int, displayW: Int = 0, displayH: Int = 0): Result<String> {
        val realW = if (displayW > 0) displayW else lastCaptureFullWidth
        val realH = if (displayH > 0) displayH else lastCaptureFullHeight
        val maxX = if (realW > 0) realW - 1 else 8191
        val maxY = if (realH > 0) realH - 1 else 8191
        val cx = x.coerceIn(0, maxX.coerceAtLeast(0))
        val cy = y.coerceIn(0, maxY.coerceAtLeast(0))
        val rnd = Random()
        // Micro-slip: 0..2 px in a random direction - a real finger never lands
        // on the exact same mathematical pixel down and up.
        val dx = rnd.nextInt(-2, 3)
        val dy = rnd.nextInt(-2, 3)
        val ex = (cx + dx).coerceIn(0, maxX.coerceAtLeast(0))
        val ey = (cy + dy).coerceIn(0, maxY.coerceAtLeast(0))
        val pressMs = 55 + rnd.nextInt(60)
        val gesture = runCommand(
            "input touchscreen swipe $cx $cy $ex $ey $pressMs",
            timeoutSec = 8,
        )
        if (gesture.isSuccess) return gesture
        return runCommand("input touchscreen tap $cx $cy", timeoutSec = 6)
            .let { if (it.isSuccess) it else runCommand("input tap $cx $cy", timeoutSec = 6) }
    }

    /** Executes a privileged finger-like swipe gesture via Shizuku (slight curved path variation). */
    suspend fun swipeScreen(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 260): Result<String> {
        val rnd = Random()
        val dur = (durationMs.coerceIn(120, 2000) + rnd.nextInt(-18, 19)).coerceIn(100, 2000)
        val midX = ((x1 + x2) / 2) + rnd.nextInt(-4, 5)
        val midY = ((y1 + y2) / 2) + rnd.nextInt(-4, 5)
        val curved = runCommand(
            "input touchscreen swipe $x1 $y1 $midX $midY $((dur / 2).coerceAtLeast(40)) && " +
                "input touchscreen swipe $midX $midY $x2 $y2 $((dur / 2).coerceAtLeast(40))",
            timeoutSec = 10,
        )
        if (curved.isSuccess) return curved
        return runCommand("input touchscreen swipe $x1 $y1 $x2 $y2 $dur", timeoutSec = 8)
    }

    /** Sends an Android keyevent (e.g., KEYCODE_HOME=3, KEYCODE_BACK=4) via Shizuku. */
    suspend fun pressKeyEvent(keyCode: Int): Result<String> {
        return runCommand("input keyevent $keyCode", timeoutSec = 6)
    }

    /**
     * Runs standard unprivileged Android shell commands (`ls`, `cat`, `mkdir`, `cp`, `grep`, `find`,
     * `sh`, `df`, `uname`, etc.) directly inside [workDir] WITHOUT requiring Shizuku!
     */
    suspend fun runLocalShellCommand(
        command: String,
        workDir: File,
        timeoutSec: Int = 20,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            workDir.mkdirs()
            DevLogBuffer.add("INFO", "LocalShell", "$ $command")
            val proc = ProcessBuilder("sh", "-c", command)
                .directory(workDir)
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(timeoutSec.toLong().coerceIn(3L, 60L), TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                throw IllegalStateException("Command timed out after ${timeoutSec}s")
            }
            val output = proc.inputStream.bufferedReader().use { it.readText() }
            val exitCode = proc.exitValue()
            val header = if (exitCode == 0) "" else "[exit $exitCode]\n"
            (header + output).trim().ifBlank { "(exit $exitCode, no output)" }.take(12_000)
        }.onFailure { err ->
            DevLogBuffer.add("ERROR", "LocalShell", err.localizedMessage ?: "Local shell failed")
        }
    }

    /**
     * Instructs Android (via Shizuku privileged shell) to keep Cel.Cellium alive under heavy
     * on-device LLM memory load (>1.5GB RAM): Doze whitelist, background ops, active standby bucket,
     * phantom process killer disable, and best-effort oom_score_adj adjustment.
     */
    suspend fun applyAntiKillProtection(reason: String = ">1.5GB RAM guard"): Result<String> {
        val pkg = appContext.packageName
        val pid = Process.myPid()
        val script = buildString {
            append("cmd deviceidle whitelist +$pkg 2>&1; ")
            append("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow 2>&1; ")
            append("cmd appops set $pkg RUN_IN_BACKGROUND allow 2>&1; ")
            append("cmd activity set-standby-bucket $pkg active 2>&1; ")
            append("device_config set_sync_disabled_for_tests persistent 2>/dev/null; ")
            append("device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null; ")
            append("if [ -w /proc/$pid/oom_score_adj ]; then echo -900 > /proc/$pid/oom_score_adj && echo 'oom_score_adj=-900'; else echo 'oom_score_adj=shell_protected'; fi")
        }
        val res = runCommand(script, timeoutSec = 12)
        res.onSuccess { out ->
            _antiKillApplied.value = true
            _lastReport.value = "Anti-Kill Active ($reason)"
            DevLogBuffer.add("INFO", "RAMGuard", "Shizuku keep-alive applied [$reason]: ${out.take(180)}")
        }.onFailure { err ->
            DevLogBuffer.add("WARN", "RAMGuard", "Shizuku keep-alive unavailable: ${err.localizedMessage}")
        }
        return res
    }

    /**
     * Aggressively frees unused device RAM via Shizuku privileged shell without touching Cel.Cellium:
     * kills cached background processes, trims app caches, and sends RUNNING_CRITICAL trim signals
     * to other background apps to maximize contiguous memory for 4GB RAM devices.
     */
    suspend fun freeSystemRam(): Result<String> {
        val pkg = appContext.packageName
        val script = buildString {
            append("am kill-all 2>&1; ")
            append("pm trim-caches 999999999999 2>/dev/null; ")
            append("for p in \$(pm list packages -3 | cut -d: -f2); do ")
            append("if [ \"\$p\" != \"$pkg\" ] && [ \"\$p\" != \"moe.shizuku.privileged.api\" ]; then ")
            append("cmd activity send-trim-memory \"\$p\" COMPLETE 2>/dev/null; ")
            append("fi; done; ")
            append("cat /proc/meminfo | head -n 3")
        }
        val res = runCommand(script, timeoutSec = 15)
        res.onSuccess { out ->
            DevLogBuffer.add("INFO", "RAMGuard", "Shizuku Free RAM completed: ${out.take(180)}")
        }.onFailure { err ->
            DevLogBuffer.add("WARN", "RAMGuard", "Shizuku Free RAM skipped: ${err.localizedMessage}")
        }
        return res
    }

    fun release() {
        unregisterListeners()
        runCatching {
            if (shellService != null) {
                Shizuku.unbindUserService(userServiceArgs, connection, true)
            }
        }
        shellService = null
    }

    companion object {
        private const val REQ_CODE_SHIZUKU = 9401
    }
}


/**
 * True for commands that only work from Android's shell/root UID (`input`,
 * `cmd`, `pm`, `am`, `settings`, `screencap`, …). Running these in the app's own
 * UID throws SecurityException (e.g. INJECT_EVENTS for `input tap`), so they
 * must go through Shizuku instead of the local shell.
 */
fun needsPrivilegedShell(command: String): Boolean {
    val privileged = setOf(
        "input", "cmd", "am", "pm", "settings", "screencap", "screenrecord",
        "uiautomator", "dumpsys", "svc", "wm", "appops", "deviceidle", "monkey",
    )
    return Regex("(^|[;&|]\\s*)(" + privileged.joinToString("|") + ")\\b")
        .containsMatchIn(command.trim())
}
