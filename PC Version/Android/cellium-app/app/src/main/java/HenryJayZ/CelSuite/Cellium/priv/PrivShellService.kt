package HenryJayZ.CelSuite.Cellium.priv

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Runs inside the Shizuku UserService process (root/adb identity). */
class PrivShellService : Service() {

    private val stub = object : IPrivShell.Stub() {
        override fun run(cmd: String): String {
            return try {
                val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
                val out = p.inputStream.bufferedReader().readText()
                val err = p.errorStream.bufferedReader().readText()
                p.waitFor()
                (out + err).take(4000)
            } catch (e: Exception) {
                "ERR: ${e.message}"
            }
        }

        override fun uid(): Int = android.os.Process.myUid()
    }

    override fun onBind(intent: Intent?): IBinder = stub
}
