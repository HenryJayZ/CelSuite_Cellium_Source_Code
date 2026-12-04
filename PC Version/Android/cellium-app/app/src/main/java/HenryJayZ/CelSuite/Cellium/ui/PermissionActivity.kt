package HenryJayZ.CelSuite.Cellium.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import HenryJayZ.CelSuite.Cellium.R
import HenryJayZ.CelSuite.Cellium.priv.ShizukuHelper
import rikka.shizuku.Shizuku

/** Permissions console incl. the WORKING default-assistant + fork-proof Shizuku rows. */
class PermissionActivity : AppCompatActivity() {

    private lateinit var rows: LinearLayout
    private lateinit var shizukuStatus: TextView

    private val permListener =
        Shizuku.OnRequestPermissionResultListener { code, result ->
            ShizukuHelper.dispatch(code, result == PackageManager.PERMISSION_GRANTED)
            refresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(false)
        setContentView(R.layout.activity_perm)
        rows = findViewById(R.id.perm_rows)
        shizukuStatus = findViewById(R.id.shizuku_status)
        findViewById<Button>(R.id.perm_done).setOnClickListener { finish() }
        Shizuku.addRequestPermissionResultListener(permListener)
        refresh()
    }

    override fun onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(permListener)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        rows.removeAllViews()
        row("Microphone", "Voice chat + live calls",
            granted(Manifest.permission.RECORD_AUDIO)) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
        row("Notifications", "Reply alerts + companion",
            Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)) {
            if (Build.VERSION.SDK_INT >= 33) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
            }
        }
        row("Camera", "Photo chat attachments",
            granted(Manifest.permission.CAMERA)) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 3)
        }
        row("Photos", "Gallery attachments",
            Build.VERSION.SDK_INT < 33 || granted("android.permission.READ_MEDIA_IMAGES")) {
            if (Build.VERSION.SDK_INT >= 33) {
                ActivityCompat.requestPermissions(this, arrayOf("android.permission.READ_MEDIA_IMAGES"), 4)
            }
        }
        row("Floating pet", "Draw over other apps",
            Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
        }
        row("Default assistant", assistantState(), isAssistant()) {
            openAssistantSettings()
        }
        row("Shizuku privileged", ShizukuHelper.statusText(), ShizukuHelper.hasPermission()) {
            shizukuFlow()
        }
        shizukuStatus.text = "Shizuku: ${ShizukuHelper.statusText()}"
    }

    private fun granted(perm: String): Boolean =
        ActivityCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    private fun row(title: String, state: String, ok: Boolean, onTap: () -> Unit) {
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val t = TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.cel_text))
            textSize = 15f
        }
        val s = TextView(this).apply {
            text = state
            setTextColor(getColor(if (ok) R.color.cel_good else R.color.cel_warn))
            textSize = 12f
        }
        texts.addView(t)
        texts.addView(s)
        val b = celButton(this, if (ok) "Done" else "Fix").apply {
            isEnabled = !ok
            setOnClickListener { onTap() }
        }
        line.addView(texts)
        line.addView(b)
        line.setPadding(8, 16, 8, 16)
        rows.addView(line)
    }

    // ── default assistant (the row that never worked before) ──────────
    private fun isAssistant(): Boolean {
        // Best-effort read: the secure setting lists the active interactor.
        return try {
            val cur = Settings.Secure.getString(contentResolver, "voice_interaction_service")
            cur?.contains(packageName, ignoreCase = true) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun assistantState(): String =
        if (isAssistant()) "Cellium IS your assistant" else "Not set - tap Fix, pick Cellium"

    private fun openAssistantSettings() {
        // ACTION_VOICE_INPUT_SETTINGS is the direct route; some OEM skins only
        // have the top-level Default Apps page - fall back to that, then plain Settings.
        val fallbacks = listOf(
            Settings.ACTION_VOICE_INPUT_SETTINGS,
            Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
            Settings.ACTION_SETTINGS,
        )
        for (action in fallbacks) {
            try {
                startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
        toast("Open Settings → Apps → Default apps → Digital assistant manually")
    }

    // ── Shizuku ───────────────────────────────────────────────────────
    private fun shizukuFlow() {
        if (!ShizukuHelper.isAlive()) {
            val launch = ShizukuHelper.findManagerLaunch(this)
            if (launch != null) {
                try {
                    startActivity(launch)
                    toast("Start Shizuku in its app, then come back")
                } catch (_: Exception) {
                    toast("Could not open the Shizuku app")
                }
            } else {
                toast("Install Shizuku, start it via wireless ADB, then come back")
            }
            return
        }
        if (ShizukuHelper.hasPermission()) {
            // Demo privileged op: who are we to the system?
            ShizukuHelper.runPriv(this, "id") { out ->
                toast(out.trim().take(160).ifBlank { "Shell OK" })
                refresh()
            }
            return
        }
        if (ShizukuHelper.needsRationale()) {
            toast("Shizuku was denied - re-allow it inside the Shizuku app")
            return
        }
        ShizukuHelper.requestPermission(1001) { granted ->
            toast(if (granted) "Shizuku granted" else "Shizuku denied")
            refresh()
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
