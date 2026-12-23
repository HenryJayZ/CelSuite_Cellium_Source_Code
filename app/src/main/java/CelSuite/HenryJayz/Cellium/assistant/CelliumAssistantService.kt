package CelSuite.HenryJayz.Cellium.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.animation.DecelerateInterpolator
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import CelSuite.HenryJayz.Cellium.MainActivity
import CelSuite.HenryJayz.Cellium.R
import CelSuite.HenryJayz.Cellium.ai.ProviderPresets
import CelSuite.HenryJayz.Cellium.ai.UniversalLlmClient
import CelSuite.HenryJayz.Cellium.ai.WebToolsClient
import CelSuite.HenryJayz.Cellium.avatar.ExpressionDirector
import CelSuite.HenryJayz.Cellium.avatar.MoodDetector
import CelSuite.HenryJayz.Cellium.core.CelliumSoundEngine
import CelSuite.HenryJayz.Cellium.core.CelliumSttEngine
import CelSuite.HenryJayz.Cellium.core.CelliumTtsEngine
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/**
 * Required companion RecognitionService declared in voice_interaction_service.xml so Android 14/15/16
 * VoiceInteractionManagerService keeps Cellium locked as the Default Digital Assistant instead of
 * resetting to "None".
 */
class CelliumRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}

/**
 * Default Digital Assistant Service for Android (Gemini replacement).
 * Registered via Settings -> Apps -> Default Apps -> Digital Assistant App -> Cellium.
 * Also hosts openWakeWord ("Okay Cel") natively with ZERO foreground notification whenever active.
 */
class CelliumVoiceInteractionService : VoiceInteractionService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var prefsJob: Job? = null

    override fun onReady() {
        super.onReady()
        activeServiceRef = java.lang.ref.WeakReference(this)
        _isBoundAsDefaultAssistant.value = true
        DevLogBuffer.add("INFO", "Assistant", "CelliumVoiceInteractionService ready (bound as Default Assistant).")
        observeWakeWordPref()
    }

    private fun observeWakeWordPref() {
        prefsJob?.cancel()
        prefsJob = serviceScope.launch {
            PreferencesStore(applicationContext).preferencesFlow.collectLatest { p ->
                val hasMic = ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (p.wakeWordEnabled && hasMic) {
                    // Always run openWakeWord inside foreground microphone WakeWordService so Android 11-16 delivers live PCM!
                    WakeWordService.start(applicationContext)
                } else {
                    WakeWordService.stop(applicationContext)
                }
            }
        }
    }

    internal fun startNativeWakeWordInternal() {
        WakeWordService.start(applicationContext)
    }

    internal fun stopNativeWakeWordInternal() {
        // No-op: WakeWordService owns the foreground AudioRecord lifecycle.
    }

    override fun onShutdown() {
        prefsJob?.cancel()
        prefsJob = null
        if (activeServiceRef?.get() === this) {
            activeServiceRef = null
            _isBoundAsDefaultAssistant.value = false
        }
        serviceScope.cancel()
        super.onShutdown()
    }

    override fun onLaunchVoiceAssistFromKeyguard() {
        runCatching {
            showSession(
                Bundle().apply { putBoolean("from_keyguard", true) },
                VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT,
            )
        }
    }

    companion object {
        @Volatile
        private var activeServiceRef: java.lang.ref.WeakReference<CelliumVoiceInteractionService>? = null

        private val _isBoundAsDefaultAssistant = MutableStateFlow(false)
        val isBoundFlow: StateFlow<Boolean> = _isBoundAsDefaultAssistant.asStateFlow()

        fun isBoundAsDefaultAssistant(): Boolean = activeServiceRef?.get() != null

        fun syncWakeWordState(context: Context) {
            val svc = activeServiceRef?.get() ?: return
            svc.serviceScope.launch {
                val p = PreferencesStore(context.applicationContext).preferencesFlow.first()
                if (p.wakeWordEnabled) WakeWordService.start(context.applicationContext)
                else WakeWordService.stop(context.applicationContext)
            }
        }

        fun stopNativeWakeWord() {
            activeServiceRef?.get()?.stopNativeWakeWordInternal()
        }

        fun requestShowSession(fromEarpiece: Boolean = false): Boolean {
            val svc = activeServiceRef?.get() ?: return false
            return runCatching {
                val args = Bundle().apply { putBoolean("from_earpiece", fromEarpiece) }
                svc.showSession(
                    args,
                    VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT,
                )
                true
            }.onFailure { err ->
                DevLogBuffer.add("WARN", "Assistant", "showSession failed: ${err.localizedMessage}")
            }.getOrDefault(false)
        }
    }
}

class CelliumVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        DevLogBuffer.add("INFO", "Assistant", "CelliumVoiceInteractionSessionService creating new session.")
        return CelliumVoiceInteractionSession(this)
    }
}

/**
 * Always-on Gemini-style multi-region circle-to-crop overlay:
 * - Drawing is ALWAYS active when a screenshot is captured (no Circle toggle button needed).
 * - Each stroke crops that exact region from the screenshot (never triggers STT or auto-send!).
 * - Supports multiple circled regions with persistent glowing selection boxes on screen.
 */
private class ScreenCropOverlayView(
    context: Context,
    private val onDrawingStarted: () -> Unit,
    private val onRegionCropped: (RectF) -> Unit,
    private val onBackgroundTapped: () -> Unit,
) : View(context) {

    var drawEnabled: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    // Normalized crop rectangles (0..1) corresponding to each circled area
    private val committedRegions = ArrayList<RectF>()
    private var activeStroke: ArrayList<Pair<Float, Float>>? = null
    private var downRawX = 0f
    private var downRawY = 0f
    private var movedBeyondTap = false
    private val drawPath = Path()
    private val boxRect = RectF()

    private val outerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(120, 168, 85, 247)
    }
    private val midGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(215, 56, 189, 248)
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(245, 248, 244, 255)
    }
    private val regionFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(38, 56, 189, 248)
    }
    private val regionStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.argb(215, 125, 211, 252)
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(225, 168, 85, 247)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    fun setRegions(regions: List<RectF>) {
        committedRegions.clear()
        committedRegions.addAll(regions)
        invalidate()
    }

    fun clearAll() {
        committedRegions.clear()
        activeStroke = null
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val nx = (event.x / w).coerceIn(0f, 1f)
        val ny = (event.y / h).coerceIn(0f, 1f)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.x
                downRawY = event.y
                movedBeyondTap = false
                if (drawEnabled) {
                    activeStroke = ArrayList<Pair<Float, Float>>(32).apply { add(nx to ny) }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!movedBeyondTap && (abs(event.x - downRawX) > 18f || abs(event.y - downRawY) > 18f)) {
                    movedBeyondTap = true
                    if (drawEnabled) onDrawingStarted()
                }
                if (drawEnabled && movedBeyondTap) {
                    activeStroke?.add(nx to ny)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val stroke = activeStroke
                activeStroke = null
                if (!movedBeyondTap) {
                    onBackgroundTapped()
                } else if (drawEnabled && stroke != null && stroke.size >= 3) {
                    var minX = 1f
                    var minY = 1f
                    var maxX = 0f
                    var maxY = 0f
                    for ((px, py) in stroke) {
                        if (px < minX) minX = px
                        if (py < minY) minY = py
                        if (px > maxX) maxX = px
                        if (py > maxY) maxY = py
                    }
                    // Add gentle 2.5% padding so cropped content isn't cut tight at the edges
                    val padX = 0.025f
                    val padY = 0.018f
                    val left = (minX - padX).coerceIn(0f, 0.96f)
                    val top = (minY - padY).coerceIn(0f, 0.96f)
                    val right = (maxX + padX).coerceIn(left + 0.04f, 1f)
                    val bottom = (maxY + padY).coerceIn(top + 0.04f, 1f)
                    if ((right - left) * w >= 32f && (bottom - top) * h >= 32f) {
                        onRegionCropped(RectF(left, top, right, bottom))
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeStroke = null
                invalidate()
                return true
            }
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 4f || h <= 4f) return

        // Draw committed cropped regions with numbered badges
        committedRegions.forEachIndexed { idx, r ->
            boxRect.set(r.left * w, r.top * h, r.right * w, r.bottom * h)
            canvas.drawRoundRect(boxRect, 22f, 22f, regionFillPaint)
            canvas.drawRoundRect(boxRect, 22f, 22f, regionStrokePaint)
            val badgeCx = (boxRect.left + 22f).coerceIn(22f, w - 22f)
            val badgeCy = (boxRect.top + 22f).coerceIn(22f, h - 22f)
            canvas.drawCircle(badgeCx, badgeCy, 18f, badgeBgPaint)
            canvas.drawText("${idx + 1}", badgeCx, badgeCy + 10f, badgeTextPaint)
        }

        // Draw active freehand glowing stroke
        val pts = activeStroke ?: return
        if (pts.isEmpty()) return
        val baseStroke = (minOf(w, h) * 0.011f).coerceIn(6f, 14f)
        outerGlowPaint.strokeWidth = baseStroke * 2.5f
        midGlowPaint.strokeWidth = baseStroke * 1.35f
        corePaint.strokeWidth = baseStroke * 0.50f

        drawPath.reset()
        drawPath.moveTo(pts[0].first * w, pts[0].second * h)
        if (pts.size == 1) {
            drawPath.lineTo(pts[0].first * w + 1f, pts[0].second * h + 1f)
        } else {
            for (i in 1 until pts.size) {
                val prev = pts[i - 1]
                val curr = pts[i]
                drawPath.quadTo(
                    prev.first * w,
                    prev.second * h,
                    (prev.first + curr.first) * 0.5f * w,
                    (prev.second + curr.second) * 0.5f * h,
                )
            }
            val last = pts.last()
            drawPath.lineTo(last.first * w, last.second * h)
        }
        canvas.drawPath(drawPath, outerGlowPaint)
        canvas.drawPath(drawPath, midGlowPaint)
        canvas.drawPath(drawPath, corePaint)
    }
}

private data class CroppedSelection(
    val id: String = UUID.randomUUID().toString(),
    val normRect: RectF,
    val bitmap: Bitmap,
)

/**
 * #16: Native sweeping purple velocity glow frame around the Popup Assistant input pill.
 * Runs a lightweight 30 FPS sweep only while active (listening/thinking) for zero idle battery drain.
 */
private class VelocityGlowPillFrame(context: Context) : FrameLayout(context) {
    private var glowActive = false
    private val startMs = SystemClock.uptimeMillis()
    private val sweepMatrix = Matrix()
    private val rect = RectF()
    private var cachedWidth = -1
    private var cachedHeight = -1
    private var sweepShader: SweepGradient? = null
    private val handler = Handler(Looper.getMainLooper())
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!glowActive) return
            invalidate()
            handler.postDelayed(this, 32L)
        }
    }

    init {
        setWillNotDraw(false)
    }

    fun setGlowActive(active: Boolean) {
        if (glowActive == active) return
        glowActive = active
        handler.removeCallbacks(tick)
        if (active) {
            handler.post(tick)
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!glowActive) return
        val w = width
        val h = height
        if (w <= 4 || h <= 4) return
        if (w != cachedWidth || h != cachedHeight || sweepShader == null) {
            cachedWidth = w
            cachedHeight = h
            sweepShader = SweepGradient(
                w * 0.5f,
                h * 0.5f,
                intArrayOf(
                    Color.argb(40, 168, 85, 247),
                    Color.argb(235, 192, 132, 252),
                    Color.argb(255, 232, 121, 249),
                    Color.argb(180, 139, 92, 246),
                    Color.argb(40, 168, 85, 247),
                ),
                floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1f),
            )
        }
        val deg = ((SystemClock.uptimeMillis() - startMs) * 0.22f) % 360f
        sweepMatrix.setRotate(deg, w * 0.5f, h * 0.5f)
        sweepShader?.setLocalMatrix(sweepMatrix)

        val d = resources.displayMetrics.density
        val radius = 26f * d
        rect.set(2f * d, 2f * d, w - 2f * d, h - 2f * d)
        outerPaint.shader = sweepShader
        outerPaint.strokeWidth = 5.5f * d
        outerPaint.alpha = 115
        canvas.drawRoundRect(rect, radius, radius, outerPaint)

        strokePaint.shader = sweepShader
        strokePaint.strokeWidth = 2.4f * d
        strokePaint.alpha = 250
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
    }
}

/**
 * #32: Crisp rotated `><` SVG-style vector glyph for minimizing the Popup Assistant to a compact orb.
 */
private class MinimizeGlyphView(context: Context) : View(context) {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.parseColor("#E9D5FF")
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 4f || h <= 4f) return
        val cx = w * 0.5f
        val cy = h * 0.5f
        val s = minOf(w, h) * 0.28f
        strokePaint.strokeWidth = (minOf(w, h) * 0.085f).coerceIn(2.6f, 5.5f)

        canvas.save()
        // Rotate 45 degrees so `><` points inward diagonally like a modern minimize collapse glyph
        canvas.rotate(-45f, cx, cy)
        path.reset()
        // Left chevron `>` pointing right toward center
        path.moveTo(cx - s * 1.15f, cy - s * 0.72f)
        path.lineTo(cx - s * 0.22f, cy)
        path.lineTo(cx - s * 1.15f, cy + s * 0.72f)
        // Right chevron `<` pointing left toward center
        path.moveTo(cx + s * 1.15f, cy - s * 0.72f)
        path.lineTo(cx + s * 0.22f, cy)
        path.lineTo(cx + s * 1.15f, cy + s * 0.72f)
        canvas.drawPath(path, strokePaint)
        canvas.restore()
    }
}

/**
 * #24: Interactive Freehand Pen Markup Canvas for drawing highlights/arrows directly onto
 * captured screenshots or cropped regions before sending to the AI.
 */
private class BitmapMarkupCanvasView(
    context: Context,
    private val sourceBitmap: Bitmap,
) : View(context) {
    private data class StrokeItem(
        val points: MutableList<Pair<Float, Float>>,
        val color: Int,
        val widthNorm: Float,
    )

    var penColor: Int = Color.parseColor("#EF4444")
    var penWidthNorm: Float = 0.012f
    private val strokes = ArrayList<StrokeItem>()
    private var currentStroke: StrokeItem? = null
    private val drawRect = RectF()
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun undo() {
        if (strokes.isNotEmpty()) {
            strokes.removeAt(strokes.lastIndex)
            invalidate()
        }
    }

    fun clear() {
        strokes.clear()
        currentStroke = null
        invalidate()
    }

    private fun computeDrawRect() {
        val vw = width.toFloat().coerceAtLeast(1f)
        val vh = height.toFloat().coerceAtLeast(1f)
        val bw = sourceBitmap.width.toFloat().coerceAtLeast(1f)
        val bh = sourceBitmap.height.toFloat().coerceAtLeast(1f)
        val scale = minOf(vw / bw, vh / bh)
        val dw = bw * scale
        val dh = bh * scale
        val left = (vw - dw) * 0.5f
        val top = (vh - dh) * 0.5f
        drawRect.set(left, top, left + dw, top + dh)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        computeDrawRect()
        if (drawRect.width() <= 2f || drawRect.height() <= 2f) return false
        val nx = ((event.x - drawRect.left) / drawRect.width()).coerceIn(0f, 1f)
        val ny = ((event.y - drawRect.top) / drawRect.height()).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val item = StrokeItem(mutableListOf(nx to ny), penColor, penWidthNorm)
                currentStroke = item
                strokes.add(item)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                currentStroke?.points?.add(nx to ny)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                currentStroke = null
                invalidate()
                return true
            }
        }
        return false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sourceBitmap.isRecycled) return
        computeDrawRect()
        canvas.drawBitmap(sourceBitmap, null, drawRect, null)
        val baseDim = minOf(drawRect.width(), drawRect.height())
        for (st in strokes) {
            if (st.points.isEmpty()) continue
            paint.color = st.color
            paint.strokeWidth = (st.widthNorm * baseDim).coerceIn(4f, 22f)
            path.reset()
            val p0 = st.points[0]
            path.moveTo(drawRect.left + p0.first * drawRect.width(), drawRect.top + p0.second * drawRect.height())
            if (st.points.size == 1) {
                path.lineTo(drawRect.left + p0.first * drawRect.width() + 1f, drawRect.top + p0.second * drawRect.height() + 1f)
            } else {
                for (i in 1 until st.points.size) {
                    val prev = st.points[i - 1]
                    val curr = st.points[i]
                    path.quadTo(
                        drawRect.left + prev.first * drawRect.width(),
                        drawRect.top + prev.second * drawRect.height(),
                        drawRect.left + (prev.first + curr.first) * 0.5f * drawRect.width(),
                        drawRect.top + (prev.second + curr.second) * 0.5f * drawRect.height(),
                    )
                }
                val last = st.points.last()
                path.lineTo(drawRect.left + last.first * drawRect.width(), drawRect.top + last.second * drawRect.height())
            }
            canvas.drawPath(path, paint)
        }
    }

    fun exportAnnotatedBitmap(): Bitmap {
        val out = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val bw = out.width.toFloat()
        val bh = out.height.toFloat()
        val baseDim = minOf(bw, bh)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val pt = Path()
        for (st in strokes) {
            if (st.points.isEmpty()) continue
            p.color = st.color
            p.strokeWidth = (st.widthNorm * baseDim).coerceIn(4f, 26f)
            pt.reset()
            pt.moveTo(st.points[0].first * bw, st.points[0].second * bh)
            if (st.points.size == 1) {
                pt.lineTo(st.points[0].first * bw + 1f, st.points[0].second * bh + 1f)
            } else {
                for (i in 1 until st.points.size) {
                    val prev = st.points[i - 1]
                    val curr = st.points[i]
                    pt.quadTo(
                        prev.first * bw,
                        prev.second * bh,
                        (prev.first + curr.first) * 0.5f * bw,
                        (prev.second + curr.second) * 0.5f * bh,
                    )
                }
                val last = st.points.last()
                pt.lineTo(last.first * bw, last.second * bh)
            }
            c.drawPath(pt, p)
        }
        return out
    }
}

/**
 * Gemini-style transparent Assistant overlay right over the current app (v2611.26.1):
 * - 4a-4f: Drawing ALWAYS ON (no Circle button); drawing cancels STT, crops cleanly to multi-crop
 *   thumbnail strip above input box, unselects full screenshot by default, NEVER auto-sends.
 * - 4g: Plays user's selected/custom start-up sound (22 presets + custom audio).
 * - 4h/4n: Cancels ALL in-flight generation, STT & TTS immediately on close/hide/Go Live.
 * - 4i: Typing in input bar immediately cancels listening and shows Send button; hands-free hides Send.
 * - 4j: Clear stage labels + holds reply text reveal until voice audio is ready (or typewriter for Synth).
 * - 4k: Saves attached screenshots/crops to disk in MessageEntity.attachmentPath + filters "." STT noise.
 * - 4m: Quiet AndroidDeviceActions agentic loop (time, apps, alarm, timer, flashlight, volume, etc.).
 * - 4r/4s/4t/4v: Active persona, quick chat switcher, Live/Floating voice profile (incl. Synth), and Retry on error.
 */
class CelliumVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val llmClient = UniversalLlmClient()
    private val webTools = WebToolsClient()
    private var moodRelaxRunnable: Runnable? = null
    private var handsFreeRearmRunnable: Runnable? = null
    private var lastMiniInsetsSyncMs = 0L

    private fun ensureScope(): CoroutineScope {
        if (!scope.coroutineContext[Job]?.isActive.let { it == true }) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        }
        return scope
    }

    // Themed context prevents EditText/Material crashes when VoiceInteractionSession passes a raw Service context
    private val uiContext: Context by lazy {
        ContextThemeWrapper(context, R.style.Theme_Cellium_AssistantSession)
    }
    private var rootContainer: FrameLayout? = null
    private var celRowContainer: LinearLayout? = null
    private var bottomColContainer: LinearLayout? = null
    private var pillGlowFrame: VelocityGlowPillFrame? = null
    private var minimizeBtnContainer: View? = null
    private var minimizedOrbContainer: FrameLayout? = null
    private var minimizedFaceView: AssistantDotFaceView? = null
    private var markupOverlayHost: FrameLayout? = null

    private var faceView: AssistantDotFaceView? = null
    private var speechBubble: TextView? = null
    private var screenChip: TextView? = null
    private var clearCropsChip: TextView? = null
    private var chatSwitchChip: TextView? = null
    private var sendBtnView: TextView? = null
    private var drawOverlay: ScreenCropOverlayView? = null
    private var previewStripScroll: HorizontalScrollView? = null
    private var previewStripRow: LinearLayout? = null
    private var chatPickerOverlay: FrameLayout? = null
    private var inputEdit: EditText? = null

    private var capturedScreenshot: Bitmap? = null
    private var autoAttachScreenshotPref = true
    private var includeScreenVision = true
    private val croppedRegions = ArrayList<CroppedSelection>()

    private var speechRecognizer: SpeechRecognizer? = null
    private var showListenRunnable: Runnable? = null
    private var deviceSilenceFlushJob: Job? = null
    private val deviceSpeechBuffer = StringBuilder()
    private var deviceLatestPartial: String = ""
    private var sttLaunchJob: Job? = null
    private var cloudSttJob: Job? = null
    private var askJob: Job? = null

    private lateinit var soundEngine: CelliumSoundEngine
    private lateinit var celliumTts: CelliumTtsEngine
    private lateinit var celliumStt: CelliumSttEngine
    private var shizukuBridge: ShizukuBridge? = null

    private var isListening = false
    private var voiceAiFilterEnabled = true
    private var isTypingMode = false
    private var usedKeyboardThisTurn = false
    private var isVisible = false
    private var isMinimized = false
    private var assistSessionId: String? = null
    private var lastMessageId: String? = null

    // Retry state for offline / network failures (#4v)
    private var lastFailedPrompt: String? = null
    private var lastFailedImages: List<Bitmap> = emptyList()
    private var bubbleIsRetryAction = false

    private fun dp(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, uiContext.resources.displayMetrics
    ).toInt()

    override fun onCreate() {
        super.onCreate()
        runCatching { setTheme(R.style.Theme_Cellium_AssistantSession) }
        runCatching {
            soundEngine = CelliumSoundEngine(context.applicationContext)
            celliumTts = CelliumTtsEngine(context.applicationContext, sharedSoundEngine = soundEngine)
            celliumStt = CelliumSttEngine(context.applicationContext)
            shizukuBridge = ShizukuBridge(context.applicationContext).also { it.registerListeners() }
        }.onFailure { err ->
            DevLogBuffer.add("ERROR", "Assistant", "Session audio init error: ${err.localizedMessage}")
        }
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        setUiEnabled(true)
        setKeepAwake(true)
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        outInsets.contentInsets.set(0, 0, 0, 0)
        if (isMinimized) {
            val orb = minimizedOrbContainer
            val loc = IntArray(2)
            if (orb != null && orb.width > 0 && orb.height > 0) {
                orb.getLocationInWindow(loc)
                val pad = dp(6f)
                outInsets.touchableRegion.set(
                    (loc[0] - pad).coerceAtLeast(0),
                    (loc[1] - pad).coerceAtLeast(0),
                    loc[0] + orb.width + pad,
                    loc[1] + orb.height + pad,
                )
            } else {
                val dm = uiContext.resources.displayMetrics
                val sz = dp(72f)
                val left = (dm.widthPixels - sz - dp(12f)).coerceAtLeast(0)
                val top = ((dm.heightPixels - sz) / 2).coerceAtLeast(0)
                outInsets.touchableRegion.set(left, top, left + sz, top + sz)
            }
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        } else {
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_FRAME
        }
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        super.onHandleScreenshot(screenshot)
        capturedScreenshot = screenshot
        mainHandler.post {
            if (croppedRegions.isEmpty()) {
                includeScreenVision = autoAttachScreenshotPref && screenshot != null
            }
            drawOverlay?.drawEnabled = screenshot != null
            screenChip?.apply {
                visibility = if (screenshot != null) View.VISIBLE else View.GONE
                updateScreenChipAppearance()
            }
            rebuildAttachmentPreviewStrip()
        }
    }

    private fun configureSessionWindow() {
        runCatching {
            window?.window?.apply {
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
        }
    }

    override fun onCreateContentView(): View {
        configureSessionWindow()
        val root = FrameLayout(uiContext).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.argb(95, 4, 3, 10))
        }
        rootContainer = root

        // Always-on Gemini-style multi-region circle-to-crop overlay
        val overlay = ScreenCropOverlayView(
            context = uiContext,
            onDrawingStarted = {
                // 4b: Drawing NEVER transcribes - immediately cancel any active/pending STT
                cancelListeningQuietly()
            },
            onRegionCropped = { normRect ->
                handleNewCircledCrop(normRect)
            },
            onBackgroundTapped = {
                if (chatPickerOverlay?.visibility == View.VISIBLE) {
                    chatPickerOverlay?.visibility = View.GONE
                } else {
                    hide()
                }
            },
        )
        drawOverlay = overlay
        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        )

        val celRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { /* consume */ }
        }
        celRowContainer = celRow

        val faceSize = dp(92f)
        val face = AssistantDotFaceView(uiContext).apply {
            layoutParams = LinearLayout.LayoutParams(faceSize, faceSize)
        }
        faceView = face

        val bubble = TextView(uiContext).apply {
            text = "Circle anything on screen, speak, or type below."
            setTextColor(Color.parseColor("#F5F0FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            maxWidth = dp(242f)
            background = GradientDrawable().apply {
                setColor(Color.argb(238, 16, 12, 30))
                cornerRadius = dp(18f).toFloat()
                setStroke(dp(1f), Color.argb(185, 192, 132, 252))
            }
            setOnClickListener {
                if (bubbleIsRetryAction && !lastFailedPrompt.isNullOrBlank()) {
                    val retryPrompt = lastFailedPrompt!!
                    val retryImgs = lastFailedImages
                    bubbleIsRetryAction = false
                    askCel(retryPrompt, explicitBitmaps = retryImgs)
                } else {
                    visibility = View.GONE
                }
            }
        }
        speechBubble = bubble

        celRow.addView(face)
        celRow.addView(
            bubble,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(10f) }
        )

        val baseCelBottomMargin = dp(186f)
        val celLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            leftMargin = dp(16f)
            bottomMargin = baseCelBottomMargin
        }

        var downX = 0f
        var downY = 0f
        var startTx = 0f
        var startTy = 0f
        var dragged = false
        face.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startTx = celRow.translationX
                    startTy = celRow.translationY
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > dp(6f) || abs(dy) > dp(6f)) dragged = true
                    celRow.translationX = startTx + dx
                    celRow.translationY = startTy + dy
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        if (isListening) stopListeningForSubmit() else startListening()
                    }
                    true
                }
                else -> false
            }
        }
        root.addView(celRow, celLp)

        val baseBottomPad = dp(18f)
        val bottomCol = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(6f), dp(14f), baseBottomPad)
            setOnClickListener { /* consume */ }
        }
        bottomColContainer = bottomCol

        // #6: Gemini-style swipe-up handle -> opens exact active conversation in main Chat tab!
        var handleDownY = 0f
        var handleTriggered = false
        val swipeHandleRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4f), 0, dp(6f))
            addView(
                View(uiContext).apply {
                    background = GradientDrawable().apply {
                        setColor(Color.argb(175, 192, 132, 252))
                        cornerRadius = dp(3f).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(44f), dp(4.5f))
                }
            )
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playOpen()
                openActiveSessionInMainChat()
            }
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        handleDownY = ev.rawY
                        handleTriggered = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!handleTriggered && (handleDownY - ev.rawY) > dp(44f)) {
                            handleTriggered = true
                            if (::soundEngine.isInitialized) soundEngine.playOpen()
                            openActiveSessionInMainChat()
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!handleTriggered && abs(handleDownY - ev.rawY) < dp(12f)) {
                            if (::soundEngine.isInitialized) soundEngine.playOpen()
                            openActiveSessionInMainChat()
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        bottomCol.addView(
            swipeHandleRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        )

        // 4e & 4f: Cropped / Screenshot Thumbnail Preview Strip above chat box!
        val stripRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        previewStripRow = stripRow
        val stripScroll = HorizontalScrollView(uiContext).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(stripRow)
        }
        previewStripScroll = stripScroll
        bottomCol.addView(
            stripScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8f) }
        )

        val chipRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }

        fun chipBg(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(14f).toFloat()
            setStroke(dp(1f), stroke)
        }

        val sChip = TextView(uiContext).apply {
            text = "Full Screen: ON"
            setTextColor(Color.parseColor("#D8B4FE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            background = chipBg(Color.argb(215, 28, 18, 48), Color.argb(165, 192, 132, 252))
            visibility = if (capturedScreenshot != null) View.VISIBLE else View.GONE
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playClick()
                includeScreenVision = !includeScreenVision
                updateScreenChipAppearance()
                rebuildAttachmentPreviewStrip()
            }
        }
        screenChip = sChip

        val clrChip = TextView(uiContext).apply {
            text = "Clear Crops"
            setTextColor(Color.parseColor("#FCA5A5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(9f), dp(6f), dp(9f), dp(6f))
            background = chipBg(Color.argb(215, 56, 16, 24), Color.argb(175, 248, 113, 113))
            visibility = View.GONE
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playClick()
                clearAllCrops()
            }
        }
        clearCropsChip = clrChip

        // 4s: Quick chat switcher chip
        val chatChip = TextView(uiContext).apply {
            text = "Chat: New"
            setTextColor(Color.parseColor("#93C5FD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            background = chipBg(Color.argb(215, 16, 30, 56), Color.argb(175, 96, 165, 250))
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playClick()
                cancelListeningQuietly()
                openChatPickerOverlay()
            }
        }
        chatSwitchChip = chatChip

        val liveChip = TextView(uiContext).apply {
            text = "Go Live"
            setTextColor(Color.parseColor("#34D399"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(11f), dp(6f), dp(11f), dp(6f))
            background = chipBg(Color.argb(220, 10, 46, 36), Color.argb(185, 52, 211, 153))
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playOpen()
                // 4n: Immediately abort all pop-up work BEFORE launching Floating Cel!
                cancelAllActiveWork()
                if (Settings.canDrawOverlays(context)) {
                    FloatingCelOverlayService.start(
                        context = context.applicationContext,
                        autoListen = false,
                        enableHandsFree = true,
                        requestScreenVision = includeScreenVision,
                    )
                    hide()
                } else {
                    showBubble("Grant 'Display over other apps' so Cel can float live!")
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { startAssistantActivity(permIntent) }.onFailure {
                        runCatching { context.startActivity(permIntent) }
                    }
                }
            }
        }

        val openChatChip = TextView(uiContext).apply {
            text = "Open Chat"
            setTextColor(Color.parseColor("#E9D5FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            background = chipBg(Color.argb(220, 44, 22, 74), Color.argb(185, 192, 132, 252))
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playOpen()
                openActiveSessionInMainChat()
            }
        }

        val chipLp = {
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { rightMargin = dp(7f) }
        }
        chipRow.addView(sChip, chipLp())
        chipRow.addView(clrChip, chipLp())
        chipRow.addView(chatChip, chipLp())
        chipRow.addView(openChatChip, chipLp())
        chipRow.addView(liveChip, chipLp())

        val chipScroll = HorizontalScrollView(uiContext).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        bottomCol.addView(
            chipScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8f) }
        )

        val pillHost = VelocityGlowPillFrame(uiContext).apply {
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
        }
        pillGlowFrame = pillHost

        val pill = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(10f), dp(8f))
            background = GradientDrawable().apply {
                setColor(Color.argb(242, 14, 10, 26))
                cornerRadius = dp(26f).toFloat()
                setStroke(dp(1.2f), Color.argb(190, 192, 132, 252))
            }
        }

        val micBtn = TextView(uiContext).apply {
            text = "Mic"
            setTextColor(Color.parseColor("#C084FC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playClick()
                isTypingMode = false
                usedKeyboardThisTurn = false
                if (isListening) stopListeningForSubmit() else startListening()
            }
        }

        val sendBtn = TextView(uiContext).apply {
            text = "Send"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#A855F7"))
                cornerRadius = dp(18f).toFloat()
            }
            visibility = View.GONE
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playSend()
                val q = inputEdit?.text?.toString()?.trim().orEmpty()
                if (q.isNotEmpty()) {
                    inputEdit?.setText("")
                    isTypingMode = false
                    usedKeyboardThisTurn = true
                    visibility = View.GONE
                    askCel(q)
                }
            }
        }
        sendBtnView = sendBtn

        val edit = EditText(uiContext).apply {
            hint = "Circle screen, speak, or type..."
            setHintTextColor(Color.parseColor("#8A80A4"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            background = null
            // #2b: Multiline paragraphs + normal keyboard Enter/New-Line (Send button sends!)
            isSingleLine = false
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    // 4i & #16: Focusing text box immediately stops listening & disables voice loop for this turn
                    isTypingMode = true
                    usedKeyboardThisTurn = true
                    cancelListeningQuietly()
                    hideListeningBubbleIfShowing()
                    sendBtnView?.visibility = View.VISIBLE
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val hasText = !s.isNullOrBlank()
                    if (hasText) {
                        // 4i & #16: Typing cancels voice listening and clears listening indicator
                        isTypingMode = true
                        usedKeyboardThisTurn = true
                        cancelListeningQuietly()
                        hideListeningBubbleIfShowing()
                        sendBtnView?.visibility = View.VISIBLE
                    } else if (!isFocused) {
                        sendBtnView?.visibility = View.GONE
                    }
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        inputEdit = edit

        pill.addView(micBtn)
        pill.addView(edit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        pill.addView(sendBtn)
        pillHost.addView(
            pill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
        )
        bottomCol.addView(pillHost)

        root.addView(
            bottomCol,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            )
        )

        // #32: Top-right rotated `><` Minimize button (keeps active conversation/job running while shrunk!)
        val minBtn = FrameLayout(uiContext).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(220, 20, 14, 38))
                shape = GradientDrawable.OVAL
                setStroke(dp(1.2f), Color.argb(185, 192, 132, 252))
            }
            addView(
                MinimizeGlyphView(uiContext),
                FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER),
            )
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playClick()
                setMinimized(true)
            }
        }
        minimizeBtnContainer = minBtn
        root.addView(
            minBtn,
            FrameLayout.LayoutParams(dp(42f), dp(42f), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(44f)
                rightMargin = dp(16f)
            }
        )

        // #32: Compact draggable mini Cel orb shown while Popup Assistant is minimized
        val miniFace = AssistantDotFaceView(uiContext)
        minimizedFaceView = miniFace
        val miniOrb = FrameLayout(uiContext).apply {
            visibility = View.GONE
            addView(miniFace, FrameLayout.LayoutParams(dp(64f), dp(64f)))
        }
        var miniDownX = 0f
        var miniDownY = 0f
        var miniStartTx = 0f
        var miniStartTy = 0f
        var miniDragged = false
        miniOrb.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    miniDownX = ev.rawX
                    miniDownY = ev.rawY
                    miniStartTx = v.translationX
                    miniStartTy = v.translationY
                    miniDragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - miniDownX
                    val dy = ev.rawY - miniDownY
                    if (abs(dx) > dp(6f) || abs(dy) > dp(6f)) miniDragged = true
                    v.translationX = miniStartTx + dx
                    v.translationY = miniStartTy + dy
                    val nowMs = SystemClock.uptimeMillis()
                    if (nowMs - lastMiniInsetsSyncMs > 48L) {
                        lastMiniInsetsSyncMs = nowMs
                        rootContainer?.requestLayout()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!miniDragged) {
                        if (::soundEngine.isInitialized) soundEngine.playOpen()
                        setMinimized(false)
                    } else {
                        rootContainer?.requestLayout()
                    }
                    true
                }
                else -> false
            }
        }
        minimizedOrbContainer = miniOrb
        root.addView(
            miniOrb,
            FrameLayout.LayoutParams(dp(64f), dp(64f), Gravity.CENTER_VERTICAL or Gravity.END).apply {
                rightMargin = dp(14f)
            }
        )

        // Overlay chat picker container (#4s)
        val pickerHost = FrameLayout(uiContext).apply {
            setBackgroundColor(Color.argb(180, 6, 4, 14))
            visibility = View.GONE
            setOnClickListener { visibility = View.GONE }
        }
        chatPickerOverlay = pickerHost
        root.addView(
            pickerHost,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        )

        // #24: Full-screen Pen Markup overlay host
        val markupHost = FrameLayout(uiContext).apply {
            setBackgroundColor(Color.argb(236, 8, 6, 16))
            visibility = View.GONE
            setOnClickListener { /* consume */ }
        }
        markupOverlayHost = markupHost
        root.addView(
            markupHost,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        )

        // WindowInsets listener: sits cleanly above 3-button nav bar & rises with IME
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bottomInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val nav = insets.getInsets(WindowInsets.Type.systemBars()).bottom
                val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                maxOf(nav, ime)
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            bottomCol.setPadding(dp(14f), dp(8f), dp(14f), baseBottomPad + bottomInset)
            (celRow.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.bottomMargin = baseCelBottomMargin + bottomInset
                celRow.layoutParams = lp
            }
            insets
        }
        root.requestApplyInsets()

        return root
    }

    private fun updateScreenChipAppearance() {
        screenChip?.apply {
            text = if (includeScreenVision) "Full Screen: ON" else "Full Screen: OFF"
            setTextColor(if (includeScreenVision) Color.parseColor("#D8B4FE") else Color.parseColor("#9A90B0"))
        }
    }

    private fun openActiveSessionInMainChat() {
        val sid = assistSessionId
        cancelAllActiveWork()
        val intent = Intent(context.applicationContext, MainActivity::class.java).apply {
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
        // Use startAssistantActivity first so Android 14/15/16 BAL restrictions never block opening Cel!
        runCatching { startAssistantActivity(intent) }.onFailure {
            runCatching { context.startActivity(intent) }
        }
        hide()
    }

    private fun handleNewCircledCrop(normRect: RectF) {
        val src = capturedScreenshot ?: return
        val x = (normRect.left * src.width).toInt().coerceIn(0, (src.width - 2).coerceAtLeast(0))
        val y = (normRect.top * src.height).toInt().coerceIn(0, (src.height - 2).coerceAtLeast(0))
        val w = ((normRect.width()) * src.width).toInt().coerceIn(2, src.width - x)
        val h = ((normRect.height()) * src.height).toInt().coerceIn(2, src.height - y)
        val cropped = runCatching { Bitmap.createBitmap(src, x, y, w, h) }.getOrNull() ?: return

        soundEngine.playPop()
        // 4c: First circled crop automatically unselects full screenshot so ONLY crops upload unless re-enabled
        if (croppedRegions.isEmpty()) {
            includeScreenVision = false
            updateScreenChipAppearance()
        }
        if (croppedRegions.size >= 5) {
            val removed = croppedRegions.removeAt(0)
            if (!removed.bitmap.isRecycled) removed.bitmap.recycle()
        }
        croppedRegions.add(CroppedSelection(normRect = normRect, bitmap = cropped))
        drawOverlay?.setRegions(croppedRegions.map { it.normRect })
        clearCropsChip?.visibility = View.VISIBLE
        rebuildAttachmentPreviewStrip()
        // 4d: NEVER auto-send! Inform user cleanly and wait for voice or text.
        showBubble("Cropped ${croppedRegions.size} spot${if (croppedRegions.size > 1) "s" else ""}. Circle more, tap Mic, or type!")
    }

    private fun clearAllCrops() {
        croppedRegions.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
        croppedRegions.clear()
        drawOverlay?.clearAll()
        clearCropsChip?.visibility = View.GONE
        rebuildAttachmentPreviewStrip()
    }

    private fun hideListeningBubbleIfShowing() {
        val txt = speechBubble?.text?.toString().orEmpty()
        if (txt.equals("Listening...", ignoreCase = true) || txt.equals("Starting mic...", ignoreCase = true)) {
            speechBubble?.visibility = View.GONE
        }
    }

    private fun setMinimized(minimize: Boolean) {
        isMinimized = minimize
        mainHandler.post {
            runCatching {
                window?.window?.let { win ->
                    if (minimize) {
                        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                        win.addFlags(
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                        )
                    } else {
                        win.clearFlags(
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                        )
                    }
                }
            }
            rootContainer?.setBackgroundColor(
                if (minimize) Color.TRANSPARENT else Color.argb(95, 4, 3, 10)
            )
            drawOverlay?.visibility = if (minimize) View.GONE else View.VISIBLE
            celRowContainer?.visibility = if (minimize) View.GONE else View.VISIBLE
            bottomColContainer?.visibility = if (minimize) View.GONE else View.VISIBLE
            minimizeBtnContainer?.visibility = if (minimize) View.GONE else View.VISIBLE
            if (minimize) {
                chatPickerOverlay?.visibility = View.GONE
                markupOverlayHost?.visibility = View.GONE
                val thinkingActive = askJob?.isActive == true
                minimizedFaceView?.updateState(
                    newMood = if (thinkingActive) "thinking" else "idle",
                    newRingMode = if (thinkingActive) AssistantDotFaceView.RingMode.THINKING_PURPLE else AssistantDotFaceView.RingMode.IDLE,
                )
            } else {
                minimizedOrbContainer?.translationX = 0f
                minimizedOrbContainer?.translationY = 0f
            }
            minimizedOrbContainer?.visibility = if (minimize) View.VISIBLE else View.GONE
            // Force VoiceInteractionSession to recompute touchableInsets immediately so underlying apps are touchable!
            rootContainer?.requestLayout()
            rootContainer?.invalidate()
            mainHandler.postDelayed({ rootContainer?.requestLayout() }, 60L)
        }
    }

    private fun openBitmapMarkupOverlay(
        source: Bitmap,
        title: String,
        onSaved: (Bitmap) -> Unit,
    ) {
        val host = markupOverlayHost ?: return
        cancelListeningQuietly()
        host.removeAllViews()

        val canvasView = BitmapMarkupCanvasView(uiContext, source)
        val col = LinearLayout(uiContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(42f), dp(14f), dp(22f))
        }

        // Top toolbar: Title + Undo + Clear + Cancel + Save
        val topBar = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(
            TextView(uiContext).apply {
                text = "Mark up: $title"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        fun toolBtn(label: String, bg: Int, fg: Int = Color.WHITE, onTap: () -> Unit): TextView =
            TextView(uiContext).apply {
                text = label
                setTextColor(fg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
                background = GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(12f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { leftMargin = dp(6f) }
                setOnClickListener {
                    if (::soundEngine.isInitialized) soundEngine.playClick()
                    onTap()
                }
            }
        topBar.addView(toolBtn("Undo", Color.argb(180, 44, 34, 72)) { canvasView.undo() })
        topBar.addView(toolBtn("Clear", Color.argb(180, 74, 24, 36), Color.parseColor("#FCA5A5")) { canvasView.clear() })
        topBar.addView(toolBtn("Cancel", Color.argb(180, 36, 30, 56)) { host.visibility = View.GONE })
        topBar.addView(toolBtn("Save", Color.parseColor("#A855F7")) {
            val annotated = canvasView.exportAnnotatedBitmap()
            host.visibility = View.GONE
            onSaved(annotated)
        })
        col.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10f)
        })

        col.addView(canvasView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Color swatches row
        val palette = listOf(
            Color.parseColor("#EF4444"),
            Color.parseColor("#C084FC"),
            Color.parseColor("#FACC15"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#34D399"),
            Color.WHITE,
        )
        val colorRow = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, dp(4f))
        }
        val swatchViews = ArrayList<View>()
        fun refreshSwatches(selectedColor: Int) {
            swatchViews.forEachIndexed { idx, v ->
                val c = palette[idx]
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(if (c == selectedColor) dp(3f) else dp(1f), if (c == selectedColor) Color.WHITE else Color.argb(140, 255, 255, 255))
                }
            }
        }
        palette.forEach { color ->
            val v = View(uiContext).apply {
                layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply {
                    leftMargin = dp(7f)
                    rightMargin = dp(7f)
                }
                setOnClickListener {
                    canvasView.penColor = color
                    refreshSwatches(color)
                }
            }
            swatchViews.add(v)
            colorRow.addView(v)
        }
        refreshSwatches(canvasView.penColor)
        col.addView(colorRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        host.addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        host.visibility = View.VISIBLE
    }

    private fun rebuildAttachmentPreviewStrip() {
        mainHandler.post {
            val row = previewStripRow ?: return@post
            val scroll = previewStripScroll ?: return@post
            row.removeAllViews()

            val fullBmp = if (includeScreenVision) capturedScreenshot else null
            if (fullBmp != null && !fullBmp.isRecycled) {
                row.addView(
                    buildThumbCard(
                        bitmap = fullBmp,
                        label = "Full · Edit",
                        accentColor = Color.parseColor("#C084FC"),
                        onTapMarkup = {
                            openBitmapMarkupOverlay(fullBmp, "Full Screen") { annotated ->
                                capturedScreenshot = annotated
                                rebuildAttachmentPreviewStrip()
                                showBubble("Marked up full screenshot! Speak or type your question.")
                            }
                        },
                        onRemove = {
                            includeScreenVision = false
                            updateScreenChipAppearance()
                            rebuildAttachmentPreviewStrip()
                        },
                    )
                )
            }
            croppedRegions.forEachIndexed { idx, sel ->
                if (!sel.bitmap.isRecycled) {
                    row.addView(
                        buildThumbCard(
                            bitmap = sel.bitmap,
                            label = "Crop #${idx + 1}",
                            accentColor = Color.parseColor("#38BDF8"),
                            onTapMarkup = {
                                openBitmapMarkupOverlay(sel.bitmap, "Crop #${idx + 1}") { annotated ->
                                    if (idx in croppedRegions.indices) {
                                        val old = croppedRegions[idx]
                                        croppedRegions[idx] = old.copy(bitmap = annotated)
                                        if (!old.bitmap.isRecycled && old.bitmap !== annotated) old.bitmap.recycle()
                                        rebuildAttachmentPreviewStrip()
                                        showBubble("Marked up Crop #${idx + 1}! Speak or type your question.")
                                    }
                                }
                            },
                            onRemove = {
                                if (idx in croppedRegions.indices) {
                                    val target = croppedRegions.removeAt(idx)
                                    if (!target.bitmap.isRecycled) target.bitmap.recycle()
                                    drawOverlay?.setRegions(croppedRegions.map { it.normRect })
                                    clearCropsChip?.visibility = if (croppedRegions.isNotEmpty()) View.VISIBLE else View.GONE
                                    rebuildAttachmentPreviewStrip()
                                }
                            },
                        )
                    )
                }
            }
            val hasStrip = row.childCount > 0
            scroll.visibility = if (hasStrip) View.VISIBLE else View.GONE
            // #23: Smoothly slide Cel down into the reclaimed vertical space when preview strip is hidden
            celRowContainer?.animate()
                ?.translationY(if (hasStrip) 0f else dp(72f).toFloat())
                ?.setDuration(240L)
                ?.setInterpolator(DecelerateInterpolator())
                ?.start()
        }
    }

    private fun buildThumbCard(
        bitmap: Bitmap,
        label: String,
        accentColor: Int,
        onTapMarkup: () -> Unit,
        onRemove: () -> Unit,
    ): View {
        val card = FrameLayout(uiContext).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 16, 12, 30))
                cornerRadius = dp(12f).toFloat()
                setStroke(dp(1.2f), accentColor)
            }
            layoutParams = LinearLayout.LayoutParams(dp(74f), dp(74f)).apply {
                rightMargin = dp(8f)
            }
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playClick()
                onTapMarkup()
            }
        }
        val img = ImageView(uiContext).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        card.addView(img, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val tag = TextView(uiContext).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setBackgroundColor(Color.argb(180, 10, 8, 20))
            setPadding(dp(4f), dp(1f), dp(4f), dp(1f))
            gravity = Gravity.CENTER
        }
        card.addView(
            tag,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            )
        )

        val closeX = TextView(uiContext).apply {
            text = "×"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.argb(225, 220, 38, 38))
                shape = GradientDrawable.OVAL
            }
            setOnClickListener {
                if (::soundEngine.isInitialized) soundEngine.playClick()
                onRemove()
            }
        }
        card.addView(
            closeX,
            FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(2f)
                rightMargin = dp(2f)
            }
        )
        return card
    }

    private fun openChatPickerOverlay() {
        val host = chatPickerOverlay ?: return
        scope.launch {
            val dao = CelliumDatabase.getInstance(context.applicationContext).dao()
            val sessions = withContext(Dispatchers.IO) {
                dao.getAllSessionsOnce().filter { !it.isArena && !it.isLocked }.take(12)
            }
            host.removeAllViews()
            val card = LinearLayout(uiContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
                background = GradientDrawable().apply {
                    setColor(Color.argb(248, 16, 12, 30))
                    cornerRadius = dp(22f).toFloat()
                    setStroke(dp(1.2f), Color.argb(190, 192, 132, 252))
                }
                setOnClickListener { /* consume */ }
            }
            card.addView(TextView(uiContext).apply {
                text = "Switch Active Chat"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setPadding(0, 0, 0, dp(10f))
            })

            fun makeRow(label: String, sub: String, selected: Boolean, onTap: () -> Unit): View = LinearLayout(uiContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                background = GradientDrawable().apply {
                    setColor(if (selected) Color.argb(135, 92, 42, 160) else Color.argb(110, 34, 24, 58))
                    cornerRadius = dp(12f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(6f) }
                addView(TextView(uiContext).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    maxLines = 1
                })
                if (sub.isNotBlank()) {
                    addView(TextView(uiContext).apply {
                        text = sub
                        setTextColor(Color.parseColor("#B8AED0"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        maxLines = 1
                    })
                }
                setOnClickListener {
                    if (::soundEngine.isInitialized) soundEngine.playClick()
                    onTap()
                    host.visibility = View.GONE
                }
            }

            val listCol = LinearLayout(uiContext).apply { orientation = LinearLayout.VERTICAL }
            listCol.addView(
                makeRow("+ New Assistant Chat", "Start a fresh thread", assistSessionId == null) {
                    assistSessionId = null
                    lastMessageId = null
                    chatSwitchChip?.text = "Chat: New"
                }
            )
            sessions.forEach { s ->
                listCol.addView(
                    makeRow(
                        label = s.title.ifBlank { "Untitled Chat" },
                        sub = s.lastMessagePreview.take(48).ifBlank { "${s.messageCount} messages" },
                        selected = assistSessionId == s.id,
                    ) {
                        assistSessionId = s.id
                        lastMessageId = s.activeLeafId
                        chatSwitchChip?.text = "Chat: ${s.title.take(12)}"
                    }
                )
            }
            val scroller = ScrollView(uiContext).apply {
                addView(listCol)
            }
            card.addView(scroller, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(300f)))
            host.addView(
                card,
                FrameLayout.LayoutParams(dp(300f), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            )
            host.visibility = View.VISIBLE
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        DevLogBuffer.add("INFO", "Assistant", "CelliumVoiceInteractionSession onShow (flags=$showFlags, appFg=${MainActivity.isForeground})")

        // #9: Holding Home while already inside Cellium jumps straight to Live Mode instead of popping up over itself!
        val fromEarpiece = args?.getBoolean("from_earpiece", false) == true
        if (MainActivity.isForeground && !fromEarpiece) {
            val liveIntent = Intent(context.applicationContext, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP,
                )
                putExtra(MainActivity.EXTRA_OPEN_LIVE_TAB, true)
            }
            runCatching { startAssistantActivity(liveIntent) }.onFailure {
                runCatching { context.startActivity(liveIntent) }
            }
            hide()
            return
        }

        val activeScope = ensureScope()
        configureSessionWindow()
        setMinimized(false)
        rootContainer?.visibility = View.VISIBLE
        rootContainer?.requestLayout()
        WakeWordService.markMicHolderActive(true)
        WakeWordService.setPaused(context.applicationContext, true)
        isVisible = true
        isTypingMode = false
        usedKeyboardThisTurn = false
        bubbleIsRetryAction = false
        clearAllCrops()
        drawOverlay?.drawEnabled = capturedScreenshot != null
        sendBtnView?.visibility = View.GONE
        inputEdit?.setText("")

        activeScope.launch {
            runCatching {
                val prefs = PreferencesStore(context.applicationContext).preferencesFlow.first()
                // #37: Respect user's auto-attach screenshot preference
                autoAttachScreenshotPref = prefs.assistantAutoAttachScreenshot
                includeScreenVision = prefs.assistantAutoAttachScreenshot && capturedScreenshot != null
                mainHandler.post {
                    updateScreenChipAppearance()
                    rebuildAttachmentPreviewStrip()
                }
                if (::soundEngine.isInitialized) {
                    soundEngine.enabled = prefs.soundsEnabled
                    soundEngine.hapticsEnabled = prefs.hapticsEnabled
                    soundEngine.masterVolume = prefs.sfxVolume
                    soundEngine.startupSoundId = prefs.startupSoundId
                    soundEngine.startupSoundCustomPath = prefs.startupSoundCustomPath
                    soundEngine.startupSoundShuffleEnabled = prefs.startupSoundShuffleEnabled
                    soundEngine.startupSoundExcludedIds = prefs.startupSoundExcludedIds
                    soundEngine.deletedStartupSoundIds = prefs.deletedStartupSoundIds
                    soundEngine.playAssistantSummon()
                }
                faceView?.updateState(newGender = prefs.avatarGender, newMood = "happy")
                minimizedFaceView?.updateState(newGender = prefs.avatarGender, newMood = "happy")
            }
        }

        showListenRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (isVisible && !isTypingMode && croppedRegions.isEmpty()) {
                startListening()
            }
        }
        showListenRunnable = r
        mainHandler.postDelayed(r, 420L)
    }

    private fun cancelAllActiveWork() {
        showListenRunnable?.let { mainHandler.removeCallbacks(it) }
        showListenRunnable = null
        moodRelaxRunnable?.let { mainHandler.removeCallbacks(it) }
        moodRelaxRunnable = null
        handsFreeRearmRunnable?.let { mainHandler.removeCallbacks(it) }
        handsFreeRearmRunnable = null
        cancelListeningQuietly()
        askJob?.cancel()
        askJob = null
        llmClient.cancelActiveRequests()
        if (::celliumTts.isInitialized) celliumTts.stop()
        pillGlowFrame?.setGlowActive(false)
        faceView?.updateState(
            isListening = false,
            isMicReady = false,
            isTalking = false,
            newRingMode = AssistantDotFaceView.RingMode.IDLE,
        )
        minimizedFaceView?.updateState(
            isListening = false,
            isMicReady = false,
            isTalking = false,
            newRingMode = AssistantDotFaceView.RingMode.IDLE,
        )
    }

    override fun onHide() {
        isVisible = false
        isMinimized = false
        rootContainer?.visibility = View.GONE
        // 4h: Closing Cel IMMEDIATELY aborts any background LLM / STT / TTS work!
        cancelAllActiveWork()
        WakeWordService.markMicHolderActive(false)
        WakeWordService.setPaused(context.applicationContext, false)
        super.onHide()
    }

    override fun onDestroy() {
        isVisible = false
        isMinimized = false
        cancelAllActiveWork()
        WakeWordService.markMicHolderActive(false)
        WakeWordService.setPaused(context.applicationContext, false)
        clearAllCrops()
        runCatching { speechRecognizer?.destroy() }
        runCatching { shizukuBridge?.unregisterListeners() }
        shizukuBridge = null
        if (::celliumTts.isInitialized) runCatching { celliumTts.release() }
        if (::soundEngine.isInitialized) runCatching { soundEngine.release() }
        scope.cancel()
        super.onDestroy()
    }

    private fun cancelListeningQuietly() {
        showListenRunnable?.let { mainHandler.removeCallbacks(it) }
        showListenRunnable = null
        deviceSilenceFlushJob?.cancel()
        deviceSilenceFlushJob = null
        deviceSpeechBuffer.clear()
        isListening = false
        sttLaunchJob?.cancel()
        sttLaunchJob = null
        cloudSttJob?.cancel()
        cloudSttJob = null
        if (::celliumStt.isInitialized) celliumStt.cancelRecording()
        WakeWordService.markMicHolderActive(false)
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            if (askJob?.isActive != true) {
                pillGlowFrame?.setGlowActive(false)
            }
            faceView?.updateState(
                isListening = false,
                isMicReady = false,
                newRingMode = if (askJob?.isActive == true) AssistantDotFaceView.RingMode.THINKING_PURPLE else AssistantDotFaceView.RingMode.IDLE,
            )
        }
    }

    private fun stopListeningForSubmit() {
        deviceSilenceFlushJob?.cancel()
        deviceSilenceFlushJob = null
        val buffered = deviceSpeechBuffer.toString().trim()
        if (buffered.isNotEmpty()) {
            deviceSpeechBuffer.clear()
            isListening = false
            mainHandler.post {
                runCatching { speechRecognizer?.cancel() }
                faceView?.updateState(isListening = false, isMicReady = false)
            }
            askCel(buffered)
            return
        }
        isListening = false
        if (::celliumStt.isInitialized) celliumStt.requestStopRecording()
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            faceView?.updateState(isListening = false, isMicReady = false)
        }
    }

    private fun startListening() {
        if (!isVisible) return
        if (ContextCompat.checkSelfPermission(context.applicationContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showBubble("Grant Microphone permission in Cel to speak, or type below.")
            return
        }
        if (::celliumTts.isInitialized) celliumTts.stop()
        cancelListeningQuietly()
        isListening = true
        bubbleIsRetryAction = false
        WakeWordService.markMicHolderActive(true)
        WakeWordService.setPaused(context.applicationContext, true)
        pillGlowFrame?.setGlowActive(true)
        faceView?.updateState(
            newMood = "listening",
            isListening = true,
            isMicReady = false,
            newRingMode = AssistantDotFaceView.RingMode.LISTENING_GREEN,
        )
        showBubble("Starting mic...")

        sttLaunchJob = ensureScope().launch {
            val appCtx = context.applicationContext
            val prefs = PreferencesStore(appCtx).preferencesFlow.first()
            if (!isListening || !isVisible || isTypingMode) return@launch
            voiceAiFilterEnabled = prefs.voiceAiFilterEnabled
            val sttEngineId = prefs.sttEngine
            if (sttEngineId != CelliumSttEngine.ENGINE_DEVICE) {
                val opt = CelliumSttEngine.ALL_ENGINES.firstOrNull { it.id == sttEngineId }
                val providers = withContext(Dispatchers.IO) { CelliumDatabase.getInstance(appCtx).dao().getAllProviders() }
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
                cloudSttJob = ensureScope().launch {
                    val res = celliumStt.recordAndTranscribe(
                        engineId = sttEngineId,
                        apiKey = apiKey,
                        modelOverride = prefs.sttModel,
                        preSpeechTimeoutMs = 60_000L,
                        silenceAutoStopMs = 2_500L,
                        keepListeningOnBlank = true,
                        onReadyForSpeech = {
                            mainHandler.post {
                                if (isListening && isVisible && !isTypingMode) {
                                    faceView?.updateState(
                                        newMood = "listening",
                                        isListening = true,
                                        isMicReady = true,
                                        newRingMode = AssistantDotFaceView.RingMode.LISTENING_GREEN,
                                    )
                                    showBubble("Listening...")
                                }
                            }
                        },
                        onTranscribing = {
                            mainHandler.post {
                                if (isVisible && !isTypingMode) {
                                    isListening = false
                                    faceView?.updateState(
                                        newMood = "thinking",
                                        isListening = false,
                                        isMicReady = false,
                                        newRingMode = AssistantDotFaceView.RingMode.THINKING_PURPLE,
                                    )
                                    showBubble("Transcribing...")
                                }
                            }
                        },
                    )
                    isListening = false
                    WakeWordService.markMicHolderActive(false)
                    if (!isVisible || isTypingMode) return@launch
                    res.onSuccess { rawTxt ->
                        val cleaned = CelliumSttEngine.sanitizeTranscript(rawTxt)
                        if (cleaned.isNotBlank()) {
                            if (!voiceAiFilterEnabled) {
                                askCel(cleaned)
                            } else {
                                ensureScope().launch {
                                    val approved = VoiceTranscriptGate.approve(appCtx, cleaned)
                                    if (!isVisible || isTypingMode) return@launch
                                    if (approved) {
                                        askCel(cleaned)
                                    } else {
                                        mainHandler.postDelayed({
                                            if (isVisible && !isTypingMode && askJob?.isActive != true) startListening()
                                        }, 220L)
                                    }
                                }
                            }
                        } else {
                            // #21: Never nag "Didn't catch that" - silently stay armed until real speech or close!
                            mainHandler.postDelayed({
                                if (isVisible && !isTypingMode && askJob?.isActive != true) {
                                    startListening()
                                }
                            }, 220L)
                        }
                    }.onFailure {
                        // #21: Silent re-arm on timeout/no-speech instead of nagging
                        mainHandler.postDelayed({
                            if (isVisible && !isTypingMode && askJob?.isActive != true) {
                                startListening()
                            }
                        }, 360L)
                    }
                }
            } else {
                startDeviceSpeechRecognizer()
            }
        }
    }

    private fun buildDeviceSpeechIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 60_000L)
    }

    private fun scheduleDeviceUtteranceFlush() {
        deviceSilenceFlushJob?.cancel()
        deviceSilenceFlushJob = ensureScope().launch {
            delay(2_200L)
            if (!isVisible || isTypingMode) return@launch
            val combined = buildString {
                val base = deviceSpeechBuffer.toString().trim()
                if (base.isNotEmpty()) append(base)
                val tail = deviceLatestPartial.trim()
                if (tail.isNotEmpty() && !base.endsWith(tail, ignoreCase = true)) {
                    if (isNotEmpty()) append(' ')
                    append(tail)
                }
            }.trim()
            deviceSpeechBuffer.clear()
            deviceLatestPartial = ""
            isListening = false
            runCatching { speechRecognizer?.cancel() }
            if (combined.isNotEmpty()) {
                if (!voiceAiFilterEnabled) {
                    askCel(combined)
                } else {
                    ensureScope().launch {
                        val approved = VoiceTranscriptGate.approve(context.applicationContext, combined)
                        if (!isVisible || isTypingMode) return@launch
                        if (approved) {
                            askCel(combined)
                        } else if (isVisible && !isTypingMode) {
                            startDeviceSpeechRecognizer()
                        }
                    }
                }
            } else if (isVisible && !isTypingMode) {
                startDeviceSpeechRecognizer()
            }
        }
    }

    private fun startDeviceSpeechRecognizer() {
        mainHandler.post {
            if (!isVisible || isTypingMode) return@post
            runCatching {
                speechRecognizer?.destroy()
                val sr = CelliumSttEngine.createBestDeviceSpeechRecognizer(uiContext)
                    ?: throw IllegalStateException("No speech recognition service available")
                speechRecognizer = sr
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        mainHandler.post {
                            if (isListening && isVisible && !isTypingMode) {
                                faceView?.updateState(
                                    newMood = "listening",
                                    isListening = true,
                                    isMicReady = true,
                                    newRingMode = AssistantDotFaceView.RingMode.LISTENING_GREEN,
                                )
                                if (deviceSpeechBuffer.isEmpty()) showBubble("Listening...")
                            }
                        }
                    }
                    override fun onBeginningOfSpeech() {
                        // User resumed speaking during the 2.2s breath grace window - cancel pending flush!
                        deviceSilenceFlushJob?.cancel()
                        deviceSilenceFlushJob = null
                    }
                    private var ambientRmsDb = 2.5f
                    override fun onRmsChanged(rmsdB: Float) {
                        val isModulated = (rmsdB - ambientRmsDb) > 2.4f && rmsdB > 2.2f
                        if (isModulated && deviceSilenceFlushJob != null && (deviceSpeechBuffer.isNotEmpty() || deviceLatestPartial.isNotBlank())) {
                            scheduleDeviceUtteranceFlush()
                        } else if (!isModulated) {
                            ambientRmsDb = ambientRmsDb * 0.88f + rmsdB.coerceIn(-2f, 18f) * 0.12f
                        }
                    }
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() {
                        if (isVisible && !isTypingMode && deviceSpeechBuffer.isEmpty() && deviceLatestPartial.isBlank()) {
                            faceView?.updateState(newMood = "listening", isListening = true, isMicReady = true)
                        }
                    }
                    override fun onError(error: Int) {
                        if (!isVisible || isTypingMode || !isListening) return
                        if (deviceSpeechBuffer.isNotEmpty() || deviceLatestPartial.isNotBlank()) {
                            if (deviceSilenceFlushJob?.isActive != true) scheduleDeviceUtteranceFlush()
                            return
                        }
                        // #21: Silently re-arm on silence/no-match instead of giving up or nagging!
                        val retryable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        if (retryable) {
                            mainHandler.postDelayed({
                                if (isVisible && !isTypingMode && isListening) {
                                    runCatching { speechRecognizer?.startListening(buildDeviceSpeechIntent()) }
                                }
                            }, 240L)
                        } else {
                            isListening = false
                            pillGlowFrame?.setGlowActive(false)
                            faceView?.updateState(
                                newMood = "idle",
                                isListening = false,
                                isMicReady = false,
                                newRingMode = AssistantDotFaceView.RingMode.IDLE,
                            )
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        if (!isVisible || isTypingMode || !isListening) return
                        val raw = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        val cleaned = CelliumSttEngine.sanitizeTranscript(raw).ifBlank { deviceLatestPartial }
                        deviceLatestPartial = ""
                        if (cleaned.isNotEmpty()) {
                            if (deviceSpeechBuffer.isNotEmpty()) deviceSpeechBuffer.append(' ')
                            deviceSpeechBuffer.append(cleaned)
                            if (!voiceAiFilterEnabled) showBubble("\"${deviceSpeechBuffer}\"")
                            scheduleDeviceUtteranceFlush()
                            mainHandler.postDelayed({
                                if (isVisible && !isTypingMode && isListening) {
                                    runCatching { speechRecognizer?.startListening(buildDeviceSpeechIntent()) }
                                }
                            }, 90L)
                        } else if (deviceSpeechBuffer.isNotEmpty()) {
                            if (deviceSilenceFlushJob?.isActive != true) scheduleDeviceUtteranceFlush()
                        } else {
                            mainHandler.postDelayed({
                                if (isVisible && !isTypingMode && isListening) {
                                    runCatching { speechRecognizer?.startListening(buildDeviceSpeechIntent()) }
                                }
                            }, 220L)
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        if (!isListening || !isVisible || isTypingMode) return
                        val p = CelliumSttEngine.sanitizeTranscript(
                            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        )
                        if (p.isNotBlank() && p != deviceLatestPartial) {
                            deviceLatestPartial = p
                            scheduleDeviceUtteranceFlush()
                            val preview = if (deviceSpeechBuffer.isNotEmpty()) "${deviceSpeechBuffer} $p" else p
                            if (!voiceAiFilterEnabled) showBubble("\"$preview\"")
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
                sr.startListening(buildDeviceSpeechIntent())
            }.onFailure {
                isListening = false
                faceView?.updateState(newMood = "idle", isListening = false, isMicReady = false)
                showBubble("Mic unavailable - type below or switch STT in Settings.")
            }
        }
    }

    private fun showBubble(text: String) {
        mainHandler.post {
            speechBubble?.apply {
                this.text = text
                visibility = View.VISIBLE
            }
        }
    }

    private fun saveBitmapsToAttachments(bitmaps: List<Bitmap>): String {
        if (bitmaps.isEmpty()) return ""
        val dir = File(context.applicationContext.filesDir, "attachments").apply { mkdirs() }
        val saved = ArrayList<String>(bitmaps.size)
        bitmaps.forEachIndexed { idx, bmp ->
            if (!bmp.isRecycled) {
                val outFile = File(dir, "assist_${System.currentTimeMillis()}_$idx.jpg")
                runCatching {
                    FileOutputStream(outFile).use { fos ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                    }
                    saved.add(outFile.absolutePath)
                }
            }
        }
        return saved.joinToString("\n")
    }

    private fun askCel(userText: String, explicitBitmaps: List<Bitmap>? = null) {
        val cleanedUserText = userText.trim()
        if (cleanedUserText.isEmpty()) return
        cancelListeningQuietly()
        bubbleIsRetryAction = false
        pillGlowFrame?.setGlowActive(true)
        faceView?.updateState(
            newMood = "thinking",
            isListening = false,
            isMicReady = false,
            newRingMode = AssistantDotFaceView.RingMode.THINKING_PURPLE,
        )
        minimizedFaceView?.updateState(
            newMood = "thinking",
            newRingMode = AssistantDotFaceView.RingMode.THINKING_PURPLE,
        )
        showBubble("Thinking...")

        val usedFullScreenThisTurn = explicitBitmaps == null && includeScreenVision &&
            capturedScreenshot != null && !capturedScreenshot!!.isRecycled
        val bitmapsToSend: List<Bitmap> = explicitBitmaps ?: buildList {
            val rawShot = capturedScreenshot
            if (includeScreenVision && rawShot != null && !rawShot.isRecycled) {
                add(rawShot)
            }
            croppedRegions.forEach { sel ->
                if (!sel.bitmap.isRecycled) {
                    sel.bitmap.copy(Bitmap.Config.ARGB_8888, false)?.let { add(it) }
                }
            }
        }
        val cropCount = croppedRegions.size
        if (explicitBitmaps == null && croppedRegions.isNotEmpty()) {
            clearAllCrops()
        }
        // #2a: After sending 1st message with a screenshot, auto-switch Full Screen OFF so follow-ups don't re-upload it
        if (usedFullScreenThisTurn) {
            includeScreenVision = false
            mainHandler.post {
                updateScreenChipAppearance()
                rebuildAttachmentPreviewStrip()
            }
        }

        val effectivePrompt = when {
            cropCount > 0 && usedFullScreenThisTurn ->
                "[User attached full screen + $cropCount circled cropped region(s). Focus closely on the cropped regions!] $cleanedUserText"
            cropCount > 0 ->
                "[User circled and cropped $cropCount specific region(s) from their screen - answer specifically about these cropped image(s)!] $cleanedUserText"
            else -> cleanedUserText
        }

        askJob?.cancel()
        askJob = ensureScope().launch {
            try {
                val appCtx = context.applicationContext
                val prefs = PreferencesStore(appCtx).preferencesFlow.first()
                val dao = CelliumDatabase.getInstance(appCtx).dao()
                val prov = dao.getProvider(prefs.activeProviderId)
                    ?: dao.getAllProviders().firstOrNull { it.protocol != "on_device" }
                    ?: ProviderPresets.defaultProfiles().first()
                val personas = dao.getAllPersonasOnce().map {
                    CustomPersona(it.id, it.name, it.iconKey, it.tagline, it.systemPrompt, it.accentHex)
                }
                // #9: Always respect active session persona or user's currently selected default persona!
                val activeSession = assistSessionId?.let { dao.getSession(it) }
                val personaId = activeSession?.personaId?.ifBlank { prefs.defaultPersonaId } ?: prefs.defaultPersonaId
                val persona = BuiltInPersonas.resolve(personaId, personas)
                val memories = dao.getAllMemoriesOnce()

                val sid = assistSessionId ?: UUID.randomUUID().toString().also { newSid ->
                    assistSessionId = newSid
                    dao.upsertSession(
                        SessionEntity(
                            id = newSid,
                            title = "Assistant · ${cleanedUserText.take(28)}",
                            personaId = persona.id,
                            providerId = prov.id,
                            modelName = prov.selectedModel,
                        )
                    )
                    mainHandler.post { chatSwitchChip?.text = "Chat: ${cleanedUserText.take(10)}" }
                }

                // 4k: Persist attached screenshots & crops to disk so they appear in Chat!
                val savedAttachmentPaths = withContext(Dispatchers.IO) {
                    saveBitmapsToAttachments(bitmapsToSend)
                }

                val priorHistory = dao.getMessagesForSessionOnce(sid)
                val userMsgId = UUID.randomUUID().toString()
                dao.upsertMessage(
                    MessageEntity(
                        id = userMsgId,
                        sessionId = sid,
                        parentId = lastMessageId ?: priorHistory.lastOrNull()?.id,
                        role = "user",
                        content = cleanedUserText,
                        attachmentPath = savedAttachmentPaths,
                        tokenEstimate = ProviderPresets.estimateTokens(cleanedUserText),
                    )
                )

                val sysPrompt = llmClient.buildSystemPrompt(
                    persona = persona,
                    memories = memories,
                    agentModeEnabled = false,
                    shizukuConnected = false,
                    moodMethod = prefs.moodMethod,
                    contextConfig = ContextModifyConfig(
                        includePersona = true,
                        includeMemories = true,
                        includeIllumeInstructions = false,
                        includeAgentInstructions = false,
                        includeMoodInstructions = prefs.moodMethod == "inline_tag",
                    ),
                    includeDeviceActions = true,
                    extraInstruction = "[Default Android Assistant] Answer crisply in 1 to 3 spoken sentences without markdown symbols.",
                )

                // 4m: Quiet agentic loop (up to 3 device action steps before final spoken answer)
                var currentHistory = priorHistory.takeLast(14).toMutableList()
                var currentPrompt = effectivePrompt
                var currentImages = bitmapsToSend
                var finalRawReply = ""

                for (step in 0..2) {
                    val sb = StringBuilder()
                    val isUnlimitedRetries = prefs.maxAutoRetries < 0
                    val maxRetries = if (isUnlimitedRetries) Int.MAX_VALUE else prefs.maxAutoRetries.coerceIn(0, 999)
                    val retryMaxLabel = if (isUnlimitedRetries) "unlimited" else maxRetries.toString()
                    var attempt = 0
                    while (true) {
                        sb.clear()
                        try {
                            llmClient.streamChat(
                                provider = prov,
                                systemPrompt = sysPrompt,
                                history = currentHistory,
                                userPrompt = currentPrompt,
                                imageBitmaps = currentImages,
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
                            val retryExpr = when (attempt) {
                                1 -> "Nervous"
                                2 -> "Sad"
                                3 -> "Crying"
                                else -> "Heavy Sobbing"
                            }
                            faceView?.updateState(
                                newMood = "worried",
                                expressionOverride = retryExpr,
                                newRingMode = AssistantDotFaceView.RingMode.RETRYING_RED,
                            )
                            minimizedFaceView?.updateState(
                                newMood = "worried",
                                expressionOverride = retryExpr,
                                newRingMode = AssistantDotFaceView.RingMode.RETRYING_RED,
                            )
                            showBubble("Busy - retrying ($attempt/$retryMaxLabel)...")
                            delay((1200L * attempt).coerceAtMost(6000L))
                        }
                    }

                    val (_, cleanStep) = ProviderPresets.parseThoughts(sb.toString())
                    val actions = AndroidDeviceActions.extractActionPayloads(cleanStep)
                    val (webQuery, _) = UniversalLlmClient.extractWebSearchQuery(cleanStep)
                    if ((actions.isNotEmpty() || !webQuery.isNullOrBlank()) && step < 2) {
                        val resultsText = buildString {
                            if (actions.isNotEmpty()) {
                                showBubble("Running action...")
                                faceView?.updateState(
                                    newMood = "working",
                                    newGender = prefs.avatarGender,
                                    newRingMode = AssistantDotFaceView.RingMode.BUSY_ORANGE,
                                )
                                minimizedFaceView?.updateState(
                                    newMood = "working",
                                    newGender = prefs.avatarGender,
                                    newRingMode = AssistantDotFaceView.RingMode.BUSY_ORANGE,
                                )
                                for (payload in actions.take(3)) {
                                    val res = AndroidDeviceActions.executePayload(
                                        context = appCtx,
                                        rawPayload = payload,
                                        webTools = webTools,
                                        shizukuBridge = shizukuBridge,
                                    )
                                    appendLine("[DEVICE_ACTION_RESULT (${res.action}, success=${res.success})]: ${res.output}")
                                }
                            }
                            if (!webQuery.isNullOrBlank()) {
                                showBubble("Searching web...")
                                faceView?.updateState(
                                    newMood = "curious",
                                    newGender = prefs.avatarGender,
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
                            }
                        }.trim()
                        currentHistory.add(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sid,
                                role = "user",
                                content = currentPrompt,
                            )
                        )
                        currentHistory.add(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sid,
                                role = "assistant",
                                content = cleanStep,
                            )
                        )
                        currentPrompt = "$resultsText\nNow give your concise natural spoken answer to the user. Do NOT emit another [DEVICE_ACTION] or [WEB_SEARCH] tag."
                        currentImages = emptyList()
                        showBubble("Thinking...")
                    } else {
                        finalRawReply = UniversalLlmClient.sanitizeVisibleReply(cleanStep)
                        break
                    }
                }

                val (tagMood, finalBody) = MoodDetector.extractInlineMoodTag(finalRawReply)
                val reply = UniversalLlmClient.sanitizeVisibleReply(finalBody.ifBlank { finalRawReply }).ifBlank { "All set!" }
                val mood = tagMood ?: MoodDetector.detectMood(reply)

                val assistantMsgId = UUID.randomUUID().toString()
                lastMessageId = assistantMsgId
                dao.upsertMessage(
                    MessageEntity(
                        id = assistantMsgId,
                        sessionId = sid,
                        parentId = userMsgId,
                        role = "assistant",
                        speakerLabel = persona.name,
                        content = reply,
                        mood = mood,
                        providerName = prov.name,
                        modelName = prov.selectedModel,
                        tokenEstimate = ProviderPresets.estimateTokens(reply),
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

                lastFailedPrompt = null
                lastFailedImages = emptyList()

                if (!isVisible) return@launch
                pillGlowFrame?.setGlowActive(false)
                faceView?.updateState(
                    newMood = mood,
                    newGender = prefs.avatarGender,
                    newRingMode = AssistantDotFaceView.RingMode.IDLE,
                )
                minimizedFaceView?.updateState(
                    newMood = mood,
                    newGender = prefs.avatarGender,
                    newRingMode = AssistantDotFaceView.RingMode.IDLE,
                )

                // 4j & 4t: Hold text reveal until voice audio starts playing (or typewriter for Synth!)
                val voiceEngine = prefs.liveTtsEngine
                val voiceName = prefs.liveTtsVoiceName
                val voicePitch = prefs.liveTtsPitch
                val voiceRate = prefs.liveTtsSpeechRate
                val isSynth = voiceEngine.equals(CelliumTtsEngine.ENGINE_SYNTH, ignoreCase = true)

                if (!isSynth) {
                    showBubble("Preparing voice...")
                } else {
                    showBubble("")
                }

                if (::celliumTts.isInitialized) {
                    celliumTts.speak(
                        rawText = reply,
                        engine = voiceEngine,
                        voiceName = voiceName,
                        pitch = voicePitch,
                        speechRate = voiceRate,
                        onStart = {
                            mainHandler.post {
                                if (!isVisible) return@post
                                faceView?.updateState(isTalking = true)
                                minimizedFaceView?.updateState(isTalking = true)
                                if (!isSynth) showBubble(reply)
                            }
                        },
                        onSynthCharProgress = if (isSynth) { count ->
                            if (isVisible) showBubble(reply.take(count))
                        } else null,
                        onComplete = {
                            mainHandler.post {
                                faceView?.updateState(isTalking = false)
                                minimizedFaceView?.updateState(isTalking = false)
                                if (isVisible) showBubble(reply)
                                // #2d: Hold emotional expression naturally before relaxing back to idle
                                moodRelaxRunnable?.let { mainHandler.removeCallbacks(it) }
                                val r = Runnable {
                                    if (isVisible && !isListening) {
                                        faceView?.updateState(newMood = "idle")
                                        minimizedFaceView?.updateState(newMood = "idle")
                                    }
                                }
                                moodRelaxRunnable = r
                                mainHandler.postDelayed(r, ExpressionDirector.holdDurationMsForMood(mood))

                                // #8: Hands-free voice loop - keep listening after Cel finishes speaking unless user typed!
                                handsFreeRearmRunnable?.let { mainHandler.removeCallbacks(it) }
                                if (isVisible && !isMinimized && !isTypingMode && !usedKeyboardThisTurn) {
                                    val rearm = Runnable {
                                        if (isVisible && !isMinimized && !isTypingMode && !usedKeyboardThisTurn && askJob?.isActive != true) {
                                            startListening()
                                        }
                                    }
                                    handsFreeRearmRunnable = rearm
                                    mainHandler.postDelayed(rearm, 580L)
                                }
                            }
                        },
                    )
                } else {
                    showBubble(reply)
                }
            } catch (ce: CancellationException) {
                // Aborted cleanly on close/hide
            } catch (e: Exception) {
                // 4v: Preserve prompt + images so user can tap bubble to retry when back online!
                pillGlowFrame?.setGlowActive(false)
                lastFailedPrompt = cleanedUserText
                lastFailedImages = bitmapsToSend
                bubbleIsRetryAction = true
                faceView?.updateState(newMood = "error", newRingMode = AssistantDotFaceView.RingMode.RETRYING_RED)
                minimizedFaceView?.updateState(newMood = "error", newRingMode = AssistantDotFaceView.RingMode.RETRYING_RED)
                showBubble("Offline/Error: ${e.localizedMessage?.take(90) ?: "Request failed"}\nTap here to Retry")
            }
        }
    }
}
