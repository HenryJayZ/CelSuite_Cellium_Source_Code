package HenryJayZ.CelSuite.Cellium.ui

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import HenryJayZ.CelSuite.Cellium.data.KeyStore
import HenryJayZ.CelSuite.Cellium.sys.NotificationHelper

/** Floating desktop companion (pet mode): draggable avatar overlay. */
class PetService : Service() {

    private var wm: WindowManager? = null
    private var face: AvatarCanvas? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NotificationHelper.ID_COMPANION, fgNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow 'display over apps' for the pet", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        if (face == null) {
            val size = (160 * resources.displayMetrics.density).toInt()
            val v = AvatarCanvas(this)
            v.gender = KeyStore.getString(this, "gender", "Female").ifBlank { "Female" }
            v.setMood("idle")
            val type = if (Build.VERSION.SDK_INT >= 26) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.END }
            var dx = 0f
            var dy = 0f
            v.setOnTouchListener { _, ev ->
                when (ev.action) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        dx = params.x - ev.rawX
                        dy = params.y - ev.rawY
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        params.x = (ev.rawX + dx).toInt()
                        params.y = (ev.rawY + dy).toInt()
                        try {
                            wm?.updateViewLayout(v, params)
                        } catch (_: Exception) {
                        }
                    }
                    android.view.MotionEvent.ACTION_UP -> v.blinkNow()
                }
                // Touch ALSO reaches the canvas repel (return false).
                false
            }
            wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            try {
                wm?.addView(v, params)
                face = v
            } catch (e: Exception) {
                Toast.makeText(this, "Overlay failed: ${e.message}", Toast.LENGTH_LONG).show()
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun fgNotification(): Notification {
        NotificationHelper.ensureChannels(this)
        return NotificationCompat.Builder(this, NotificationHelper.CH_COMPANION)
            .setSmallIcon(android.R.drawable.presence_online)
            .setContentTitle("Cel is floating nearby")
            .setSilent(true)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        try {
            face?.let { wm?.removeView(it) }
        } catch (_: Exception) {
        }
        face = null
        super.onDestroy()
    }

    companion object {
        fun toggle(ctx: Context) {
            val running = Running.flag
            val i = Intent(ctx, PetService::class.java)
            try {
                if (running) {
                    ctx.stopService(i)
                } else {
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i)
                    else ctx.startService(i)
                }
                Running.flag = !running
            } catch (_: Exception) {
            }
        }
    }

    private object Running {
        var flag = false
    }
}
