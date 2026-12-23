package CelSuite.HenryJayz.Cellium.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ImageFormat
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import CelSuite.HenryJayz.Cellium.MainActivity
import CelSuite.HenryJayz.Cellium.R
import CelSuite.HenryJayz.Cellium.ai.ProviderPresets
import CelSuite.HenryJayz.Cellium.ai.UniversalLlmClient
import CelSuite.HenryJayz.Cellium.ai.WebToolsClient
import CelSuite.HenryJayz.Cellium.avatar.AvatarStudioLiveBus
import CelSuite.HenryJayz.Cellium.avatar.ExpressionDirector
import CelSuite.HenryJayz.Cellium.avatar.HELL_PIT_RELIEVED_EXPRESSIONS
import CelSuite.HenryJayz.Cellium.avatar.HELL_PIT_SCARED_EXPRESSIONS
import CelSuite.HenryJayz.Cellium.avatar.MoodDetector
import CelSuite.HenryJayz.Cellium.avatar.VoiceLineBank
import CelSuite.HenryJayz.Cellium.avatar.VoiceLineCategory
import CelSuite.HenryJayz.Cellium.core.CelliumSoundEngine
import CelSuite.HenryJayz.Cellium.core.CelliumSttEngine
import CelSuite.HenryJayz.Cellium.core.CelliumTtsEngine
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
import CelSuite.HenryJayz.Cellium.core.SttBeepSilencer
import CelSuite.HenryJayz.Cellium.core.VoiceTranscriptGate
import CelSuite.HenryJayz.Cellium.data.BuiltInPersonas
import CelSuite.HenryJayz.Cellium.data.CustomPersona
import CelSuite.HenryJayz.Cellium.data.local.CelliumDatabase
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.SessionEntity
import CelSuite.HenryJayz.Cellium.shizuku.ShizukuBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

private const val LEGACY_OVERLAY_CHANNEL_ID = "cellium_floating_cel"
private const val OVERLAY_CHANNEL_ID = "cellium_floating_cel_silent_v2"
private const val OVERLAY_NOTIF_ID = 4109

/**
 * Animated dark-red Hell Abyss dismissal zone at the bottom of the screen while dragging Floating Cel.
 */
private class HellAbyssDismissView(context: Context) : View(context) {
    private var hovering = false
    private val startMs = SystemClock.uptimeMillis()
    private var animRunning = false
    private val handler = Handler(Looper.getMainLooper())

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vortexPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val emberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val circleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val circleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!animRunning) return
            invalidate()
            handler.postDelayed(this, 33L)
        }
    }

    fun setHovering(isHovering: Boolean) {
        if (hovering != isHovering) {
            hovering = isHovering
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animRunning = true
        handler.post(tickRunnable)
    }

    override fun onDetachedFromWindow() {
        animRunning = false
        handler.removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 4f || h <= 4f) return

        val t = (SystemClock.uptimeMillis() - startMs) / 1000f
        val intensity = if (hovering) 1.0f else 0.72f
        val pulse = 0.5f + 0.5f * sin(t * if (hovering) 8.5f else 4.2f)

        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((125 * intensity).toInt(), 90, 8, 18),
                Color.argb((225 * intensity).toInt(), 42, 3, 10),
                Color.argb(245, 18, 2, 6),
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val cx = w * 0.5f
        val cy = h * 0.62f

        val glowRadius = min(w * 0.42f, h * (0.72f + 0.14f * pulse)) * if (hovering) 1.18f else 1f
        emberPaint.shader = RadialGradient(
            cx, cy, glowRadius,
            intArrayOf(
                Color.argb(if (hovering) 220 else 150, 220, 38, 38),
                Color.argb(if (hovering) 110 else 60, 127, 29, 29),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, glowRadius, emberPaint)
        emberPaint.shader = null

        for (i in 0..2) {
            val phase = (t * (if (hovering) 1.15f else 0.65f) + i * 0.33f) % 1f
            val r = h * (0.18f + phase * 0.46f)
            val a = ((1f - phase) * (if (hovering) 190f else 120f)).toInt().coerceIn(0, 220)
            vortexPaint.strokeWidth = if (hovering) 4f else 2.5f
            vortexPaint.color = Color.argb(a, 248, 60, 60)
            canvas.drawCircle(cx, cy, r, vortexPaint)
        }

        for (i in 0..13) {
            val seed = i * 1.73f
            val rise = (t * (0.45f + (i % 4) * 0.16f) + seed) % 1f
            val ex = cx + sin(seed * 3.1f + t * 2.2f) * (w * 0.34f)
            val ey = h - rise * h * 0.92f
            val ea = (sin(rise * PI).toFloat() * (if (hovering) 245f else 180f)).toInt().coerceIn(0, 245)
            emberPaint.color = if (i % 3 == 0) Color.argb(ea, 251, 146, 60) else Color.argb(ea, 239, 68, 68)
            canvas.drawCircle(ex, ey, (2.6f + (i % 3) * 1.6f) * if (hovering) 1.25f else 1f, emberPaint)
        }

        val targetR = h * (if (hovering) 0.25f else 0.20f)
        circleFillPaint.color = if (hovering) Color.argb(240, 185, 28, 28) else Color.argb(215, 76, 10, 18)
        canvas.drawCircle(cx, cy, targetR, circleFillPaint)

        circleStrokePaint.strokeWidth = if (hovering) 5.5f else 3.8f
        circleStrokePaint.color = if (hovering) Color.parseColor("#FCA5A5") else Color.parseColor("#EF4444")
        canvas.drawCircle(cx, cy, targetR, circleStrokePaint)

        val xArm = targetR * 0.44f
        crossPaint.strokeWidth = if (hovering) 7.5f else 5.5f
        canvas.drawLine(cx - xArm, cy - xArm, cx + xArm, cy + xArm, crossPaint)
        canvas.drawLine(cx + xArm, cy - xArm, cx - xArm, cy + xArm, crossPaint)

        labelPaint.textSize = (h * 0.095f).coerceIn(24f, 38f)
        labelPaint.color = if (hovering) Color.parseColor("#FEE2E2") else Color.parseColor("#FCA5A5")
        canvas.drawText(
            if (hovering) "RELEASE TO DISMISS CEL" else "DRAG HERE TO CLOSE",
            cx,
            cy - targetR - 18f,
            labelPaint,
        )
    }
}

/**
 * #13: Crisp vector icon Drawable for Floating Cel side menu & chat picker rows (zero emoji glyphs).
 */
private class MenuGlyphDrawable(
    private val kind: String,
    private val color: Int,
    private val sizePx: Int,
) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = this@MenuGlyphDrawable.color
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = this@MenuGlyphDrawable.color
    }
    private val rect = RectF()
    private val path = Path()

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat().coerceAtLeast(1f)
        val h = b.height().toFloat().coerceAtLeast(1f)
        val cx = b.left + w * 0.5f
        val cy = b.top + h * 0.5f
        val u = min(w, h)
        stroke.strokeWidth = (u * 0.11f).coerceIn(2f, 4.2f)

        when (kind) {
            "auto" -> {
                rect.set(cx - u * 0.34f, cy - u * 0.28f, cx + u * 0.34f, cy + u * 0.28f)
                canvas.drawArc(rect, 200f, 145f, false, stroke)
                canvas.drawArc(rect, 20f, 145f, false, stroke)
                canvas.drawCircle(cx + u * 0.28f, cy - u * 0.12f, u * 0.08f, fill)
                canvas.drawCircle(cx - u * 0.28f, cy + u * 0.12f, u * 0.08f, fill)
            }
            "mic" -> {
                rect.set(cx - u * 0.15f, cy - u * 0.36f, cx + u * 0.15f, cy + u * 0.08f)
                canvas.drawRoundRect(rect, u * 0.15f, u * 0.15f, stroke)
                rect.set(cx - u * 0.28f, cy - u * 0.12f, cx + u * 0.28f, cy + u * 0.22f)
                canvas.drawArc(rect, 0f, 180f, false, stroke)
                canvas.drawLine(cx, cy + u * 0.22f, cx, cy + u * 0.38f, stroke)
                canvas.drawLine(cx - u * 0.16f, cy + u * 0.38f, cx + u * 0.16f, cy + u * 0.38f, stroke)
            }
            "keyboard" -> {
                rect.set(cx - u * 0.38f, cy - u * 0.24f, cx + u * 0.38f, cy + u * 0.24f)
                canvas.drawRoundRect(rect, u * 0.08f, u * 0.08f, stroke)
                canvas.drawLine(cx - u * 0.22f, cy - u * 0.07f, cx + u * 0.22f, cy - u * 0.07f, stroke)
                canvas.drawLine(cx - u * 0.16f, cy + u * 0.10f, cx + u * 0.16f, cy + u * 0.10f, stroke)
            }
            "chat" -> {
                rect.set(cx - u * 0.34f, cy - u * 0.28f, cx + u * 0.34f, cy + u * 0.18f)
                canvas.drawRoundRect(rect, u * 0.14f, u * 0.14f, stroke)
                path.reset()
                path.moveTo(cx - u * 0.16f, cy + u * 0.18f)
                path.lineTo(cx - u * 0.28f, cy + u * 0.35f)
                path.lineTo(cx + u * 0.02f, cy + u * 0.18f)
                canvas.drawPath(path, stroke)
            }
            "eye" -> {
                path.reset()
                path.moveTo(cx - u * 0.38f, cy)
                path.quadTo(cx, cy - u * 0.36f, cx + u * 0.38f, cy)
                path.quadTo(cx, cy + u * 0.36f, cx - u * 0.38f, cy)
                canvas.drawPath(path, stroke)
                canvas.drawCircle(cx, cy, u * 0.12f, fill)
            }
            "camera" -> {
                rect.set(cx - u * 0.36f, cy - u * 0.20f, cx + u * 0.36f, cy + u * 0.28f)
                canvas.drawRoundRect(rect, u * 0.10f, u * 0.10f, stroke)
                canvas.drawLine(cx - u * 0.14f, cy - u * 0.20f, cx - u * 0.08f, cy - u * 0.32f, stroke)
                canvas.drawLine(cx - u * 0.08f, cy - u * 0.32f, cx + u * 0.08f, cy - u * 0.32f, stroke)
                canvas.drawLine(cx + u * 0.08f, cy - u * 0.32f, cx + u * 0.14f, cy - u * 0.20f, stroke)
                canvas.drawCircle(cx, cy + u * 0.04f, u * 0.13f, stroke)
            }
            "open" -> {
                rect.set(cx - u * 0.32f, cy - u * 0.18f, cx + u * 0.18f, cy + u * 0.32f)
                canvas.drawRoundRect(rect, u * 0.08f, u * 0.08f, stroke)
                canvas.drawLine(cx - u * 0.04f, cy + u * 0.04f, cx + u * 0.34f, cy - u * 0.34f, stroke)
                canvas.drawLine(cx + u * 0.10f, cy - u * 0.34f, cx + u * 0.34f, cy - u * 0.34f, stroke)
                canvas.drawLine(cx + u * 0.34f, cy - u * 0.34f, cx + u * 0.34f, cy - u * 0.10f, stroke)
            }
            "lock" -> {
                rect.set(cx - u * 0.26f, cy - u * 0.04f, cx + u * 0.26f, cy + u * 0.34f)
                canvas.drawRoundRect(rect, u * 0.08f, u * 0.08f, stroke)
                rect.set(cx - u * 0.16f, cy - u * 0.32f, cx + u * 0.16f, cy + u * 0.04f)
                canvas.drawArc(rect, 180f, 180f, false, stroke)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        stroke.alpha = alpha
        fill.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
        fill.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

class FloatingCelOverlayService : Service() {

    private lateinit var wm: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val llmClient = UniversalLlmClient()
    private val webTools = WebToolsClient()

    private var faceContainer: FrameLayout? = null
    private var faceView: AssistantDotFaceView? = null
    private var faceParams: WindowManager.LayoutParams? = null

    // #2e: Dual stacked container - reply bubble NEVER gets erased when listening pill appears!
    private var bubbleStackContainer: LinearLayout? = null
    private var bubbleView: TextView? = null
    private var listeningPill: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var sideMenuContainer: LinearLayout? = null
    private var sideMenuParams: WindowManager.LayoutParams? = null
    private var sideMenuVisible = false
    private var sideMenuClosedAtMs = 0L

    private var chatPickerContainer: LinearLayout? = null
    private var chatPickerVisible = false
    private var pinPromptContainer: LinearLayout? = null

    private var abyssView: HellAbyssDismissView? = null
    private var abyssParams: WindowManager.LayoutParams? = null
    private var abyssVisible = false
    private var inDismissZone = false
    private var wasInDismissZoneThisDrag = false

    private var barContainer: LinearLayout? = null
    private var barParams: WindowManager.LayoutParams? = null
    private var screenToggleChip: TextView? = null
    private var inputField: EditText? = null
    private var barVisible = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var sttLaunchJob: Job? = null
    private var cloudSttJob: Job? = null
    private var rearmAutoListenRunnable: Runnable? = null
    private val deviceSpeechBuffer = StringBuilder()
    private var deviceLatestPartial: String = ""
    private var deviceSilenceFlushRunnable: Runnable? = null
    private var deviceRearmRunnable: Runnable? = null

    private lateinit var soundEngine: CelliumSoundEngine
    private lateinit var celliumTts: CelliumTtsEngine
    private lateinit var celliumStt: CelliumSttEngine
    private var shizukuBridge: ShizukuBridge? = null

    private var isListening = false
    private var isTalking = false
    private var isThinking = false
    private var isDragging = false
    private var handsFreeEnabled = false
    private var voiceAiFilterEnabled = true

    // Living idle lifecycle + realistic sleep/wake (#7) + Hell Abyss guards (#6)
    private var lastInteractionMs = SystemClock.uptimeMillis()
    private var lastScreenPeekMs = 0L
    private var lastHellPitLineMs = 0L
    private var lastStudioTeaseMs = 0L
    private var dragStartMs = 0L
    private var sleepDragWokeUp = false
    private var lastTiredDragLineMs = 0L
    private val sleepTapTimestamps = ArrayDeque<Long>()
    private var angryHoldUntilMs = 0L
    private var relievedHoldUntilMs = 0L
    private var replyMoodHoldUntilMs = 0L
    private var calmDownRunnable: Runnable? = null
    private var relievedResetRunnable: Runnable? = null
    private var moodRelaxRunnable: Runnable? = null
    private var isBored = false
    private var isAsleep = false
    private var asleepSinceMs = 0L
    private var isDisintegrating = false
    private var autoHideBubbleRunnable: Runnable? = null
    private var studioObserverJob: Job? = null
    private var screenPeekJob: Job? = null
    private var unlockReceiverRegistered = false

    private val unlockWakeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT || intent?.action == Intent.ACTION_SCREEN_ON) {
                mainHandler.post {
                    if (isAsleep && !isDisintegrating && faceContainer != null) {
                        wakeUpNaturally(reason = "phone_unlocked")
                    }
                }
            }
        }
    }

    private fun wakeUpNaturally(reason: String) {
        if (!isAsleep) return
        val now = SystemClock.uptimeMillis()
        isAsleep = false
        isBored = false
        asleepSinceMs = 0L
        lastInteractionMs = now
        faceView?.updateState(newMood = "happy", expressionOverride = null)
        val greet = if (reason == "phone_unlocked") {
            listOf("Oh! Welcome back!", "I'm awake! What are we up to?", "Hey! Missed you!").random()
        } else {
            listOf("Yaaawn... I'm up!", "Okay, nap's over. What's happening?", "Back awake! Need anything?").random()
        }
        if (isScreenVisionActive()) {
            // Screen share ON: skip random greetings/tips entirely and react to the screen.
            mainHandler.postDelayed({ maybeTriggerIdleScreenPeek(reason = reason) }, 900L)
        } else {
            showSpeechBubble(greet, autoHideMs = 4200L)
        }
    }

    // Persistent conversation memory + quick chat switcher (#4s & #29)
    private var floatingSessionId: String? = null
    private var floatingSessionTitle: String = "New Chat"
    private var lastFloatingMsgId: String? = null
    private var activeAskJob: Job? = null

    private val floatingStatePrefs by lazy {
        applicationContext.getSharedPreferences("floating_cel_state", Context.MODE_PRIVATE)
    }

    private fun persistFloatingSession() {
        runCatching {
            floatingStatePrefs.edit()
                .putString("session_id", floatingSessionId ?: "")
                .putString("session_title", floatingSessionTitle)
                .putString("last_msg_id", lastFloatingMsgId ?: "")
                .apply()
        }
    }

    private fun restoreFloatingSession() {
        runCatching {
            val hasSavedState = floatingStatePrefs.contains("session_id")
            val savedId = floatingStatePrefs.getString("session_id", null)?.trim().orEmpty()
            val appSelectedId = floatingStatePrefs.getString("app_selected_session_id", null)?.trim().orEmpty()
            if (savedId.isNotEmpty() && floatingSessionId.isNullOrBlank()) {
                floatingSessionId = savedId
                floatingSessionTitle = floatingStatePrefs.getString("session_title", null)?.takeIf { it.isNotBlank() } ?: "Chat"
                lastFloatingMsgId = floatingStatePrefs.getString("last_msg_id", null)?.takeIf { it.isNotBlank() }
            } else if (!hasSavedState && appSelectedId.isNotEmpty() && floatingSessionId.isNullOrBlank()) {
                // First floating launch: resume the chat the user had open in Cellium.
                floatingSessionId = appSelectedId
                floatingSessionTitle = "Chat"
                lastFloatingMsgId = null
                persistFloatingSession()
            }
        }
    }

    private fun setFloatingSession(id: String?, title: String, lastMsgId: String? = null) {
        floatingSessionId = id?.takeIf { it.isNotBlank() }
        floatingSessionTitle = title.ifBlank { if (floatingSessionId == null) "New Chat" else "Chat" }
        lastFloatingMsgId = lastMsgId?.takeIf { it.isNotBlank() }
        persistFloatingSession()
    }

    private fun buildFloatingChatTitle(raw: String, personaName: String): String {
        val cleaned = raw.replace(Regex("[\\r\\n]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return "Floating chat · $personaName"
        return cleaned.split(" ").take(6).joinToString(" ").take(48)
    }

    private fun isScreenVisionActive(): Boolean =
        screenVisionEnabled && (shizukuBridge?.isConnected() == true || mediaProjection != null)

    private fun beginDeviceListening(sr: SpeechRecognizer) {
        SttBeepSilencer.muteForStart(this)
        runCatching { sr.startListening(buildDeviceSpeechIntent()) }
    }

    // Retry state for offline / network failure (#4v)
    private var lastFailedPrompt: String? = null
    private var lastFailedScreenBmp: Bitmap? = null
    private var bubbleIsRetryAction = false

    // MediaProjection + Shizuku Screen Vision + Camera2 single-shot sharing (#15 & #30)
    private var mediaProjection: MediaProjection? = null
    private var screenVisionEnabled = false
    private var cameraVisionEnabled = false
    private var pendingScreenQuestion: String? = null

    private val idleTickerRunnable = object : Runnable {
        override fun run() {
            val busy = isListening || isThinking || isTalking || isDragging || barVisible || handsFreeEnabled || isDisintegrating
            if (!busy && faceContainer != null && !isAngryHeld() && !isRelievedHeld() && !isReplyMoodHeld()) {
                val now = SystemClock.uptimeMillis()
                val idleSec = (now - lastInteractionMs) / 1000L
                val pm = getSystemService(android.os.PowerManager::class.java)
                val screenInteractive = pm?.isInteractive ?: true
                // #12: Never stay asleep forever - wake naturally after ~20m while screen is on, or peek if screen vision is ON!
                if (isAsleep && screenInteractive && asleepSinceMs > 0L && (now - asleepSinceMs) >= 1_200_000L) {
                    wakeUpNaturally(reason = "natural_nap_end")
                } else if (idleSec >= 300L && isAsleep && screenInteractive && screenVisionEnabled && (now - lastScreenPeekMs) >= 300_000L) {
                    maybeTriggerIdleScreenPeek(reason = "woke_from_long_idle")
                } else if (idleSec >= 120L && !isAsleep) {
                    isAsleep = true
                    asleepSinceMs = now
                    isBored = false
                    faceView?.updateState(newMood = "sleepy", expressionOverride = null)
                    hideSpeechBubble()
                } else if (idleSec >= 60L && !isBored && !isAsleep) {
                    isBored = true
                    if (isScreenVisionActive()) {
                        // Screen share is ON: Cel must ALWAYS comment on what is
                        // actually on screen at idle, never speak a random tip.
                        faceView?.updateState(newMood = "curious", expressionOverride = null)
                        maybeTriggerIdleScreenPeek(reason = "idle_bored")
                    } else {
                        val line = VoiceLineBank.next(VoiceLineCategory.FLOATING_IDLE)
                        faceView?.updateState(newMood = "bored", expressionOverride = null)
                        showSpeechBubble(line, autoHideMs = 4500L)
                        persistAmbientOverlayLine(line, "bored")
                    }
                }
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        restoreFloatingSession()
        wm = getSystemService(WindowManager::class.java)
        initAudio()
        shizukuBridge = ShizukuBridge(applicationContext).also { it.registerListeners() }
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(unlockWakeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(unlockWakeReceiver, filter)
            }
            unlockReceiverRegistered = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                dismissFloatingCel(updatePreference = true)
                return START_NOT_STICKY
            }
            ACTION_SET_PROJECTION -> {
                val resCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resCode == Activity.RESULT_OK && data != null) {
                    startForegroundCompat(withMediaProjection = true)
                    val mpm = getSystemService(MediaProjectionManager::class.java)
                    mediaProjection?.stop()
                    mediaProjection = mpm.getMediaProjection(resCode, data)
                    screenVisionEnabled = true
                    updateScreenVisionChip()
                    val pending = pendingScreenQuestion
                    pendingScreenQuestion = null
                    if (!pending.isNullOrBlank()) {
                        showSpeechBubble("Screen Vision ON - looking now!")
                        mainHandler.postDelayed({ askCel(pending) }, 450L)
                    } else {
                        showSpeechBubble("Screen Vision ON - tap me and ask about what's on screen.", autoHideMs = 4200L)
                    }
                } else {
                    pendingScreenQuestion = null
                }
                return START_STICKY
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            DevLogBuffer.add("WARN", "FloatingCel", "SYSTEM_ALERT_WINDOW permission missing.")
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat(withMediaProjection = mediaProjection != null)
        val firstCreated = faceContainer == null
        ensureOverlayCreated()

        val autoListen = intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) == true
        val enableHandsFree = intent?.getBooleanExtra(EXTRA_HANDS_FREE, false) == true
        val requestScreenVision = intent?.getBooleanExtra(EXTRA_SCREEN_VISION, false) == true
        val requestedSessionId = intent?.getStringExtra(EXTRA_SESSION_ID)?.trim().orEmpty()
        if (requestedSessionId.isNotBlank() && requestedSessionId != floatingSessionId) {
            setFloatingSession(requestedSessionId, "Chat", null)
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val dao = CelliumDatabase.getInstance(applicationContext).dao()
                    val sess = dao.getSession(requestedSessionId) ?: return@runCatching
                    floatingSessionTitle = sess.title.ifBlank { "Chat" }
                    lastFloatingMsgId = sess.activeLeafId.takeIf { it.isNotBlank() }
                    persistFloatingSession()
                }
            }
        }
        scope.launch {
            val store = PreferencesStore(applicationContext)
            val prefs = store.preferencesFlow.first()
            soundEngine.enabled = prefs.soundsEnabled
            soundEngine.hapticsEnabled = prefs.hapticsEnabled
            soundEngine.masterVolume = prefs.sfxVolume
            soundEngine.startupSoundId = prefs.startupSoundId
            soundEngine.startupSoundCustomPath = prefs.startupSoundCustomPath
            soundEngine.startupSoundShuffleEnabled = prefs.startupSoundShuffleEnabled
            soundEngine.startupSoundExcludedIds = prefs.startupSoundExcludedIds
            soundEngine.deletedStartupSoundIds = prefs.deletedStartupSoundIds
            faceView?.updateState(newGender = prefs.avatarGender)
            if (enableHandsFree && !handsFreeEnabled) {
                handsFreeEnabled = true
                faceView?.updateState(isHandsFree = true)
            }
            if (requestScreenVision && !screenVisionEnabled) {
                // #15: Prefer zero-prompt Shizuku screen capture before falling back to MediaProjection!
                if (shizukuBridge?.isConnected() == true || mediaProjection != null) {
                    screenVisionEnabled = true
                    updateScreenVisionChip()
                } else {
                    AssistantConsentActivity.launchScreenVisionConsent(this@FloatingCelOverlayService)
                }
            }
            if (firstCreated && !prefs.floatingTipsShown && !enableHandsFree) {
                store.markFloatingTipsShown()
                showSpeechBubble(
                    "Tip: Tap my face for Auto Chat, Talk, Type, Switch Chat, or drag me down to dismiss!",
                    autoHideMs = 6800L,
                )
            } else if (autoListen || enableHandsFree) {
                scheduleAutoListen(320L)
            }
        }
        return START_STICKY
    }

    private fun isAngryHeld(): Boolean = SystemClock.uptimeMillis() < angryHoldUntilMs
    private fun isRelievedHeld(): Boolean = SystemClock.uptimeMillis() < relievedHoldUntilMs
    private fun isReplyMoodHeld(): Boolean = SystemClock.uptimeMillis() < replyMoodHoldUntilMs

    private fun markUserInteraction(resetMoodToIdle: Boolean = false) {
        lastInteractionMs = SystemClock.uptimeMillis()
        isBored = false
        isAsleep = false
        if (resetMoodToIdle && !isListening && !isThinking && !isTalking && !isAngryHeld() && !isRelievedHeld() && !isReplyMoodHeld()) {
            faceView?.updateState(newMood = "idle", expressionOverride = null)
        }
    }

    /** #11: Persists Floating Cel's ambient spoken lines (wake-up, bored, Hell-Pit panic/save) to Room chat history! */
    private fun persistAmbientOverlayLine(line: String, mood: String) {
        val clean = line.trim()
        if (clean.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val dao = CelliumDatabase.getInstance(applicationContext).dao()
                val prefs = PreferencesStore(applicationContext).preferencesFlow.first()
                val personas = dao.getAllPersonasOnce().map {
                    CustomPersona(it.id, it.name, it.iconKey, it.tagline, it.systemPrompt, it.accentHex)
                }
                val activeSess = floatingSessionId?.let { dao.getSession(it) }
                val personaId = activeSess?.personaId?.ifBlank { prefs.defaultPersonaId } ?: prefs.defaultPersonaId
                val persona = BuiltInPersonas.resolve(personaId, personas)
                val prov = dao.getProvider(prefs.activeProviderId)
                    ?: dao.getAllProviders().firstOrNull { it.protocol != "on_device" }
                    ?: ProviderPresets.defaultProfiles().first()

                // Never create a fresh chat just to store an ambient line: only
                // append when there is a real, still-existing floating session.
                val sid = floatingSessionId?.takeIf { dao.getSession(it) != null } ?: return@runCatching
                val prior = dao.getMessagesForSessionOnce(sid)
                val msgId = UUID.randomUUID().toString()
                lastFloatingMsgId = msgId
                dao.upsertMessage(
                    MessageEntity(
                        id = msgId,
                        sessionId = sid,
                        parentId = prior.lastOrNull()?.id,
                        role = "assistant",
                        speakerLabel = persona.name,
                        content = clean,
                        mood = mood,
                        providerName = prov.name,
                        modelName = prov.selectedModel,
                        tokenEstimate = ProviderPresets.estimateTokens(clean),
                    )
                )
                dao.getSession(sid)?.let { s ->
                    dao.upsertSession(
                        s.copy(
                            activeLeafId = msgId,
                            messageCount = prior.size + 1,
                            lastMessagePreview = clean.take(140),
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    )
                }
            }
        }
    }

    // #2h + #5 + #11: Varied 999+ wake-up lines + natural persistent grumpy/angry expression + saved to chat history
    private fun wakeUpAngry(andDrag: Boolean = false) {
        isAsleep = false
        isBored = false
        sleepTapTimestamps.clear()
        val now = SystemClock.uptimeMillis()
        lastInteractionMs = now
        angryHoldUntilMs = now + 18_000L
        hapticFeedback(VibrationEffect.EFFECT_HEAVY_CLICK, 45L)
        val line = VoiceLineBank.next(VoiceLineCategory.FLOATING_WAKE_UP)
        val wakeMood = listOf("angry", "annoyed", "grumpy", "sulk", "pout").random()
        faceView?.updateState(newMood = wakeMood, expressionOverride = null)
        showSpeechBubble(line, autoHideMs = 4600L)
        persistAmbientOverlayLine(line, wakeMood)
        if (!andDrag) {
            scope.launch {
                val prefs = PreferencesStore(applicationContext).preferencesFlow.first()
                speakOut(line, prefs.liveTtsEngine, prefs.liveTtsVoiceName, prefs.liveTtsPitch, prefs.liveTtsSpeechRate, revealOnStart = false)
            }
            // #8: Strictly ONLY peek at screen when screenVisionEnabled == true!
            if (screenVisionEnabled && (shizukuBridge?.isConnected() == true || mediaProjection != null) && (now - lastScreenPeekMs) >= 180_000L) {
                mainHandler.postDelayed({ maybeTriggerIdleScreenPeek(reason = "poked_awake") }, 4800L)
            }
        }
        calmDownRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            angryHoldUntilMs = 0L
            if (!isListening && !isThinking && !isTalking && !isDragging && !isAsleep && !isRelievedHeld()) {
                faceView?.updateState(newMood = "idle", expressionOverride = null)
            }
        }
        calmDownRunnable = r
        mainHandler.postDelayed(r, 18_200L)
    }

    // #2g + #8: Optional Idle Screen-Peek Teasing - STRICTLY gated on screenVisionEnabled == true!
    private fun maybeTriggerIdleScreenPeek(reason: String) {
        if (!screenVisionEnabled) return
        if (isListening || isThinking || isTalking || isDragging || isDisintegrating) return
        if (shizukuBridge?.isConnected() != true && mediaProjection == null) return
        lastScreenPeekMs = SystemClock.uptimeMillis()
        screenPeekJob?.cancel()
        screenPeekJob = scope.launch {
            val prefs = PreferencesStore(applicationContext).preferencesFlow.first()
            if (!prefs.floatingIdlePeekEnabled || !screenVisionEnabled) return@launch
            val frame = withContext(Dispatchers.IO) { captureScreenFrameDirect() } ?: return@launch
            try {
                val dao = CelliumDatabase.getInstance(applicationContext).dao()
                val prov = dao.getProvider(prefs.activeProviderId)
                    ?: dao.getAllProviders().firstOrNull { it.protocol != "on_device" }
                    ?: return@launch
                val personas = dao.getAllPersonasOnce().map {
                    CustomPersona(it.id, it.name, it.iconKey, it.tagline, it.systemPrompt, it.accentHex)
                }
                val persona = BuiltInPersonas.resolve(prefs.defaultPersonaId, personas)
                val sys = llmClient.buildSystemPrompt(
                    persona = persona,
                    memories = emptyList(),
                    agentModeEnabled = false,
                    shizukuConnected = false,
                    moodMethod = "inline_tag",
                    contextConfig = ContextModifyConfig(
                        includePersona = true,
                        includeMemories = false,
                        includeIllumeInstructions = false,
                        includeAgentInstructions = false,
                        includeMoodInstructions = true,
                    ),
                    includeDeviceActions = false,
                    extraInstruction = "[Idle Screen-Peek Tease] You just woke up ($reason) and peeked at what the user is doing on their screen. Drop ONE short, witty, playful, persona-matched 1-sentence tease about what you see (no markdown, max 16 words). Start with a mood tag like [MOOD:teasing] or [MOOD:smug].",
                )
                val sb = StringBuilder()
                llmClient.streamChat(
                    provider = prov,
                    systemPrompt = sys,
                    history = emptyList(),
                    userPrompt = "Peek at this screen and drop one quick playful remark.",
                    imageBitmap = frame,
                ).collect { chunk ->
                    if (chunk.contentDelta.isNotEmpty()) sb.append(chunk.contentDelta)
                }
                val (_, cleaned) = ProviderPresets.parseThoughts(sb.toString())
                val (tagMood, body) = MoodDetector.extractInlineMoodTag(cleaned)
                val tease = UniversalLlmClient.sanitizeVisibleReply(body).trim()
                if (tease.isNotBlank() && !isListening && !isThinking && !isDisintegrating) {
                    isAsleep = false
                    isBored = false
                    lastInteractionMs = SystemClock.uptimeMillis()
                    val m = tagMood ?: "teasing"
                    faceView?.updateState(newMood = m, newGender = prefs.avatarGender, expressionOverride = null)
                    showSpeechBubble(tease, autoHideMs = 6000L)
                    persistAmbientOverlayLine(tease, m)
                    speakOut(tease, prefs.liveTtsEngine, prefs.liveTtsVoiceName, prefs.liveTtsPitch, prefs.liveTtsSpeechRate, revealOnStart = false)
                }
            } catch (_: Exception) {
                // Silent fail for ambient idle peek
            } finally {
                if (!frame.isRecycled) frame.recycle()
            }
        }
    }

    private fun triggerRelievedAfterHellPit() {
        val relievedExpr = HELL_PIT_RELIEVED_EXPRESSIONS.random()
        relievedHoldUntilMs = SystemClock.uptimeMillis() + 3_400L
        faceView?.updateState(newMood = "relieved", expressionOverride = relievedExpr)
        // #5, #6, #11: Always speak relieved save reaction immediately (never throttled!) & save to chat history
        val line = VoiceLineBank.next(VoiceLineCategory.HELL_PIT_RELIEVED)
        showSpeechBubble(line, autoHideMs = 3600L)
        persistAmbientOverlayLine(line, "relieved")
        speakQuickOverlayLine(line, forceSpeak = true)
        relievedResetRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            relievedHoldUntilMs = 0L
            if (!isListening && !isThinking && !isTalking && !isDragging && !isAsleep && !isAngryHeld()) {
                faceView?.updateState(newMood = "idle", expressionOverride = null)
            }
        }
        relievedResetRunnable = r
        mainHandler.postDelayed(r, 3_600L)
    }

    private fun speakQuickOverlayLine(line: String, forceSpeak: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!forceSpeak && now - lastHellPitLineMs < 1_400L) return
        lastHellPitLineMs = now
        scope.launch {
            val prefs = PreferencesStore(applicationContext).preferencesFlow.first()
            if (::celliumTts.isInitialized && (forceSpeak || !isTalking)) {
                if (forceSpeak) celliumTts.stop()
                celliumTts.speak(
                    rawText = line,
                    engine = prefs.liveTtsEngine,
                    voiceName = prefs.liveTtsVoiceName,
                    pitch = prefs.liveTtsPitch,
                    speechRate = prefs.liveTtsSpeechRate,
                )
            }
        }
    }

    private fun hapticFeedback(predefinedEffect: Int, fallbackMs: Long) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vib == null || !vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vib.vibrate(VibrationEffect.createPredefined(predefinedEffect))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(fallbackMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(fallbackMs)
            }
        }
    }

    private fun dismissFloatingCel(updatePreference: Boolean) {
        cancelListening()
        activeAskJob?.cancel()
        llmClient.cancelActiveRequests()
        hideSideMenu()
        hideChatPicker()
        hideAbyssDismissZone()
        removeBottomChatBar()
        if (updatePreference) {
            scope.launch {
                runCatching { PreferencesStore(applicationContext).updateFloatingMiniCel(false) }
                stopSelf()
            }
        } else {
            stopSelf()
        }
    }

    private fun startForegroundCompat(withMediaProjection: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching { nm.deleteNotificationChannel(LEGACY_OVERLAY_CHANNEL_ID) }
        if (nm.getNotificationChannel(OVERLAY_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(OVERLAY_CHANNEL_ID, "Floating Cel", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "System-wide floating Cel companion overlay"
                    setShowBadge(false)
                    enableLights(false)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, FloatingCelOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif: Notification = NotificationCompat.Builder(this, OVERLAY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_cellium_brand)
            .setContentTitle("Floating Cel")
            .setContentText("Tap Cel to talk or drag down to hide.")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setOngoing(Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "Hide", stopIntent)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasMicPerm = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                val fgsType = when {
                    withMediaProjection && hasMicPerm ->
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    withMediaProjection ->
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    hasMicPerm ->
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    else ->
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                }
                startForeground(OVERLAY_NOTIF_ID, notif, fgsType)
            } else {
                startForeground(OVERLAY_NOTIF_ID, notif)
            }
        }.onFailure {
            runCatching { startForeground(OVERLAY_NOTIF_ID, notif) }
        }
    }

    private fun dp(value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics
    ).toInt()

    private fun showAbyssDismissZone() {
        if (abyssVisible && abyssView != null) return
        hideAbyssDismissZone()
        val abyss = HellAbyssDismissView(this).also { abyssView = it }
        val hPx = dp(164f)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            hPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }.also { abyssParams = it }
        abyss.setHovering(false)
        runCatching {
            wm.addView(abyss, params)
            abyssVisible = true
        }.onFailure {
            abyssView = null
            abyssVisible = false
        }
    }

    private fun hideAbyssDismissZone() {
        val view = abyssView
        abyssView = null
        abyssVisible = false
        inDismissZone = false
        if (view != null) {
            runCatching { wm.removeViewImmediate(view) }
                .onFailure { runCatching { wm.removeView(view) } }
        }
    }

    private fun ensureOverlayCreated() {
        if (faceContainer != null) return
        _isRunning.value = true
        lastInteractionMs = SystemClock.uptimeMillis()

        val sizePx = dp(86f)
        val face = AssistantDotFaceView(this)
        faceView = face

        val container = FrameLayout(this).apply {
            addView(face, FrameLayout.LayoutParams(sizePx, sizePx))
        }
        faceContainer = container

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - sizePx - dp(16f)
            y = dp(180f)
        }
        faceParams = params

        var initX = 0
        var initY = 0
        var downRawX = 0f
        var downRawY = 0f
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    moved = false
                    wasInDismissZoneThisDrag = false
                    dragStartMs = SystemClock.uptimeMillis()
                    sleepDragWokeUp = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!moved && (abs(dx) > dp(7f) || abs(dy) > dp(7f))) {
                        moved = true
                        isDragging = true
                        dragStartMs = SystemClock.uptimeMillis()
                        hideSideMenu()
                        hideChatPicker()
                        hapticFeedback(VibrationEffect.EFFECT_TICK, 14L)
                        if (isAsleep) {
                            // #7: Short gentle drag (<2s) keeps Cel groggy/sleepy without waking her up!
                            val now = SystemClock.uptimeMillis()
                            if (now - lastTiredDragLineMs >= 2_600L) {
                                lastTiredDragLineMs = now
                                val tiredLine = VoiceLineBank.next(VoiceLineCategory.FLOATING_TIRED_DRAG)
                                faceView?.updateState(newMood = "sleepy", expressionOverride = "Tired")
                                showSpeechBubble(tiredLine, autoHideMs = 2600L)
                            }
                        } else {
                            markUserInteraction()
                        }
                        showAbyssDismissZone()
                    }
                    if (moved) {
                        // #7: Sustained drag >= 2000ms while asleep finally wakes her up grumpy!
                        if (isAsleep && !sleepDragWokeUp && (SystemClock.uptimeMillis() - dragStartMs) >= 2_000L) {
                            sleepDragWokeUp = true
                            wakeUpAngry(andDrag = true)
                        }
                        val screenW = resources.displayMetrics.widthPixels
                        val screenH = resources.displayMetrics.heightPixels
                        params.x = (initX + dx).coerceIn(0, screenW - sizePx)
                        params.y = (initY + dy).coerceIn(dp(20f), screenH - sizePx - dp(12f))
                        runCatching { wm.updateViewLayout(container, params) }
                        repositionBubbleBesideFace()

                        val faceCenterY = params.y + sizePx / 2
                        val nowInZone = faceCenterY >= screenH - dp(156f)
                        if (nowInZone != inDismissZone) {
                            inDismissZone = nowInZone
                            abyssView?.setHovering(nowInZone)
                            if (nowInZone) {
                                // 4o + #5 + #6 + #11: Random scared expression + 999+ panic line + saved to chat!
                                wasInDismissZoneThisDrag = true
                                isAsleep = false
                                relievedResetRunnable?.let { mainHandler.removeCallbacks(it) }
                                relievedHoldUntilMs = 0L
                                hapticFeedback(VibrationEffect.EFFECT_CLICK, 24L)
                                val scaredExpr = HELL_PIT_SCARED_EXPRESSIONS.random()
                                faceView?.updateState(newMood = "scared", expressionOverride = scaredExpr)
                                val panicLine = VoiceLineBank.next(VoiceLineCategory.HELL_PIT_PANIC)
                                showSpeechBubble(panicLine, autoHideMs = 3200L)
                                persistAmbientOverlayLine(panicLine, "scared")
                                speakQuickOverlayLine(panicLine, forceSpeak = false)
                            } else {
                                // #6: Dragging OUT of Hell Abyss ALWAYS plays relieved save reaction immediately!
                                hapticFeedback(VibrationEffect.EFFECT_TICK, 12L)
                                triggerRelievedAfterHellPit()
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_OUTSIDE -> {
                    val wasMoved = moved
                    val shouldDismiss = inDismissZone
                    isDragging = false
                    hideAbyssDismissZone()
                    if (wasMoved) {
                        if (shouldDismiss) {
                            // #5: Pixel-scatter disintegration animation before dismissing!
                            isDisintegrating = true
                            cancelListening()
                            hideSideMenu()
                            hideChatPicker()
                            hideSpeechBubble()
                            hideListeningPill()
                            hapticFeedback(VibrationEffect.EFFECT_HEAVY_CLICK, 55L)
                            soundEngine.playClick()
                            val fv = faceView
                            if (fv != null) {
                                fv.startDisintegration {
                                    dismissFloatingCel(updatePreference = true)
                                }
                            } else {
                                dismissFloatingCel(updatePreference = true)
                            }
                        } else if (isAsleep && !sleepDragWokeUp) {
                            // #7: Short drag < 2s finished -> Cel stays asleep peacefully!
                            faceView?.updateState(newMood = "sleepy", expressionOverride = null)
                        } else if (!wasInDismissZoneThisDrag) {
                            markUserInteraction(resetMoodToIdle = true)
                        } else {
                            // Keep the relieved animation running for its window!
                            markUserInteraction(resetMoodToIdle = false)
                        }
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        val now = SystemClock.uptimeMillis()
                        if (isAsleep) {
                            // #7: Single tap does NOT wake sleeping Cel - requires 3+ taps within 2.5s!
                            sleepTapTimestamps.addLast(now)
                            while (sleepTapTimestamps.isNotEmpty() && now - sleepTapTimestamps.first() > 2_500L) {
                                sleepTapTimestamps.removeFirst()
                            }
                            if (sleepTapTimestamps.size >= 3) {
                                wakeUpAngry(andDrag = false)
                            } else {
                                hapticFeedback(VibrationEffect.EFFECT_TICK, 10L)
                                faceView?.updateState(newMood = "sleepy", expressionOverride = "Tired")
                                showSpeechBubble("Zzz... (${3 - sleepTapTimestamps.size} more taps to wake)", autoHideMs = 1500L)
                            }
                        } else if (now - sideMenuClosedAtMs < 240L) {
                            // #13: Tapping Cel's face while side menu was open just closed it cleanly via ACTION_OUTSIDE
                            hapticFeedback(VibrationEffect.EFFECT_TICK, 10L)
                        } else {
                            hapticFeedback(VibrationEffect.EFFECT_CLICK, 18L)
                            markUserInteraction()
                            toggleSideMenu()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(container, params)

        // #2e: Dual stacked overlay container - Reply Bubble + separate Listening Pill!
        val stack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }
        val bubble = TextView(this).apply {
            setTextColor(Color.parseColor("#F5F0FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            maxWidth = dp(224f)
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 16, 12, 30))
                cornerRadius = dp(16f).toFloat()
                setStroke(dp(1f), Color.argb(175, 192, 132, 252))
            }
            visibility = View.GONE
            setOnClickListener {
                hapticFeedback(VibrationEffect.EFFECT_TICK, 12L)
                if (bubbleIsRetryAction && !lastFailedPrompt.isNullOrBlank()) {
                    val prompt = lastFailedPrompt!!
                    val bmp = lastFailedScreenBmp
                    bubbleIsRetryAction = false
                    askCel(prompt, retryBitmapOverride = bmp)
                } else {
                    hideSpeechBubble()
                }
            }
        }
        bubbleView = bubble

        val listenPill = TextView(this).apply {
            setTextColor(Color.parseColor("#34D399"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            maxWidth = dp(224f)
            background = GradientDrawable().apply {
                setColor(Color.argb(230, 8, 36, 30))
                cornerRadius = dp(99f).toFloat()
                setStroke(dp(1f), Color.argb(185, 52, 211, 153))
            }
            visibility = View.GONE
            setOnClickListener {
                hapticFeedback(VibrationEffect.EFFECT_TICK, 12L)
                if (isListening) stopListeningForSubmit()
            }
        }
        listeningPill = listenPill

        stack.addView(
            bubble,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        )
        stack.addView(
            listenPill,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(5f) }
        )
        bubbleStackContainer = stack

        val bParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(16f)
            y = params.y
        }
        bubbleParams = bParams
        wm.addView(stack, bParams)

        // #7: Live Avatar Studio mirroring collector!
        studioObserverJob?.cancel()
        studioObserverJob = scope.launch {
            AvatarStudioLiveBus.events.collect { ev ->
                if (isDisintegrating) return@collect
                markUserInteraction()
                when (ev.actionType) {
                    "gender" -> {
                        val g = ev.gender
                        if (!g.isNullOrBlank()) {
                            faceView?.updateState(newGender = g, expressionOverride = ev.expressionName)
                        }
                    }
                    "expression", "modifier" -> {
                        val g = ev.gender
                        val m = ev.mood
                        when {
                            !g.isNullOrBlank() && !m.isNullOrBlank() ->
                                faceView?.updateState(newGender = g, newMood = m, expressionOverride = ev.expressionName)
                            !g.isNullOrBlank() ->
                                faceView?.updateState(newGender = g, expressionOverride = ev.expressionName)
                            !m.isNullOrBlank() ->
                                faceView?.updateState(newMood = m, expressionOverride = ev.expressionName)
                            else ->
                                faceView?.updateState(expressionOverride = ev.expressionName)
                        }
                    }
                    "blink" -> faceView?.triggerManualBlink()
                    "pet" -> faceView?.updateState(newMood = "love", expressionOverride = null)
                    else -> {
                        val g = ev.gender
                        val m = ev.mood
                        when {
                            !g.isNullOrBlank() && !m.isNullOrBlank() ->
                                faceView?.updateState(newGender = g, newMood = m, expressionOverride = ev.expressionName)
                            !g.isNullOrBlank() ->
                                faceView?.updateState(newGender = g, expressionOverride = ev.expressionName)
                            !m.isNullOrBlank() ->
                                faceView?.updateState(newMood = m, expressionOverride = ev.expressionName)
                            else ->
                                faceView?.updateState(expressionOverride = ev.expressionName)
                        }
                    }
                }
                val now = SystemClock.uptimeMillis()
                if (now - lastStudioTeaseMs >= 2_400L) {
                    lastStudioTeaseMs = now
                    val tease = AvatarStudioLiveBus.pickStudioReaction(ev)
                    showSpeechBubble(tease, autoHideMs = 3400L)
                }
            }
        }

        mainHandler.removeCallbacks(idleTickerRunnable)
        mainHandler.postDelayed(idleTickerRunnable, 1000L)
    }

    private fun toggleSideMenu() {
        if (sideMenuVisible) {
            hideSideMenu()
        } else {
            hideChatPicker()
            showSideMenu()
        }
    }

    private fun showSideMenu() {
        hideSideMenu()
        hideSpeechBubble()
        val fParams = faceParams ?: return
        val menuW = dp(188f)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            background = GradientDrawable().apply {
                setColor(Color.argb(244, 12, 9, 24))
                cornerRadius = dp(20f).toFloat()
                setStroke(dp(1.2f), Color.argb(185, 192, 132, 252))
            }
        }

        // #13: Vector icon + Android-4 marquee horizontal scrolling label on every button!
        fun makeMenuBtn(
            iconKind: String,
            label: String,
            accentHex: String = "#F5F0FF",
            bgColor: Int = Color.argb(110, 40, 28, 72),
            isLast: Boolean = false,
            onTap: () -> Unit,
        ): TextView = TextView(this).apply {
            val fg = Color.parseColor(accentHex)
            text = label
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
            isHorizontalFadingEdgeEnabled = true
            val icon = MenuGlyphDrawable(iconKind, fg, dp(16f))
            icon.setBounds(0, 0, dp(16f), dp(16f))
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = dp(8f)
            setPadding(dp(11f), dp(9f), dp(11f), dp(9f))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(13f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = if (isLast) 0 else dp(5f) }
            setOnClickListener {
                hapticFeedback(VibrationEffect.EFFECT_CLICK, 18L)
                onTap()
            }
        }

        // 1. Auto continuous conversation toggle (#4l & #4q)
        col.addView(
            makeMenuBtn(
                iconKind = "auto",
                label = if (handsFreeEnabled) "Auto Chat: ON · Always Listening" else "Auto Chat: OFF",
                accentHex = if (handsFreeEnabled) "#38BDF8" else "#E2DCFA",
                bgColor = if (handsFreeEnabled) Color.argb(140, 14, 58, 92) else Color.argb(100, 36, 26, 62),
            ) {
                hideSideMenu()
                toggleHandsFreeMode()
            }
        )

        // 2. Say Something / Cancel Listening
        col.addView(
            makeMenuBtn(
                iconKind = "mic",
                label = if (isListening) "Stop Listening" else "Say Something",
                accentHex = if (isListening) "#FCA5A5" else "#C084FC",
                bgColor = if (isListening) Color.argb(145, 96, 20, 34) else Color.argb(125, 68, 30, 118),
            ) {
                hideSideMenu()
                if (isListening) {
                    // Stopping the mic also exits Auto mode so it doesn't
                    // silently re-arm listening a second later.
                    if (handsFreeEnabled) {
                        handsFreeEnabled = false
                        faceView?.updateState(isHandsFree = false)
                        persistHandsFreeMode(false)
                        showSpeechBubble("Auto Chat OFF - listening stopped.", autoHideMs = 2200L)
                    }
                    stopListeningForSubmit()
                } else {
                    startListening()
                }
            }
        )

        // 3. Type message
        col.addView(
            makeMenuBtn(
                iconKind = "keyboard",
                label = if (barVisible) "Hide Keyboard Bar" else "Type a Message",
                accentHex = "#F5F0FF",
            ) {
                hideSideMenu()
                toggleBottomChatBar()
            }
        )

        // 4. Switch Chat / New Chat (#4s & #29)
        col.addView(
            makeMenuBtn(
                iconKind = "chat",
                label = "Chat: $floatingSessionTitle",
                accentHex = "#93C5FD",
                bgColor = Color.argb(120, 20, 42, 78),
            ) {
                hideSideMenu()
                showChatPickerOverlay()
            }
        )

        // 5. Screen Vision toggle (#15: Shizuku-first zero-prompt!)
        val shizukuTag = if (shizukuBridge?.isConnected() == true) " (Shizuku)" else ""
        col.addView(
            makeMenuBtn(
                iconKind = "eye",
                label = if (screenVisionEnabled) "Screen Eye: ON$shizukuTag" else "Screen Eye: OFF$shizukuTag",
                accentHex = if (screenVisionEnabled) "#34D399" else "#C4B5FD",
                bgColor = if (screenVisionEnabled) Color.argb(135, 16, 78, 58) else Color.argb(100, 36, 26, 62),
            ) {
                hideSideMenu()
                if (screenVisionEnabled) {
                    screenVisionEnabled = false
                    updateScreenVisionChip()
                    showSpeechBubble("Screen Vision OFF", autoHideMs = 2600L)
                } else if (shizukuBridge?.isConnected() == true || mediaProjection != null) {
                    screenVisionEnabled = true
                    updateScreenVisionChip()
                    showSpeechBubble(
                        if (shizukuBridge?.isConnected() == true) "Screen Vision ON via Shizuku (Zero Prompt)!" else "Screen Vision ON",
                        autoHideMs = 2800L,
                    )
                } else {
                    AssistantConsentActivity.launchScreenVisionConsent(this@FloatingCelOverlayService)
                }
            }
        )

        // 6. Share Camera toggle (#30: On-demand lightweight Camera2 still capture!)
        col.addView(
            makeMenuBtn(
                iconKind = "camera",
                label = if (cameraVisionEnabled) "Share Camera: ON" else "Share Camera: OFF",
                accentHex = if (cameraVisionEnabled) "#F59E0B" else "#D8B4FE",
                bgColor = if (cameraVisionEnabled) Color.argb(135, 92, 52, 12) else Color.argb(100, 36, 26, 62),
            ) {
                hideSideMenu()
                if (cameraVisionEnabled) {
                    cameraVisionEnabled = false
                    showSpeechBubble("Camera Sharing OFF", autoHideMs = 2400L)
                } else if (ContextCompat.checkSelfPermission(this@FloatingCelOverlayService, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    cameraVisionEnabled = true
                    showSpeechBubble("Camera Sharing ON - I'll snap a photo when you ask!", autoHideMs = 3200L)
                } else {
                    showSpeechBubble("Grant Camera permission in Cel settings first!", autoHideMs = 3600L)
                }
            }
        )

        // 7. Open in Main Chat App (#6) - Dismiss button removed per #13 (drag to Hell Abyss instead!)
        col.addView(
            makeMenuBtn(
                iconKind = "open",
                label = "Open in Main Chat",
                accentHex = "#E9D5FF",
                bgColor = Color.argb(135, 58, 28, 102),
                isLast = true,
            ) {
                hideSideMenu()
                openActiveSessionInMainChat()
            }
        )

        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val faceCenterX = fParams.x + fParams.width / 2
        val placeLeft = faceCenterX > screenW / 2
        val menuX = if (placeLeft) {
            (fParams.x - menuW - dp(8f)).coerceAtLeast(dp(8f))
        } else {
            (fParams.x + fParams.width + dp(8f)).coerceAtMost(screenW - menuW - dp(8f))
        }
        val menuY = (fParams.y - dp(24f)).coerceIn(dp(28f), screenH - dp(310f))

        val mParams = WindowManager.LayoutParams(
            menuW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = menuX
            y = menuY
        }

        col.setOnTouchListener { _, ev ->
            if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                sideMenuClosedAtMs = SystemClock.uptimeMillis()
                hideSideMenu()
                true
            } else false
        }

        sideMenuContainer = col
        sideMenuParams = mParams
        runCatching {
            wm.addView(col, mParams)
            sideMenuVisible = true
        }.onFailure {
            sideMenuContainer = null
            sideMenuVisible = false
        }
    }

    private fun hideSideMenu() {
        val view = sideMenuContainer
        sideMenuContainer = null
        sideMenuVisible = false
        if (view != null) {
            runCatching { wm.removeViewImmediate(view) }
                .onFailure { runCatching { wm.removeView(view) } }
        }
    }

    private fun hashVaultPinLocal(digits: String): String {
        val salted = "cel_cellium_vault_pin_v1:$digits"
        val digest = MessageDigest.getInstance("SHA-256").digest(salted.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun hidePinPromptOverlay() {
        val view = pinPromptContainer
        pinPromptContainer = null
        if (view != null) {
            runCatching { wm.removeViewImmediate(view) }
                .onFailure { runCatching { wm.removeView(view) } }
        }
    }

    /** #29: Overlay Vault PIN prompt before opening a locked chat in Floating Cel. */
    private fun showVaultPinOverlay(target: SessionEntity, storedHash: String) {
        hidePinPromptOverlay()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            background = GradientDrawable().apply {
                setColor(Color.argb(250, 16, 12, 30))
                cornerRadius = dp(20f).toFloat()
                setStroke(dp(1.3f), Color.parseColor("#F59E0B"))
            }
        }
        card.addView(TextView(this).apply {
            text = "Unlock: ${target.title.take(20)}"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        val errLabel = TextView(this).apply {
            text = "Enter Vault PIN to switch to this locked chat."
            setTextColor(Color.parseColor("#B5AACD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, dp(4f), 0, dp(8f))
        }
        card.addView(errLabel)
        val pinInput = EditText(this).apply {
            hint = "Vault PIN"
            setHintTextColor(Color.parseColor("#7D7396"))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            background = GradientDrawable().apply {
                setColor(Color.argb(140, 34, 24, 58))
                cornerRadius = dp(12f).toFloat()
            }
        }
        card.addView(pinInput)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10f), 0, 0)
        }
        btnRow.addView(TextView(this).apply {
            text = "Cancel"
            setTextColor(Color.parseColor("#B5AACD"))
            setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
            setOnClickListener { hidePinPromptOverlay() }
        })
        btnRow.addView(TextView(this).apply {
            text = "Unlock"
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#A855F7"))
                cornerRadius = dp(12f).toFloat()
            }
            setOnClickListener {
                val digits = pinInput.text.toString().filter { it.isDigit() }
                if (storedHash.isBlank() || hashVaultPinLocal(digits) == storedHash) {
                    setFloatingSession(target.id, target.title.ifBlank { "Chat" }, target.activeLeafId)
                    hidePinPromptOverlay()
                    showSpeechBubble("Unlocked chat: ${target.title.take(24)}", autoHideMs = 2800L)
                } else {
                    errLabel.text = "Incorrect Vault PIN."
                    errLabel.setTextColor(Color.parseColor("#F87171"))
                }
            }
        })
        card.addView(btnRow)

        val p = WindowManager.LayoutParams(
            dp(260f),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        pinPromptContainer = card
        runCatching { wm.addView(card, p) }
        pinInput.requestFocus()
    }

    /** 4s + #29: Overlay Chat Switcher right over any app (including locked chats behind Vault PIN)! */
    private fun showChatPickerOverlay() {
        hideChatPicker()
        scope.launch {
            val dao = CelliumDatabase.getInstance(applicationContext).dao()
            val prefs = PreferencesStore(applicationContext).preferencesFlow.first()
            val sessions = withContext(Dispatchers.IO) {
                dao.getAllSessionsOnce().filter { !it.isArena }.take(14)
            }
            val pickerW = dp(256f)
            val rootCol = LinearLayout(this@FloatingCelOverlayService).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
                background = GradientDrawable().apply {
                    setColor(Color.argb(248, 14, 10, 28))
                    cornerRadius = dp(20f).toFloat()
                    setStroke(dp(1.2f), Color.argb(190, 96, 165, 250))
                }
            }
            rootCol.addView(TextView(this@FloatingCelOverlayService).apply {
                text = "Switch Floating Chat"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setPadding(dp(4f), 0, dp(4f), dp(8f))
            })

            val listCol = LinearLayout(this@FloatingCelOverlayService).apply {
                orientation = LinearLayout.VERTICAL
            }

            fun addRow(title: String, sub: String, selected: Boolean, locked: Boolean = false, onTap: () -> Unit) {
                listCol.addView(LinearLayout(this@FloatingCelOverlayService).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                    background = GradientDrawable().apply {
                        setColor(if (selected) Color.argb(145, 76, 38, 138) else Color.argb(105, 34, 24, 58))
                        cornerRadius = dp(12f).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = dp(5f) }
                    addView(TextView(this@FloatingCelOverlayService).apply {
                        text = title
                        setTextColor(Color.WHITE)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        maxLines = 1
                        if (locked) {
                            val lockIcon = MenuGlyphDrawable("lock", Color.parseColor("#F59E0B"), dp(13f))
                            lockIcon.setBounds(0, 0, dp(13f), dp(13f))
                            setCompoundDrawables(lockIcon, null, null, null)
                            compoundDrawablePadding = dp(6f)
                        }
                    })
                    if (sub.isNotBlank()) {
                        addView(TextView(this@FloatingCelOverlayService).apply {
                            text = sub
                            setTextColor(if (locked) Color.parseColor("#FBBF24") else Color.parseColor("#B5AACD"))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                            maxLines = 1
                        })
                    }
                    setOnClickListener {
                        hapticFeedback(VibrationEffect.EFFECT_CLICK, 16L)
                        hideChatPicker()
                        onTap()
                    }
                })
            }

            addRow("+ New Chat", "Start a fresh conversation", floatingSessionId == null) {
                setFloatingSession(null, "New Chat", null)
                showSpeechBubble("Switched to a fresh chat!", autoHideMs = 2600L)
            }
            sessions.forEach { s ->
                addRow(
                    title = s.title.ifBlank { "Untitled Chat" },
                    sub = if (s.isLocked) "Locked · PIN required" else s.lastMessagePreview.take(44).ifBlank { "${s.messageCount} msgs" },
                    selected = floatingSessionId == s.id,
                    locked = s.isLocked,
                ) {
                    if (s.isLocked) {
                        showVaultPinOverlay(s, prefs.vaultPinHash)
                    } else {
                        setFloatingSession(s.id, s.title.ifBlank { "Chat" }, s.activeLeafId)
                        showSpeechBubble("Reading chat: ${s.title.take(26)}", autoHideMs = 2800L)
                    }
                }
            }

            val scroller = ScrollView(this@FloatingCelOverlayService).apply {
                addView(listCol)
            }
            rootCol.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(250f)))

            val pParams = WindowManager.LayoutParams(
                pickerW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.CENTER
            }
            rootCol.setOnTouchListener { _, ev ->
                if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                    hideChatPicker()
                    true
                } else false
            }

            chatPickerContainer = rootCol
            runCatching {
                wm.addView(rootCol, pParams)
                chatPickerVisible = true
            }.onFailure {
                chatPickerContainer = null
                chatPickerVisible = false
            }
        }
    }

    private fun hideChatPicker() {
        val view = chatPickerContainer
        chatPickerContainer = null
        chatPickerVisible = false
        if (view != null) {
            runCatching { wm.removeViewImmediate(view) }
                .onFailure { runCatching { wm.removeView(view) } }
        }
    }

    private fun persistHandsFreeMode(enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val store = PreferencesStore(applicationContext)
                val p = store.preferencesFlow.first()
                store.updateVoiceSettings(
                    p.ttsVoiceName,
                    p.ttsPitch,
                    p.ttsSpeechRate,
                    p.autoReadReplies,
                    enabled,
                    p.ttsEngine,
                )
            }
        }
    }

    private fun toggleHandsFreeMode() {
        markUserInteraction()
        handsFreeEnabled = !handsFreeEnabled
        persistHandsFreeMode(handsFreeEnabled)
        hapticFeedback(
            if (handsFreeEnabled) VibrationEffect.EFFECT_DOUBLE_CLICK else VibrationEffect.EFFECT_CLICK,
            if (handsFreeEnabled) 38L else 20L,
        )
        faceView?.updateState(isHandsFree = handsFreeEnabled)
        if (handsFreeEnabled) {
            showSpeechBubble("Auto Chat ON - always listening!", autoHideMs = 3000L)
            if (!isListening && !isThinking && !isTalking) {
                scheduleAutoListen(550L)
            }
        } else {
            // 4l: Turning Auto Chat OFF MUST cancel listening cleanly without transcribing/sending!
            cancelListening()
            showSpeechBubble("Auto Chat OFF.", autoHideMs = 2200L)
        }
    }

    private fun scheduleAutoListen(delayMs: Long = 550L) {
        rearmAutoListenRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (handsFreeEnabled && !isThinking && !isListening && !isTalking && !isDragging && !barVisible) {
                startListening()
            }
        }
        rearmAutoListenRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun openActiveSessionInMainChat() {
        val sid = floatingSessionId
        runCatching {
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(MainActivity.EXTRA_OPEN_CHAT_TAB, true)
                if (!sid.isNullOrBlank()) {
                    putExtra(MainActivity.EXTRA_OPEN_SESSION_ID, sid)
                }
            }
            startActivity(intent)
        }
    }

    /**
     * 4p + #2e: Anchors the stacked bubble + listening pill snugly 8dp beside Cel's face on BOTH sides!
     * On the left of Cel, uses Gravity.END so the stack's RIGHT edge always hugs Cel regardless of text width.
     */
    private fun repositionBubbleBesideFace() {
        val fParams = faceParams ?: return
        val bParams = bubbleParams ?: return
        val stack = bubbleStackContainer ?: return
        val screenW = resources.displayMetrics.widthPixels
        val faceCenterX = fParams.x + fParams.width / 2
        val placeLeft = faceCenterX > screenW / 2
        stack.gravity = if (placeLeft) Gravity.END else Gravity.START
        if (placeLeft) {
            bParams.gravity = Gravity.TOP or Gravity.END
            bParams.x = (screenW - fParams.x + dp(8f)).coerceAtLeast(dp(8f))
        } else {
            bParams.gravity = Gravity.TOP or Gravity.START
            bParams.x = (fParams.x + fParams.width + dp(8f)).coerceAtMost(screenW - dp(80f))
        }
        bParams.y = fParams.y.coerceIn(dp(28f), resources.displayMetrics.heightPixels - dp(128f))
        if (stack.isAttachedToWindow) {
            runCatching { wm.updateViewLayout(stack, bParams) }
        }
    }

    private fun showSpeechBubble(text: String, autoHideMs: Long = 0L) {
        mainHandler.post {
            autoHideBubbleRunnable?.let { mainHandler.removeCallbacks(it) }
            autoHideBubbleRunnable = null
            val bubble = bubbleView ?: return@post
            bubble.text = text
            bubble.visibility = View.VISIBLE
            repositionBubbleBesideFace()
            if (autoHideMs > 0L) {
                val r = Runnable { hideSpeechBubble() }
                autoHideBubbleRunnable = r
                mainHandler.postDelayed(r, autoHideMs)
            }
        }
    }

    private fun hideSpeechBubble() {
        mainHandler.post {
            autoHideBubbleRunnable?.let { mainHandler.removeCallbacks(it) }
            autoHideBubbleRunnable = null
            bubbleView?.visibility = View.GONE
        }
    }

    // #2e: Separate stacked listening indicator pill so listening NEVER erases Cel's last reply!
    private fun showListeningPill(text: String) {
        mainHandler.post {
            val pill = listeningPill ?: return@post
            pill.text = text
            pill.visibility = View.VISIBLE
            repositionBubbleBesideFace()
        }
    }

    private fun hideListeningPill() {
        mainHandler.post {
            listeningPill?.visibility = View.GONE
        }
    }

    private fun toggleBottomChatBar() {
        if (barVisible) {
            removeBottomChatBar()
            return
        }
        cancelListening()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 14, 10, 26))
                cornerRadius = dp(24f).toFloat()
                setStroke(dp(1f), Color.argb(180, 192, 132, 252))
            }
        }

        val screenBtn = TextView(this).apply {
            text = if (screenVisionEnabled) "Eye ON" else "Screen"
            setTextColor(if (screenVisionEnabled) Color.parseColor("#C084FC") else Color.parseColor("#B8AFCF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            setOnClickListener {
                if (screenVisionEnabled) {
                    screenVisionEnabled = false
                    updateScreenVisionChip()
                    showSpeechBubble("Screen Vision OFF", autoHideMs = 2600L)
                } else if (shizukuBridge?.isConnected() == true || mediaProjection != null) {
                    screenVisionEnabled = true
                    updateScreenVisionChip()
                    showSpeechBubble(
                        if (shizukuBridge?.isConnected() == true) "Screen Vision ON (Shizuku)" else "Screen Vision ON",
                        autoHideMs = 2600L,
                    )
                } else {
                    AssistantConsentActivity.launchScreenVisionConsent(this@FloatingCelOverlayService)
                }
            }
        }
        screenToggleChip = screenBtn

        val edit = EditText(this).apply {
            hint = "Ask Cel..."
            setHintTextColor(Color.parseColor("#8880A0"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    val q = text.toString().trim()
                    if (q.isNotEmpty()) {
                        setText("")
                        removeBottomChatBar()
                        askCel(q)
                    }
                    true
                } else false
            }
        }
        inputField = edit

        val sendBtn = TextView(this).apply {
            text = "Send"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#A855F7"))
                cornerRadius = dp(16f).toFloat()
            }
            setOnClickListener {
                val q = edit.text.toString().trim()
                if (q.isNotEmpty()) {
                    edit.setText("")
                    removeBottomChatBar()
                    askCel(q)
                }
            }
        }

        val closeBtn = TextView(this).apply {
            text = "X"
            setTextColor(Color.parseColor("#F87171"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(10f), dp(6f), dp(6f), dp(6f))
            setOnClickListener {
                hapticFeedback(VibrationEffect.EFFECT_TICK, 14L)
                removeBottomChatBar()
            }
        }

        row.addView(screenBtn)
        row.addView(edit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sendBtn)
        row.addView(closeBtn)

        val p = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(28f),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(36f)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        barContainer = row
        barParams = p
        barVisible = true
        runCatching { wm.addView(row, p) }
        edit.requestFocus()
    }

    private fun updateScreenVisionChip() {
        mainHandler.post {
            screenToggleChip?.apply {
                text = if (screenVisionEnabled) "Eye ON" else "Screen"
                setTextColor(if (screenVisionEnabled) Color.parseColor("#C084FC") else Color.parseColor("#B8AFCF"))
            }
        }
    }

    private fun removeBottomChatBar() {
        barContainer?.let {
            if (it.isAttachedToWindow) runCatching { wm.removeView(it) }
        }
        barContainer = null
        barVisible = false
        if (handsFreeEnabled && !isListening && !isThinking && !isTalking) {
            scheduleAutoListen(500L)
        }
    }

    private fun initAudio() {
        soundEngine = CelliumSoundEngine(this)
        celliumTts = CelliumTtsEngine(this, sharedSoundEngine = soundEngine)
        celliumStt = CelliumSttEngine(this)
    }

    private fun startListening() {
        if (isThinking || isTalking || isDragging || barVisible) return
        markUserInteraction()
        if (::celliumTts.isInitialized) celliumTts.stop()
        rearmAutoListenRunnable?.let { mainHandler.removeCallbacks(it) }
        sttLaunchJob?.cancel()
        cloudSttJob?.cancel()
        WakeWordService.markMicHolderActive(true)
        WakeWordService.setPaused(this, true)
        isListening = true
        bubbleIsRetryAction = false
        faceView?.updateState(
            newMood = "listening",
            isListening = true,
            isMicReady = false,
            isTalking = false,
            expressionOverride = null,
            newRingMode = AssistantDotFaceView.RingMode.LISTENING_GREEN,
        )
        // #2e: Show stacked Listening pill without erasing Cel's reply bubble!
        showListeningPill("Starting mic...")

        sttLaunchJob = scope.launch {
            val prefs = PreferencesStore(this@FloatingCelOverlayService).preferencesFlow.first()
            if (!isListening) return@launch
            voiceAiFilterEnabled = prefs.voiceAiFilterEnabled
            runCatching {
                soundEngine.enabled = prefs.soundsEnabled
                soundEngine.hapticsEnabled = prefs.hapticsEnabled
                soundEngine.masterVolume = prefs.sfxVolume
                soundEngine.startupSoundId = prefs.startupSoundId
                soundEngine.startupSoundCustomPath = prefs.startupSoundCustomPath
                soundEngine.startupSoundShuffleEnabled = prefs.startupSoundShuffleEnabled
                soundEngine.startupSoundExcludedIds = prefs.startupSoundExcludedIds
                soundEngine.deletedStartupSoundIds = prefs.deletedStartupSoundIds
            }
            // Replace the recognizer's fixed Google "ding" with the user's chosen
            // assistant start-up sound (manual mic taps only, not Auto re-arms).
            if (!handsFreeEnabled) {
                SttBeepSilencer.playChimeAfterRestore(
                    context = this@FloatingCelOverlayService,
                    soundEngine = soundEngine,
                    fromPrefs = prefs,
                    delayMs = 760L,
                )
            }
            val sttEngineId = prefs.sttEngine
            if (sttEngineId != CelliumSttEngine.ENGINE_DEVICE) {
                val opt = CelliumSttEngine.ALL_ENGINES.firstOrNull { it.id == sttEngineId }
                val db = CelliumDatabase.getInstance(this@FloatingCelOverlayService)
                val providers = withContext(Dispatchers.IO) { db.dao().getAllProviders() }
                val apiKey = prefs.sttApiKey.trim().ifBlank {
                    when (sttEngineId) {
                        CelliumSttEngine.ENGINE_GROQ -> providers.firstOrNull { it.id == "groq" || it.baseUrl.contains("groq.com", true) }?.apiKey.orEmpty()
                        CelliumSttEngine.ENGINE_OPENAI -> providers.firstOrNull { it.id == "openai" || it.baseUrl.contains("api.openai.com", true) }?.apiKey.orEmpty()
                        CelliumSttEngine.ENGINE_HUGGINGFACE -> providers.firstOrNull { it.id == "huggingface" || it.baseUrl.contains("huggingface.co", true) }?.apiKey.orEmpty()
                        else -> ""
                    }
                }
                if (opt?.requiresKey == true && apiKey.isBlank()) {
                    startDeviceSpeechRecognizer()
                    return@launch
                }
                cloudSttJob = scope.launch {
                    val res = celliumStt.recordAndTranscribe(
                        engineId = sttEngineId,
                        apiKey = apiKey,
                        modelOverride = prefs.sttModel,
                        preSpeechTimeoutMs = 45_000L,
                        silenceAutoStopMs = 2_800L,
                        keepListeningOnBlank = true,
                        onReadyForSpeech = {
                            mainHandler.post {
                                if (isListening) {
                                    faceView?.updateState(
                                        newMood = "listening",
                                        isListening = true,
                                        isMicReady = true,
                                        newRingMode = AssistantDotFaceView.RingMode.LISTENING_GREEN,
                                    )
                                    showListeningPill("Listening...")
                                }
                            }
                        },
                        onTranscribing = {
                            mainHandler.post {
                                isListening = false
                                faceView?.updateState(
                                    newMood = "thinking",
                                    isListening = false,
                                    isMicReady = false,
                                    newRingMode = AssistantDotFaceView.RingMode.THINKING_PURPLE,
                                )
                                showListeningPill("Transcribing...")
                            }
                        },
                    )
                    isListening = false
                    WakeWordService.markMicHolderActive(false)
                    WakeWordService.setPaused(this@FloatingCelOverlayService, false)
                    res.onSuccess { rawTxt ->
                        val cleaned = CelliumSttEngine.sanitizeTranscript(rawTxt)
                        if (cleaned.isNotBlank()) {
                            if (!voiceAiFilterEnabled) {
                                hideListeningPill()
                                askCel(cleaned)
                            } else {
                                scope.launch {
                                    val approved = VoiceTranscriptGate.approve(this@FloatingCelOverlayService, cleaned)
                                    hideListeningPill()
                                    if (approved) {
                                        askCel(cleaned)
                                    } else {
                                        faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
                                        if (handsFreeEnabled) scheduleAutoListen(450L)
                                    }
                                }
                            }
                        } else {
                            hideListeningPill()
                            faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
                            if (handsFreeEnabled) {
                                // 4q: ALWAYS keep listening while Auto Mode is ON!
                                scheduleAutoListen(450L)
                            }
                        }
                    }.onFailure { err ->
                        hideListeningPill()
                        faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
                        if (handsFreeEnabled) {
                            // 4q: Never turn off Auto Chat on silence/timeout - re-arm calmly!
                            scheduleAutoListen(750L)
                        } else {
                            showSpeechBubble("STT: ${err.localizedMessage ?: "Failed"}", autoHideMs = 3200L)
                        }
                    }
                }
            } else {
                startDeviceSpeechRecognizer()
            }
        }
    }

    private fun clearDeviceSpeechAccumulator() {
        deviceSilenceFlushRunnable?.let { mainHandler.removeCallbacks(it) }
        deviceSilenceFlushRunnable = null
        deviceRearmRunnable?.let { mainHandler.removeCallbacks(it) }
        deviceRearmRunnable = null
        deviceSpeechBuffer.setLength(0)
        deviceLatestPartial = ""
    }

    private fun buildDeviceSpeechIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 45000L)
    }

    private fun flushDeviceSpeechAccumulator() {
        val combined = buildString {
            val base = deviceSpeechBuffer.toString().trim()
            if (base.isNotEmpty()) append(base)
            val tail = deviceLatestPartial.trim()
            if (tail.isNotEmpty() && !base.endsWith(tail, ignoreCase = true)) {
                if (isNotEmpty()) append(' ')
                append(tail)
            }
        }.trim()
        clearDeviceSpeechAccumulator()
        isListening = false
        runCatching { speechRecognizer?.cancel() }
        WakeWordService.setPaused(this, false)
        hideListeningPill()
        if (combined.isNotEmpty()) {
            if (!voiceAiFilterEnabled) {
                askCel(combined)
            } else {
                scope.launch {
                    val approved = VoiceTranscriptGate.approve(this@FloatingCelOverlayService, combined)
                    if (approved) {
                        askCel(combined)
                    } else {
                        faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
                        if (handsFreeEnabled) scheduleAutoListen(450L)
                    }
                }
            }
        } else {
            faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
            if (handsFreeEnabled) {
                scheduleAutoListen(450L)
            }
        }
    }

    private fun scheduleDeviceSilenceFlush(delayMs: Long = 2_000L) {
        deviceSilenceFlushRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (isListening && (deviceSpeechBuffer.isNotEmpty() || deviceLatestPartial.isNotBlank())) {
                flushDeviceSpeechAccumulator()
            }
        }
        deviceSilenceFlushRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun startDeviceSpeechRecognizer() {
        mainHandler.post {
            if (!isListening) return@post
            clearDeviceSpeechAccumulator()
            runCatching {
                speechRecognizer?.destroy()
                val sr = CelliumSttEngine.createBestDeviceSpeechRecognizer(this)
                    ?: error("No system speech recognizer available")
                speechRecognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    private var ambientRmsDb = 2.5f
                    override fun onReadyForSpeech(params: Bundle?) {
                        mainHandler.post {
                            if (isListening) {
                                faceView?.updateState(newMood = "listening", isListening = true, isMicReady = true)
                                if (deviceSpeechBuffer.isEmpty() && deviceLatestPartial.isBlank()) showListeningPill("Listening...")
                            }
                        }
                    }
                    override fun onBeginningOfSpeech() {
                        deviceSilenceFlushRunnable?.let { mainHandler.removeCallbacks(it) }
                        deviceSilenceFlushRunnable = null
                    }
                    override fun onRmsChanged(rmsdB: Float) {
                        if (!isListening) return
                        val isModulated = (rmsdB - ambientRmsDb) > 2.4f && rmsdB > 2.2f
                        if (isModulated) {
                            if (deviceSilenceFlushRunnable != null && (deviceSpeechBuffer.isNotEmpty() || deviceLatestPartial.isNotBlank())) {
                                scheduleDeviceSilenceFlush(2_000L)
                            }
                        } else {
                            ambientRmsDb = ambientRmsDb * 0.88f + rmsdB.coerceIn(-2f, 18f) * 0.12f
                        }
                    }
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() {
                        if (isListening && deviceSpeechBuffer.isEmpty() && deviceLatestPartial.isBlank()) {
                            showListeningPill("Listening...")
                        }
                    }
                    override fun onError(error: Int) {
                        if (!isListening) return
                        if (deviceSpeechBuffer.isNotEmpty() || deviceLatestPartial.isNotBlank()) {
                            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                                deviceRearmRunnable?.let { mainHandler.removeCallbacks(it) }
                                val r = Runnable {
                                    if (isListening) speechRecognizer?.let { beginDeviceListening(it) }
                                }
                                deviceRearmRunnable = r
                                mainHandler.postDelayed(r, 160L)
                            } else if (deviceSilenceFlushRunnable == null) {
                                scheduleDeviceSilenceFlush(650L)
                            }
                            return
                        }
                        isListening = false
                        WakeWordService.setPaused(this@FloatingCelOverlayService, false)
                        hideListeningPill()
                        faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
                        if (handsFreeEnabled) {
                            scheduleAutoListen(600L)
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        if (!isListening) return
                        val raw = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        val segment = CelliumSttEngine.sanitizeTranscript(raw).ifBlank { deviceLatestPartial }
                        deviceLatestPartial = ""
                        if (segment.isNotEmpty()) {
                            if (deviceSpeechBuffer.isNotEmpty()) deviceSpeechBuffer.append(' ')
                            deviceSpeechBuffer.append(segment)
                            if (!voiceAiFilterEnabled) showListeningPill("\"${deviceSpeechBuffer}\"")
                            scheduleDeviceSilenceFlush(2_000L)
                            deviceRearmRunnable?.let { mainHandler.removeCallbacks(it) }
                            val r = Runnable {
                                if (isListening && deviceSpeechBuffer.isNotEmpty()) {
                                    speechRecognizer?.let { beginDeviceListening(it) }
                                }
                            }
                            deviceRearmRunnable = r
                            mainHandler.postDelayed(r, 90L)
                        } else if (deviceSpeechBuffer.isNotEmpty()) {
                            if (deviceSilenceFlushRunnable == null) {
                                scheduleDeviceSilenceFlush(1_200L)
                            }
                        } else {
                            flushDeviceSpeechAccumulator()
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (!isListening) return
                        val partial = CelliumSttEngine.sanitizeTranscript(
                            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        )
                        if (partial.isNotBlank() && partial != deviceLatestPartial) {
                            deviceLatestPartial = partial
                            scheduleDeviceSilenceFlush(2_000L)
                            val prefix = deviceSpeechBuffer.toString().trim()
                            val combined = if (prefix.isBlank()) partial else "$prefix $partial"
                            if (!voiceAiFilterEnabled) showListeningPill("\"$combined\"")
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
                beginDeviceListening(sr)
            }.onFailure {
                clearDeviceSpeechAccumulator()
                isListening = false
                WakeWordService.setPaused(this, false)
                hideListeningPill()
                faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
                showSpeechBubble("Mic unavailable - tap me to type instead.", autoHideMs = 4000L)
            }
        }
    }

    /** 4l: Cancels listening cleanly WITHOUT transcribing or sending partial audio! */
    private fun cancelListening() {
        rearmAutoListenRunnable?.let { mainHandler.removeCallbacks(it) }
        rearmAutoListenRunnable = null
        clearDeviceSpeechAccumulator()
        isListening = false
        sttLaunchJob?.cancel()
        sttLaunchJob = null
        cloudSttJob?.cancel()
        cloudSttJob = null
        if (::celliumStt.isInitialized) celliumStt.cancelRecording()
        SttBeepSilencer.restore(this)
        WakeWordService.markMicHolderActive(false)
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            WakeWordService.setPaused(this, false)
            hideListeningPill()
            faceView?.updateState(
                newMood = "idle",
                isListening = false,
                isMicReady = false,
                newRingMode = AssistantDotFaceView.RingMode.IDLE,
            )
        }
    }

    /** Stops recording intentionally to transcribe & send what user just spoke. */
    private fun stopListeningForSubmit() {
        if (deviceSpeechBuffer.isNotEmpty() || deviceLatestPartial.isNotBlank()) {
            mainHandler.post { flushDeviceSpeechAccumulator() }
            return
        }
        isListening = false
        if (::celliumStt.isInitialized) celliumStt.requestStopRecording()
        WakeWordService.markMicHolderActive(false)
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            WakeWordService.setPaused(this, false)
            faceView?.updateState(isListening = false, isMicReady = false)
        }
    }

    private fun asksAboutScreen(text: String): Boolean {
        val lower = text.lowercase()
        val regex = Regex("""\b(see|look at|check|read|describe|watch|what'?s on|whats on|on)\s+(my\s+|the\s+)?screen\b|screen\s*vision""")
        return regex.containsMatchIn(lower)
    }

    private suspend fun captureScreenFrameIfEnabled(): Bitmap? {
        if (!screenVisionEnabled) return null
        return captureScreenFrameDirect()
    }

    /** #15: Shizuku-first zero-prompt screen capture (`screencap -p`), falling back to MediaProjection! */
    /** Draw a labelled magenta coordinate grid so the model can locate UI
     *  elements and turn them into exact tap_screen pixel coordinates. */
    private fun realScreenSize(): Pair<Int, Int> {
        val bridge = shizukuBridge
        if (bridge != null && bridge.lastCaptureFullWidth > 0 && bridge.lastCaptureFullHeight > 0) {
            return bridge.lastCaptureFullWidth to bridge.lastCaptureFullHeight
        }
        return runCatching {
            val wm = getSystemService(WindowManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = wm.maximumWindowMetrics.bounds
                if (b.width() > 0 && b.height() > 0) return@runCatching b.width() to b.height()
            }
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }.getOrDefault(1080 to 2400)
    }

    private fun annotateForVision(src: Bitmap): Bitmap = runCatching {
        val bmp = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(bmp)
        val w = bmp.width
        val h = bmp.height
        // The screenshot is downscaled (e.g. 486x1080 for a 1080x2400 phone).
        // Every grid label MUST show REAL display pixel coordinates, because
        // tap_screen / swipe_screen consume real display pixels - labelling
        // bitmap pixels made every tap land at 1/2-1/4 of the intended spot.
        val (realW, realH) = realScreenSize()
        val line = Paint().apply {
            color = Color.argb(150, 255, 80, 220)
            strokeWidth = (w / 480f).coerceAtLeast(1.4f)
            style = Paint.Style.STROKE
        }
        val label = Paint().apply {
            color = Color.WHITE
            textSize = (h / 52f).coerceIn(16f, 30f)
            typeface = Typeface.MONOSPACE
            setShadowLayer(4f, 1.5f, 1.5f, Color.BLACK)
        }
        val cols = 10
        val rows = 10
        for (i in 0..cols) {
            val px = w * i / cols
            canvas.drawLine(px.toFloat(), 0f, px.toFloat(), h.toFloat(), line)
            val text = "x${realW * i / cols}"
            val tw = label.measureText(text)
            canvas.drawText(text, (px + 3).toFloat().coerceAtMost((w - tw - 2f).coerceAtLeast(0f)), label.textSize, label)
        }
        for (j in 0..rows) {
            val py = h * j / rows
            canvas.drawLine(0f, py.toFloat(), w.toFloat(), py.toFloat(), line)
            val text = "y${realH * j / rows}"
            canvas.drawText(text, 3f, (py + label.textSize).coerceAtMost(h - 4f), label)
        }
        bmp
    }.getOrDefault(src)

    private suspend fun captureScreenFrameDirect(): Bitmap? {
        val bridge = shizukuBridge
        if (bridge != null && bridge.isConnected()) {
            val shizukuShot = runCatching { bridge.captureScreenBitmap(maxDim = 1080) }.getOrNull()
            if (shizukuShot != null) return shizukuShot
        }
        val mp = mediaProjection ?: return null
        return runCatching {
            val dm: DisplayMetrics = resources.displayMetrics
            val targetW = (dm.widthPixels / 2).coerceAtLeast(360)
            val targetH = (dm.heightPixels / 2).coerceAtLeast(640)
            val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
            var vd: VirtualDisplay? = null
            try {
                vd = mp.createVirtualDisplay(
                    "CelliumVision",
                    targetW,
                    targetH,
                    dm.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    null,
                )
                Thread.sleep(160L)
                val img = reader.acquireLatestImage() ?: return@runCatching null
                try {
                    val plane = img.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * targetW
                    val rawBmp = Bitmap.createBitmap(
                        targetW + rowPadding / pixelStride,
                        targetH,
                        Bitmap.Config.ARGB_8888,
                    )
                    rawBmp.copyPixelsFromBuffer(buffer)
                    val cropped = Bitmap.createBitmap(rawBmp, 0, 0, targetW, targetH)
                    if (cropped != rawBmp) rawBmp.recycle()
                    cropped
                } finally {
                    img.close()
                }
            } finally {
                vd?.release()
                reader.close()
            }
        }.getOrNull()
    }

    /** #30: On-demand lightweight Camera2 single JPEG still snapshot (zero background battery drain). */
    @SuppressLint("MissingPermission")
    private suspend fun captureSingleCameraFrame(): Bitmap? {
        if (!cameraVisionEnabled) return null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val mgr = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
        val ids = runCatching { mgr.cameraIdList }.getOrDefault(emptyArray())
        val camId = ids.firstOrNull { id ->
            runCatching { mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }.getOrDefault(false)
        } ?: ids.firstOrNull() ?: return null

        return withTimeoutOrNull(3_200L) {
            suspendCancellableCoroutine { cont ->
                val thread = HandlerThread("cel-float-cam").apply { start() }
                val handler = Handler(thread.looper)
                val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
                var openedCamera: CameraDevice? = null
                var captureSession: CameraCaptureSession? = null

                fun cleanup() {
                    runCatching { captureSession?.close() }
                    runCatching { openedCamera?.close() }
                    runCatching { reader.close() }
                    runCatching { thread.quitSafely() }
                }

                cont.invokeOnCancellation { cleanup() }

                reader.setOnImageAvailableListener({ r ->
                    val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                    val bmp = try {
                        val buf = img.planes[0].buffer
                        val bytes = ByteArray(buf.remaining())
                        buf.get(bytes)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } catch (_: Exception) {
                        null
                    } finally {
                        img.close()
                    }
                    cleanup()
                    if (cont.isActive) cont.resume(bmp)
                }, handler)

                runCatching {
                    mgr.openCamera(
                        camId,
                        object : CameraDevice.StateCallback() {
                            @Suppress("DEPRECATION")
                            override fun onOpened(camera: CameraDevice) {
                                openedCamera = camera
                                runCatching {
                                    camera.createCaptureSession(
                                        listOf(reader.surface),
                                        object : CameraCaptureSession.StateCallback() {
                                            override fun onConfigured(session: CameraCaptureSession) {
                                                captureSession = session
                                                runCatching {
                                                    val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                                        addTarget(reader.surface)
                                                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                                    }
                                                    session.capture(req.build(), null, handler)
                                                }.onFailure {
                                                    cleanup()
                                                    if (cont.isActive) cont.resume(null)
                                                }
                                            }
                                            override fun onConfigureFailed(session: CameraCaptureSession) {
                                                cleanup()
                                                if (cont.isActive) cont.resume(null)
                                            }
                                        },
                                        handler,
                                    )
                                }.onFailure {
                                    cleanup()
                                    if (cont.isActive) cont.resume(null)
                                }
                            }
                            override fun onDisconnected(camera: CameraDevice) {
                                cleanup()
                                if (cont.isActive) cont.resume(null)
                            }
                            override fun onError(camera: CameraDevice, error: Int) {
                                cleanup()
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                        handler,
                    )
                }.onFailure {
                    cleanup()
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private fun saveScreenshotToAttachment(bmp: Bitmap?): String {
        if (bmp == null || bmp.isRecycled) return ""
        val dir = File(applicationContext.filesDir, "attachments").apply { mkdirs() }
        val file = File(dir, "float_screen_${System.currentTimeMillis()}.jpg")
        return runCatching {
            FileOutputStream(file).use { fos -> bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos) }
            file.absolutePath
        }.getOrDefault("")
    }

    private fun askCel(userText: String, retryBitmapOverride: Bitmap? = null) {
        val cleanedText = userText.trim()
        if (cleanedText.isEmpty()) return
        markUserInteraction()
        bubbleIsRetryAction = false

        if (!screenVisionEnabled && retryBitmapOverride == null && asksAboutScreen(cleanedText)) {
            // #15: Shizuku zero-prompt enable!
            if (shizukuBridge?.isConnected() == true || mediaProjection != null) {
                screenVisionEnabled = true
                updateScreenVisionChip()
            } else {
                pendingScreenQuestion = cleanedText
                showSpeechBubble("Tap Allow so I can see your screen - I'll answer right after!", autoHideMs = 6000L)
                AssistantConsentActivity.launchScreenVisionConsent(this)
                return
            }
        }

        isThinking = true
        faceView?.updateState(
            newMood = "thinking",
            isListening = false,
            isMicReady = false,
            expressionOverride = null,
            newRingMode = AssistantDotFaceView.RingMode.THINKING_PURPLE,
        )
        showSpeechBubble("Thinking...")

        activeAskJob?.cancel()
        activeAskJob = scope.launch {
            var screenBmp: Bitmap? = null
            try {
                val prefs = PreferencesStore(applicationContext).preferencesFlow.first()
                val dao = CelliumDatabase.getInstance(applicationContext).dao()
                val prov = dao.getProvider(prefs.activeProviderId)
                    ?: dao.getAllProviders().firstOrNull { it.protocol != "on_device" }
                    ?: ProviderPresets.defaultProfiles().first()
                val personas = dao.getAllPersonasOnce().map {
                    CustomPersona(it.id, it.name, it.iconKey, it.tagline, it.systemPrompt, it.accentHex)
                }
                // #9: Always respect active floating session persona or user's currently selected default persona!
                val existingFloatingId = floatingSessionId?.takeIf { dao.getSession(it) != null }
                val chosenSession = existingFloatingId?.let { dao.getSession(it) }
                val personaId = chosenSession?.personaId?.ifBlank { prefs.defaultPersonaId } ?: prefs.defaultPersonaId
                val persona = BuiltInPersonas.resolve(personaId, personas)
                val memories = dao.getAllMemoriesOnce()
                screenBmp = retryBitmapOverride ?: withContext(Dispatchers.IO) {
                    captureScreenFrameIfEnabled() ?: captureSingleCameraFrame()
                }

                val sid = existingFloatingId ?: UUID.randomUUID().toString().also { newSid ->
                    floatingSessionTitle = buildFloatingChatTitle(cleanedText, persona.name)
                    setFloatingSession(newSid, floatingSessionTitle, null)
                    dao.upsertSession(
                        SessionEntity(
                            id = newSid,
                            title = floatingSessionTitle,
                            personaId = persona.id,
                            providerId = prov.id,
                            modelName = prov.selectedModel,
                        )
                    )
                }
                val savedAttachmentPath = withContext(Dispatchers.IO) { saveScreenshotToAttachment(screenBmp) }
                val priorHistory = dao.getMessagesForSessionOnce(sid)
                val userMsgId = UUID.randomUUID().toString()
                dao.upsertMessage(
                    MessageEntity(
                        id = userMsgId,
                        sessionId = sid,
                        parentId = lastFloatingMsgId ?: priorHistory.lastOrNull()?.id,
                        role = "user",
                        content = cleanedText,
                        attachmentPath = savedAttachmentPath,
                        tokenEstimate = ProviderPresets.estimateTokens(cleanedText),
                    )
                )

                val shizukuReady = shizukuBridge?.isConnected() == true
                val sysPrompt = llmClient.buildSystemPrompt(
                    persona = persona,
                    memories = memories,
                    agentModeEnabled = false,
                    shizukuConnected = shizukuReady,
                    moodMethod = prefs.moodMethod,
                    contextConfig = ContextModifyConfig(
                        includePersona = true,
                        includeMemories = true,
                        includeIllumeInstructions = false,
                        includeAgentInstructions = false,
                        includeMoodInstructions = prefs.moodMethod == "inline_tag",
                    ),
                    includeDeviceActions = true,
                    extraInstruction = "[Floating Assistant] Reply naturally in 1 to 3 short spoken sentences with no markdown formatting. Remember earlier turns in this floating conversation. You are a POWERFUL floating agent, not a plain chat box: you have REAL native Android phone access via [DEVICE_ACTION] (open_app, find_files, set_alarm, set_timer, toggle_flashlight, set_volume, web_search, send_sms, make_call, open_url) - NEVER refuse phone/app/file requests; execute the appropriate [DEVICE_ACTION] immediately and keep chaining actions until the task is actually done." +
                        if (shizukuReady) " Shizuku is CONNECTED: you also have tap_screen, swipe_screen, key and shell access via [DEVICE_ACTION] when operating apps on screen. For multi-step tasks (open an app, read the screen, tap, confirm) call one action per step: after each action you receive a FRESH screenshot and the action result, so keep going instead of stopping after one step." else "" +
                        if (screenBmp != null) " A screenshot is attached. It has a magenta grid labelled x/y in pixels; tap_screen/swipe_screen take those pixel coordinates. Look at the actual screen before deciding." else "" +
                        if (screenVisionEnabled) " SCREEN SHARE IS ON: every spoken line must be about what is visible on the shared screen (describe it, act on it, confirm the result) instead of a generic/offline chat line." else "",
                )

                // 4m + #12 + #12b: Quiet agentic execution loop with RingMode + progressive retry expressions!
                val workingHistory = priorHistory.takeLast(14).toMutableList()
                var currentPrompt = cleanedText
                var currentBmp = screenBmp?.let { annotateForVision(it) }
                var finalRaw = ""
                val maxSteps = if (shizukuReady || screenVisionEnabled) 8 else 3
                // Keep every thought + action step so the chat transcript never loses info.
                val thoughtParts = mutableListOf<String>()
                val actionPillLabels = mutableListOf<String>()
                val actionDetails = mutableListOf<String>()
                val planNotes = mutableListOf<String>()

                for (step in 0 until maxSteps) {
                    val sb = StringBuilder()
                    val isUnlimitedRetries = prefs.maxAutoRetries < 0
                    val maxRetries = if (isUnlimitedRetries) Int.MAX_VALUE else prefs.maxAutoRetries.coerceIn(0, 999)
                    val retryMaxLabel = if (isUnlimitedRetries) "unlimited" else maxRetries.toString()
                    var attempt = 0
                    while (true) {
                        sb.clear()
                        try {
                            faceView?.setRingMode(AssistantDotFaceView.RingMode.THINKING_PURPLE)
                            llmClient.streamChat(
                                provider = prov,
                                systemPrompt = sysPrompt,
                                history = workingHistory,
                                userPrompt = currentPrompt,
                                imageBitmap = currentBmp,
                            ).collect { chunk ->
                                if (chunk.contentDelta.isNotEmpty()) {
                                    sb.append(chunk.contentDelta)
                                    val (_, clean) = ProviderPresets.parseThoughts(sb.toString())
                                    val (tagMood, _) = MoodDetector.extractInlineMoodTag(clean)
                                    if (tagMood != null) {
                                        faceView?.updateState(newMood = tagMood, newGender = prefs.avatarGender)
                                    }
                                }
                            }
                            break
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            if (!UniversalLlmClient.isRetryableError(e) || (!isUnlimitedRetries && attempt >= maxRetries)) throw e
                            attempt++
                            // #12b: Progressive emotional escalation during retries (Red velocity ring!)
                            val retryExpr = when (attempt) {
                                1 -> "Nervous"
                                2 -> "Sad"
                                3 -> "Crying"
                                else -> "Heavy Sobbing"
                            }
                            faceView?.updateState(
                                newMood = "worried",
                                newGender = prefs.avatarGender,
                                expressionOverride = retryExpr,
                                newRingMode = AssistantDotFaceView.RingMode.RETRYING_RED,
                            )
                            showSpeechBubble("Busy - retrying ($attempt/$retryMaxLabel)...")
                            delay((1200L * attempt).coerceAtMost(6000L))
                        }
                    }

                    val (thoughtStep, cleanStep) = ProviderPresets.parseThoughts(sb.toString())
                    if (thoughtStep.isNotBlank()) thoughtParts.add(thoughtStep.trim())
                    val actions = AndroidDeviceActions.extractActionPayloads(cleanStep)
                    val (webQuery, _) = UniversalLlmClient.extractWebSearchQuery(cleanStep)
                    if ((actions.isNotEmpty() || !webQuery.isNullOrBlank()) && step < maxSteps - 1) {
                        val proseStep = UniversalLlmClient.sanitizeVisibleReply(
                            AndroidDeviceActions.stripActionTags(cleanStep)
                        ).trim()
                        if (proseStep.isNotBlank()) planNotes.add(proseStep.take(900))
                        val resultBlock = buildString {
                            if (actions.isNotEmpty()) {
                                showSpeechBubble("Running action...")
                                faceView?.updateState(
                                    newMood = "working",
                                    newGender = prefs.avatarGender,
                                    expressionOverride = null,
                                    newRingMode = AssistantDotFaceView.RingMode.BUSY_ORANGE,
                                )
                                for (payload in actions.take(3)) {
                                    val res = AndroidDeviceActions.executePayload(
                                        context = applicationContext,
                                        rawPayload = payload,
                                        webTools = webTools,
                                        shizukuBridge = shizukuBridge,
                                    )
                                    appendLine("[DEVICE_ACTION_RESULT (${res.action}, success=${res.success})]: ${res.output}")
                                    actionPillLabels.add("${if (res.success) "Ran" else "Failed"}: ${res.action}")
                                    actionDetails.add(
                                        "• ${res.action} [${if (res.success) "OK" else "FAILED"}] " +
                                            "${payload.toString().replace(Regex("\\s+"), " ").take(220)} → ${res.output.take(600)}"
                                    )
                                }
                            }
                            if (!webQuery.isNullOrBlank()) {
                                showSpeechBubble("Searching web...")
                                faceView?.updateState(
                                    newMood = "curious",
                                    newGender = prefs.avatarGender,
                                    expressionOverride = null,
                                    newRingMode = AssistantDotFaceView.RingMode.BUSY_ORANGE,
                                )
                                val searchRes = webTools.searchWeb(webQuery, maxResults = 4)
                                val block = searchRes.fold(
                                    onSuccess = { items ->
                                        if (items.isEmpty()) "No web results for $webQuery."
                                        else items.joinToString("\n") { "${it.title}: ${it.snippet}" }
                                    },
                                    onFailure = { "Web search error: ${it.localizedMessage}" },
                                )
                                appendLine("[WEB_SEARCH_RESULT \"$webQuery\"]:\n$block")
                                actionPillLabels.add("Searched: $webQuery")
                                actionDetails.add("• Web search \"$webQuery\" → ${block.take(600)}")
                            }
                        }.trim()
                        workingHistory.add(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sid,
                                role = "user",
                                content = currentPrompt,
                            )
                        )
                        workingHistory.add(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sid,
                                role = "assistant",
                                content = cleanStep,
                            )
                        )
                        currentPrompt = "$resultBlock\nIf the task is not finished yet, emit the next [DEVICE_ACTION] (you get a fresh screenshot after each step). Otherwise give your concise natural spoken answer."
                        if (screenVisionEnabled) {
                            kotlinx.coroutines.delay(500L)
                            currentBmp = withContext(Dispatchers.IO) { captureScreenFrameDirect() }?.let { annotateForVision(it) }
                        } else {
                            currentBmp = null
                        }
                        faceView?.setRingMode(AssistantDotFaceView.RingMode.THINKING_PURPLE)
                        showSpeechBubble("Thinking...")
                    } else {
                        if (thoughtStep.isNotBlank()) thoughtParts.add(thoughtStep.trim())
                        finalRaw = UniversalLlmClient.sanitizeVisibleReply(cleanStep)
                        break
                    }
                }

                val (tagMood, finalBody) = MoodDetector.extractInlineMoodTag(finalRaw)
                val reply = UniversalLlmClient.sanitizeVisibleReply(finalBody.ifBlank { finalRaw }).ifBlank { "I'm right here!" }
                val mood = tagMood ?: MoodDetector.detectMood(reply)

                val mergedThought = thoughtParts
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString("\n\n")
                val mergedPreTool = buildString {
                    if (planNotes.isNotEmpty()) {
                        append(planNotes.joinToString("\n\n"))
                        append("\n\n")
                    }
                    if (actionDetails.isNotEmpty()) append(actionDetails.joinToString("\n"))
                }.trim()
                val encodedPills = if (actionPillLabels.isNotEmpty()) {
                    org.json.JSONArray(actionPillLabels).toString()
                } else ""
                val assistantMsgId = UUID.randomUUID().toString()
                lastFloatingMsgId = assistantMsgId
                persistFloatingSession()
                dao.upsertMessage(
                    MessageEntity(
                        id = assistantMsgId,
                        sessionId = sid,
                        parentId = userMsgId,
                        role = "assistant",
                        speakerLabel = persona.name,
                        content = reply,
                        thought = mergedThought,
                        preToolContent = mergedPreTool,
                        toolPillsJson = encodedPills,
                        mood = mood,
                        providerName = prov.name,
                        modelName = prov.selectedModel,
                        tokenEstimate = ProviderPresets.estimateTokens(reply + mergedThought + mergedPreTool),
                    )
                )
                dao.getSession(sid)?.let { s ->
                    val count = dao.getMessagesForSessionOnce(sid).size
                    dao.upsertSession(
                        s.copy(
                            activeLeafId = assistantMsgId,
                            messageCount = count,
                            lastMessagePreview = reply.take(140),
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    )
                }

                if (screenBmp != null && screenBmp !== lastFailedScreenBmp) {
                    screenBmp.recycle()
                }
                lastFailedPrompt = null
                lastFailedScreenBmp = null

                val holdMs = ExpressionDirector.holdDurationMsForMood(mood)
                replyMoodHoldUntilMs = SystemClock.uptimeMillis() + holdMs
                faceView?.updateState(
                    newMood = mood,
                    newGender = prefs.avatarGender,
                    expressionOverride = null,
                    newRingMode = AssistantDotFaceView.RingMode.IDLE,
                )
                moodRelaxRunnable?.let { mainHandler.removeCallbacks(it) }
                val relax = Runnable {
                    replyMoodHoldUntilMs = 0L
                    if (!isListening && !isThinking && !isTalking && !isDragging && !isAsleep && !isAngryHeld() && !isRelievedHeld()) {
                        faceView?.updateState(newMood = "idle", expressionOverride = null)
                    }
                }
                moodRelaxRunnable = relax
                mainHandler.postDelayed(relax, holdMs + 3_000L)

                // 4j & 4t: Hold text reveal until voice audio starts (or animated typewriter for Synth!)
                speakOut(
                    text = reply,
                    engine = prefs.liveTtsEngine,
                    voiceName = prefs.liveTtsVoiceName,
                    pitch = prefs.liveTtsPitch,
                    rate = prefs.liveTtsSpeechRate,
                    revealOnStart = true,
                )
            } catch (ce: CancellationException) {
                faceView?.setRingMode(AssistantDotFaceView.RingMode.IDLE)
            } catch (e: Exception) {
                // 4v: Preserve prompt & screenshot with tappable Retry bubble so message is never lost!
                lastFailedPrompt = cleanedText
                lastFailedScreenBmp = screenBmp
                bubbleIsRetryAction = true
                faceView?.updateState(
                    newMood = "error",
                    expressionOverride = null,
                    newRingMode = AssistantDotFaceView.RingMode.RETRYING_RED,
                )
                showSpeechBubble("Offline/Error: ${e.localizedMessage?.take(80) ?: "Couldn't reach AI"}\nTap to Retry")
            } finally {
                isThinking = false
                lastInteractionMs = SystemClock.uptimeMillis()
            }
        }
    }

    private fun speakOut(
        text: String,
        engine: String,
        voiceName: String,
        pitch: Float,
        rate: Float,
        revealOnStart: Boolean,
    ) {
        if (!::celliumTts.isInitialized) {
            if (revealOnStart) showSpeechBubble(text)
            return
        }
        val isSynth = engine.equals(CelliumTtsEngine.ENGINE_SYNTH, ignoreCase = true)
        if (revealOnStart) {
            if (!isSynth) showSpeechBubble("Preparing voice...") else showSpeechBubble("")
        }
        celliumTts.speak(
            rawText = text,
            engine = engine,
            voiceName = voiceName,
            pitch = pitch.coerceIn(0.25f, 2.50f),
            speechRate = rate.coerceIn(0.50f, 2.20f),
            onStart = {
                isTalking = true
                mainHandler.post {
                    faceView?.updateState(isTalking = true)
                    if (revealOnStart && !isSynth) {
                        showSpeechBubble(text)
                    }
                }
            },
            onSynthCharProgress = if (isSynth && revealOnStart) { count ->
                showSpeechBubble(text.take(count))
            } else null,
            onComplete = {
                isTalking = false
                lastInteractionMs = SystemClock.uptimeMillis()
                mainHandler.post {
                    faceView?.updateState(isTalking = false)
                    if (revealOnStart) showSpeechBubble(text)
                    if (handsFreeEnabled && !isThinking && !isListening && !isDragging && !barVisible) {
                        scheduleAutoListen(550L)
                    }
                }
            },
        )
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        hideSideMenu()
        hideChatPicker()
        hideAbyssDismissZone()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        _isRunning.value = false
        mainHandler.removeCallbacks(idleTickerRunnable)
        autoHideBubbleRunnable?.let { mainHandler.removeCallbacks(it) }
        calmDownRunnable?.let { mainHandler.removeCallbacks(it) }
        relievedResetRunnable?.let { mainHandler.removeCallbacks(it) }
        moodRelaxRunnable?.let { mainHandler.removeCallbacks(it) }
        rearmAutoListenRunnable?.let { mainHandler.removeCallbacks(it) }
        studioObserverJob?.cancel()
        screenPeekJob?.cancel()
        cancelListening()
        activeAskJob?.cancel()
        llmClient.cancelActiveRequests()
        hideSideMenu()
        hideChatPicker()
        hidePinPromptOverlay()
        hideAbyssDismissZone()
        removeBottomChatBar()
        faceContainer?.let { runCatching { wm.removeViewImmediate(it) }.onFailure { _ -> runCatching { wm.removeView(it) } } }
        bubbleStackContainer?.let { runCatching { wm.removeViewImmediate(it) }.onFailure { _ -> runCatching { wm.removeView(it) } } }
        if (unlockReceiverRegistered) {
            runCatching { unregisterReceiver(unlockWakeReceiver) }
            unlockReceiverRegistered = false
        }
        runCatching { speechRecognizer?.destroy() }
        runCatching { shizukuBridge?.unregisterListeners() }
        shizukuBridge = null
        if (::celliumTts.isInitialized) runCatching { celliumTts.release() }
        if (::soundEngine.isInitialized) runCatching { soundEngine.release() }
        runCatching { mediaProjection?.stop() }
        WakeWordService.markMicHolderActive(false)
        WakeWordService.setPaused(this, false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "CelSuite.HenryJayz.Cellium.FLOAT_STOP"
        private const val ACTION_SET_PROJECTION = "CelSuite.HenryJayz.Cellium.FLOAT_PROJECTION"
        private const val EXTRA_AUTO_LISTEN = "auto_listen"
        private const val EXTRA_HANDS_FREE = "hands_free"
        private const val EXTRA_SCREEN_VISION = "screen_vision"
        private const val EXTRA_SESSION_ID = "session_id"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(
            context: Context,
            autoListen: Boolean = false,
            enableHandsFree: Boolean = false,
            requestScreenVision: Boolean = false,
            sessionId: String? = null,
        ) {
            val intent = Intent(context, FloatingCelOverlayService::class.java).apply {
                putExtra(EXTRA_AUTO_LISTEN, autoListen)
                putExtra(EXTRA_HANDS_FREE, enableHandsFree)
                putExtra(EXTRA_SCREEN_VISION, requestScreenVision)
                if (!sessionId.isNullOrBlank()) putExtra(EXTRA_SESSION_ID, sessionId)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                runCatching { context.startService(intent) }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, FloatingCelOverlayService::class.java)) }
        }

        fun supplyMediaProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, FloatingCelOverlayService::class.java).apply {
                action = ACTION_SET_PROJECTION
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                runCatching { context.startService(intent) }
            }
        }
    }
}
