package HenryJayZ.CelSuite.Cellium.priv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

/**
 * Fork-proof Shizuku access.
 *
 * The connection itself never names the manager: the Shizuku server delivers
 * the binder to OUR provider (`<our-id>.shizuku`), whatever package the
 * manager was installed under. Only the "open the manager app" button needs
 * discovery - done by scanning launchable packages instead of hardcoding
 * `moe.shizuku.privileged.api`, which is exactly what breaks forks.
 */
object ShizukuHelper {

    private var stub: IPrivShell? = null
    private var binding = false
    private var boundArgs: Shizuku.UserServiceArgs? = null
    private val pending = mutableListOf<Pair<String, (String) -> Unit>>()
    private val main = Handler(Looper.getMainLooper())

    // ── liveness ────────────────────────────────────────────────────
    fun isAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Exception) {
        false
    }

    fun serverVersion(): Int = try {
        if (isAlive()) Shizuku.getVersion() else -1
    } catch (_: Exception) {
        -1
    }

    fun statusText(): String {
        if (Shizuku.isPreV11()) return "Shizuku too old (pre-v11)"
        if (!isAlive()) return "Not running - start Shizuku first"
        return when (checkSelf()) {
            PackageManager.PERMISSION_GRANTED -> "Connected (v${serverVersion()})"
            else -> "Binder alive - permission needed"
        }
    }

    private fun checkSelf(): Int = try {
        Shizuku.checkSelfPermission()
    } catch (_: Exception) {
        PackageManager.PERMISSION_DENIED
    }

    fun hasPermission(): Boolean = checkSelf() == PackageManager.PERMISSION_GRANTED

    fun needsRationale(): Boolean = try {
        Shizuku.shouldShowRequestPermissionRationale()
    } catch (_: Exception) {
        false
    }

    // ── permission (v11 runtime style) ──────────────────────────────
    private val resultCbs = mutableMapOf<Int, (Boolean) -> Unit>()

    fun requestPermission(code: Int, cb: (Boolean) -> Unit) {
        resultCbs[code] = cb
        try {
            if (Shizuku.isPreV11()) {
                dispatch(code, false)
                return
            }
            if (checkSelf() == PackageManager.PERMISSION_GRANTED) {
                dispatch(code, true)
                return
            }
            Shizuku.requestPermission(code)
        } catch (_: Exception) {
            dispatch(code, false)
        }
    }

    fun dispatch(requestCode: Int, granted: Boolean) {
        resultCbs.remove(requestCode)?.let { cb ->
            main.post { cb(granted) }
        }
    }

    // ── manager discovery (the fork fix) ────────────────────────────
    private val knownIds = listOf(
        "moe.shizuku.privileged.api",
        "moe.shizuku.privileged.api.debug",
        "rikka.shizuku",
    )

    /** Launch intent for the manager, whatever package ID the fork uses. */
    fun findManagerLaunch(ctx: Context): Intent? {
        val pm = ctx.packageManager
        for (id in knownIds) {
            try {
                pm.getLaunchIntentForPackage(id)?.let { return it }
            } catch (_: Exception) {
            }
        }
        // Forks rename the package: any launchable app with "shizuku" in the ID.
        try {
            val probe = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val all = if (android.os.Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            for (app in all) {
                if (app.packageName == ctx.packageName) continue
                if (!app.packageName.contains("shizuku", ignoreCase = true)) continue
                try {
                    pm.getLaunchIntentForPackage(app.packageName)?.let { return it }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    // ── privileged shell (UserService - newProcess is removed in API 14) ──
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            stub = IPrivShell.Stub.asInterface(service)
            binding = false
            val queued: List<Pair<String, (String) -> Unit>>
            synchronized(pending) {
                queued = pending.toList()
                pending.clear()
            }
            for ((cmd, cb) in queued) runWithStub(cmd, cb)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            stub = null
        }

        override fun onBindingDied(name: ComponentName?) {
            stub = null
            binding = false
        }
    }

    private fun runWithStub(cmd: String, cb: (String) -> Unit) {
        val s = stub
        if (s == null) {
            main.post { cb("ERR: Shizuku not connected") }
            return
        }
        Thread({
            val out = try {
                s.run(cmd)
            } catch (e: Exception) {
                "ERR: ${e.message}"
            }
            main.post { cb(out) }
        }, "cellium-priv").start()
    }

    private fun ensureBound(ctx: Context): Boolean {
        if (stub != null || binding) return stub != null
        if (!isAlive()) return false
        return try {
            val cn = ComponentName(ctx.packageName, PrivShellService::class.java.name)
            val args = Shizuku.UserServiceArgs(cn)
                .daemon(false)
                .processNameSuffix("cellium_priv")
                .version(1)
            boundArgs = args
            binding = true
            Shizuku.bindUserService(args, conn)
            true
        } catch (_: Exception) {
            binding = false
            false
        }
    }

    /** Run a shell command as root/adb. Callback on the main thread. */
    fun runPriv(ctx: Context, cmd: String, cb: (String) -> Unit) {
        if (stub != null) {
            runWithStub(cmd, cb)
            return
        }
        synchronized(pending) { pending.add(cmd to cb) }
        if (!ensureBound(ctx)) {
            synchronized(pending) { pending.clear() }
            main.post { cb("ERR: Shizuku not connected") }
        }
    }

    fun unbind() {
        stub = null
        binding = false
        val args = boundArgs
        boundArgs = null
        if (args == null) return
        try {
            Shizuku.unbindUserService(args, conn, false)
        } catch (_: Exception) {
        }
    }

    @Suppress("unused")
    fun providerNote(): String = ShizukuProvider::class.java.name
}
