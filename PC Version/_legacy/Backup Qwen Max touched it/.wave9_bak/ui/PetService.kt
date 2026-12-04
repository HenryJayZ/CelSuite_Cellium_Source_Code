package HenryJayZ.CelSuite.Cellium.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView

class PetService : Service() {

    private var wm: WindowManager? = null
    private var rootView: LinearLayout? = null
    private var avatarCanvas: AvatarCanvas? = null

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundChannel()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val style = prefs.getString("companion_gender", "Female") ?: "Female"

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.TRANSPARENT)
        }

        val speechCard = TextView(this).apply {
            text = "Cel ($style): Hiii bestie~ Tap my face for headpats 💜"
            setTextColor(Color.parseColor("#F8F4FF"))
            textSize = 11.5f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            width = dp(245)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE120C24"))
                cornerRadius = dp(13).toFloat()
                setStroke(dp(1), Color.parseColor("#A855F7"))
            }
        }
        container.addView(speechCard, LinearLayout.LayoutParams(dp(245), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(4)
        })

        val canvas = AvatarCanvas(this).apply {
            userZoom = 1.58f
            showNebula = false
            setStyleAndExpression(style, "Happy")
            onAvatarTapped = {
                setMood("love")
                speechCard.visibility = View.VISIBLE
                speechCard.text = "Cel: *purrs happily* Hehe that tickles 💕"
            }
        }
        avatarCanvas = canvas
        container.addView(canvas, LinearLayout.LayoutParams(dp(220), dp(155)))

        val stPill = TextView(this).apply {
            text = "🟢 Wake-Word Ready ('Okay Cel')"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 10.5f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60E0A1C"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#10B981"))
            }
        }
        container.addView(stPill, LinearLayout.LayoutParams(dp(220), dp(24)).apply {
            bottomMargin = dp(4)
        })

        val helpBox = TextView(this).apply {
            text = ""
            visibility = View.GONE
            setTextColor(Color.parseColor("#F3E8FF"))
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2100A20"))
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), Color.parseColor("#C084FC"))
            }
        }
        container.addView(helpBox, LinearLayout.LayoutParams(dp(240), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(4)
        })

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EB120E22"))
                cornerRadius = dp(17).toFloat()
                setStroke(dp(1), Color.parseColor("#80A855F7"))
            }
        }

        fun addDockAction(glyph: String, helpDesc: String, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = glyph
                setTextColor(Color.parseColor("#E9D5FF"))
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    helpBox.visibility = View.VISIBLE
                    helpBox.text = helpDesc
                    helpBox.postDelayed({ helpBox.visibility = View.GONE }, 2400L)
                    onClick()
                }
                setOnLongClickListener {
                    helpBox.visibility = View.VISIBLE
                    helpBox.text = helpDesc
                    true
                }
            }
            dock.addView(tv)
        }

        addDockAction("🎙", "Voice Call • Open Full Live Mode") {
            val i = Intent(this, LiveCallActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            startActivity(i)
        }
        addDockAction("♡", "Headpat • Give Cel affection") {
            canvas.setMood("love")
            speechCard.visibility = View.VISIBLE
            speechCard.text = "Cel: Nyaa~ Bestie headpats 💖"
        }
        addDockAction("💬", "Speech Card • Show/Hide bubble") {
            speechCard.visibility = if (speechCard.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        addDockAction("✦", "Mood • Cycle Cel expression") {
            val moods = listOf("happy", "excited", "playful", "sassy", "love", "thinking")
            canvas.setMood(moods.random())
        }
        addDockAction("✕", "Sleep • Dismiss floating companion") {
            stopSelf()
        }

        container.addView(dock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)))

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(24)
            y = dp(120)
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        val dragListener = View.OnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (ev.rawX - touchX).toInt()
                    lp.y = startY + (ev.rawY - touchY).toInt()
                    wm?.updateViewLayout(container, lp)
                    true
                }
                else -> false
            }
        }
        stPill.setOnTouchListener(dragListener)
        speechCard.setOnTouchListener(dragListener)

        rootView = container
        wm?.addView(container, lp)
    }

    private fun startForegroundChannel() {
        val chId = "cellium_pet_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(chId, "Cellium Companion", NotificationManager.IMPORTANCE_LOW)
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(ch)
            val notif = Notification.Builder(this, chId)
                .setContentTitle("Cel Desktop Companion")
                .setContentText("Floating avatar & wake-word active")
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .build()
            startForeground(404, notif)
        }
    }

    override fun onDestroy() {
        rootView?.let {
            try {
                wm?.removeView(it)
            } catch (_: Exception) {
            }
        }
        rootView = null
        super.onDestroy()
    }
}
