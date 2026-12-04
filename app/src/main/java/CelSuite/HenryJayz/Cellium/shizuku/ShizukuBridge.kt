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
            var sample = 1
            while (maxOf(w / sample, h / sample) > maxDim) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(outFile.absolutePath, decodeOpts)
        } catch (e: Exception) {
            DevLogBuffer.add("WARN", "ShizukuScreen", "Shizuku screencap failed: ${e.localizedMessage}")
            null
        } finally {
            runCatching { outFile.delete() }
        }
    }

    /** Executes a privileged screen tap at pixel coordinates (x, y) via Shizuku. */
    suspend fun tapScreen(x: Int, y: Int): Result<String> {
        val sx = x.coerceIn(0, 8192)
        val sy = y.coerceIn(0, 8192)
        return runCommand("input tap $sx $sy", timeoutSec = 6)
    }

    /** Executes a privileged swipe gesture via Shizuku. */
    suspend fun swipeScreen(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 260): Result<String> {
        val d = durationMs.coerceIn(50, 2000)
        return runCommand("input swipe $x1 $y1 $x2 $y2 $d", timeoutSec = 8)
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
