package HenryJayZ.CelSuite.Cellium.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class PermissionActivity : AppCompatActivity() {

    private lateinit var rowsContainer: LinearLayout
    private lateinit var shizukuConsoleTv: TextView

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun glassCard(bgHex: String = "#DF140D28", strokeHex: String = "#77A855F7", radiusDp: Int = 16): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun pillButton(label: String, primary: Boolean = false, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (primary) intArrayOf(Color.parseColor("#A855F7"), Color.parseColor("#7C3AED"))
                else intArrayOf(Color.parseColor("#38A855F7"), Color.parseColor("#247C3AED"))
            ).apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor(if (primary) "#E879F9" else "#66C084FC"))
            }
            setOnClickListener { onClick() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val wallRoot = WallpaperFrameLayout(this).apply { reloadFromPrefs() }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(pillButton("← Back", primary = true) { finish() })
        hdr.addView(TextView(this).apply {
            text = "  🛡️ Permissions, Shizuku & Wake-Word"
            setTextColor(Color.WHITE)
            textSize = 15.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        root.addView(hdr)

        val scroll = ScrollView(this).apply { setPadding(0, dp(12), 0, 0) }
        val contentCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rowsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentCol.addView(rowsContainer)

        shizukuConsoleTv = TextView(this).apply {
            text = "Shizuku & Wake-Word Status: Ready"
            setTextColor(Color.parseColor("#A7F3D0"))
            typeface = Typeface.MONOSPACE
            textSize = 12f
            background = glassCard("#E6090514", "#66A855F7", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        contentCol.addView(shizukuConsoleTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        scroll.addView(contentCol)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        wallRoot.addView(root)
        setContentView(wallRoot)
    }

    override fun onResume() {
        super.onResume()
        rebuildCapabilityRows()
    }

    private fun checkWakeWordAsset(): String {
        return try {
            val afd = assets.open("models/oh_kay_sell.tflite").use { it.available() }
            "Bundled (${afd / 1024} KB) • Ready for 'Okay Cel'"
        } catch (_: Exception) {
            "Fallback VAD Active"
        }
    }

    private fun rebuildCapabilityRows() {
        rowsContainer.removeAllViews()
        val micOk = ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val camOk = ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val notifOk = if (Build.VERSION.SDK_INT >= 33) {
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val overlayOk = Settings.canDrawOverlays(this)
        val shizukuStatus = NativeBridge.shizukuSummary()

        val items = listOf(
            Triple("🎙️ Microphone & Voice VAD", if (micOk) "Granted • Ready for Live Call" else "Tap to grant microphone access", {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            }),
            Triple("🔊 Wake-Word (oh_kay_sell.tflite)", checkWakeWordAsset(), {
                GlassMorphToast.show(this, "oh_kay_sell.tflite packaged in assets/models/ ✨")
            }),
            Triple("🔔 Companion Notifications", if (notifOk) "Granted • Active" else "Tap to allow background alerts", {
                if (Build.VERSION.SDK_INT >= 33) {
                    ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
                }
            }),
            Triple("📸 Camera & Vision Snapshots", if (camOk) "Granted • Vision Ready" else "Tap to allow camera attachments", {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 103)
            }),
            Triple("🐾 Floating Pet Overlay", if (overlayOk) "Granted • Can float over apps" else "Grant Display Over Other Apps", {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }),
            Triple("🤖 Default Digital Assistant", "Set Cellium as system voice assistant", {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            }),
            Triple("⚡ Shizuku Privileged ADB Shell", shizukuStatus, {
                NativeBridge.requestShizukuPermission()
                val (probeOut, probeRc) = NativeBridge.runCommand("id")
                shizukuConsoleTv.text = "Shizuku Status: ${NativeBridge.shizukuSummary()}\nid (rc=$probeRc) -> $probeOut"
            })
        )

        for ((title, subtitle, action) in items) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glassCard()
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 13.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            })
            textCol.addView(TextView(this).apply {
                text = subtitle
                setTextColor(Color.parseColor("#D8B4FE"))
                textSize = 11.5f
            })
            card.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(pillButton("Configure", primary = true) { action() })

            rowsContainer.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            })
        }

        shizukuConsoleTv.text = "⚡ Shizuku Bridge: $shizukuStatus\n🎙️ Wake-Word Model: ${checkWakeWordAsset()}"
    }
}
