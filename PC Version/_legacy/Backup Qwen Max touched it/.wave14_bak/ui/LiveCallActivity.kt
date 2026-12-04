package HenryJayZ.CelSuite.Cellium.ui

import HenryJayZ.CelSuite.Cellium.data.AvatarData
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.sin
import kotlin.random.Random

class LiveCallActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    companion object {
        const val EXTRA_FROM_ASSIST = "from_assist"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var wallRoot: WallpaperFrameLayout
    private lateinit var avatarCanvas: AvatarCanvas
    private lateinit var activityBar: SixColorActivityBar
    private lateinit var statusLabel: TextView
    private lateinit var captionsLabel: TextView
    private lateinit var screenshotPill: LinearLayout
    private lateinit var ribbonOverlay: RibbonFlashView

    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var pendingScreenshotB64: String? = null
    private var capturedShotB64: String? = null
    private var currentStyle = "Female"

    private val lipSyncRunnable = object : Runnable {
        override fun run() {
            if (avatarCanvas.isTalking) {
                avatarCanvas.talkOpenness = 0.25f + Random.nextFloat() * 0.75f
                avatarCanvas.audioLevel = avatarCanvas.talkOpenness * 0.85f
                avatarCanvas.postDelayed(this, 45L)
            } else {
                avatarCanvas.talkOpenness = 0f
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private inner class SixColorActivityBar(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var curR = 16f
        private var curG = 185f
        private var curB = 129f
        private var tgtR = 16f
        private var tgtG = 185f
        private var tgtB = 129f
        var progressLevel = 0.35f

        fun setState(state: String) {
            val rgb = when (state.lowercase()) {
                "ready" -> floatArrayOf(16f, 185f, 129f)
                "stt" -> floatArrayOf(59f, 130f, 246f)
                "loading" -> floatArrayOf(250f, 204f, 21f)
                "thinking" -> floatArrayOf(168f, 85f, 247f)
                "tts" -> floatArrayOf(249f, 115f, 22f)
                "error" -> floatArrayOf(239f, 68f, 68f)
                else -> floatArrayOf(16f, 185f, 129f)
            }
            tgtR = rgb[0]; tgtG = rgb[1]; tgtB = rgb[2]
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            curR += (tgtR - curR) * 0.16f
            curG += (tgtG - curG) * 0.16f
            curB += (tgtB - curB) * 0.16f
            val w = width.toFloat(); val h = height.toFloat()
            paint.color = Color.argb(80, 30, 20, 52)
            canvas.drawRoundRect(RectF(0f, 0f, w, h), h * 0.5f, h * 0.5f, paint)
            val fillRatio = (progressLevel + 0.12f * sin(SystemClock.uptimeMillis() * 0.006f)).coerceIn(0.18f, 1f)
            val fw = w * fillRatio
            val left = (w - fw) * 0.5f
            paint.color = Color.rgb(curR.toInt().coerceIn(0, 255), curG.toInt().coerceIn(0, 255), curB.toInt().coerceIn(0, 255))
            canvas.drawRoundRect(RectF(left, 0f, left + fw, h), h * 0.5f, h * 0.5f, paint)
            postInvalidateOnAnimation()
        }
    }

    private inner class RibbonFlashView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(10).toFloat()
        }
        private var triggerMs = 0L
        fun flash() {
            triggerMs = SystemClock.uptimeMillis()
            visibility = VISIBLE
            invalidate()
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val elapsed = (SystemClock.uptimeMillis() - triggerMs).toFloat()
            if (elapsed > 650f) {
                visibility = GONE
                return
            }
            val a = ((1f - elapsed / 650f) * 255).toInt().coerceIn(0, 255)
            paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Color.argb(a, 168, 85, 247), Color.argb(a, 6, 182, 212), Shader.TileMode.CLAMP)
            val pad = dp(5).toFloat()
            canvas.drawRoundRect(RectF(pad, pad, width - pad, height - pad), dp(24).toFloat(), dp(24).toFloat(), paint)
            postInvalidateOnAnimation()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SoundFX.play(this, "live")
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        currentStyle = prefs.getString("companion_gender", "Female") ?: "Female"

        wallRoot = WallpaperFrameLayout(this).apply { reloadFromPrefs() }
        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(16), dp(16), dp(18))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(TextView(this).apply {
            text = "CelAS Live Voice & Vision"
            setTextColor(Color.parseColor("#F5D0FE"))
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, UiIcons.Kind.WAVEFORM_LIVE, Color.parseColor("#E879F9"), 18), null, null, null)
            compoundDrawablePadding = dp(8)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val styleBtn = Button(this).apply {
            text = currentStyle
            isAllCaps = false
            isSingleLine = true
            setTextColor(Color.WHITE)
            textSize = 12f
            setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, UiIcons.Kind.USER, Color.WHITE, 14), null, null, null)
            compoundDrawablePadding = dp(6)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#44A855F7"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#99E879F9"))
            }
            setOnClickListener {
                SoundFX.play(context, "click")
                val idx = (AvatarData.STYLES.indexOf(currentStyle) + 1) % AvatarData.STYLES.size
                currentStyle = AvatarData.STYLES[idx]
                prefs.edit().putString("companion_gender", currentStyle).apply()
                text = currentStyle
                avatarCanvas.setStyleAndExpression(currentStyle, listOf("happy", "flirty", "shy", "smug", "shocked", "kawaii", "winking").random())
            }
        }
        topRow.addView(styleBtn)
        mainCol.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        screenshotPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE140C28"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#E879F9"))
            }
            setPadding(dp(12), dp(6), dp(8), dp(6))
        }
        screenshotPill.addView(TextView(this).apply {
            text = "Attach Screenshot to Next Turn"
            setTextColor(Color.parseColor("#F5D0FE"))
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(6), dp(4), dp(10), dp(4))
            setOnClickListener {
                pendingScreenshotB64 = capturedShotB64
                screenshotPill.visibility = View.GONE
                GlassMorphToast.show(this@LiveCallActivity, "Screenshot attached for Cel Vision")
            }
        })
        screenshotPill.addView(TextView(this).apply {
            text = " X "
            setTextColor(Color.parseColor("#FCA5A5"))
            textSize = 13f
            setOnClickListener {
                capturedShotB64 = null
                screenshotPill.visibility = View.GONE
            }
        })
        mainCol.addView(screenshotPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        avatarCanvas = AvatarCanvas(this).apply {
            showNebula = true
            userZoom = 1.18f
            setStyleAndExpression(currentStyle, listOf("happy", "flirty", "shy", "smug", "shocked", "kawaii", "winking").random())
        }
        mainCol.addView(avatarCanvas, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        statusLabel = TextView(this).apply {
            text = "Ready • Wake-word oh_kay_sell.tflite & VAD online"
            setTextColor(Color.parseColor("#E9D5FF"))
            textSize = 12.5f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        mainCol.addView(statusLabel)

        activityBar = SixColorActivityBar(this)
        mainCol.addView(activityBar, LinearLayout.LayoutParams(dp(260), dp(10)).apply {
            topMargin = dp(8); bottomMargin = dp(10)
        })

        captionsLabel = TextView(this).apply {
            text = "Tap Speak, Snap Screen, or Ask to chat live with Cel."
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#D9140D2A"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#66A855F7"))
            }
        }
        mainCol.addView(captionsLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) })

        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun dockBtn(label: String, icon: UiIcons.Kind, bgHex: String, onClick: () -> Unit): Button {
            return Button(this).apply {
                text = label
                isAllCaps = false
                isSingleLine = true
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, icon, Color.WHITE, 15), null, null, null)
                compoundDrawablePadding = dp(5)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(bgHex))
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(1), Color.parseColor("#AAE9D5FF"))
                }
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener {
                    SoundFX.play(context, "click")
                    onClick()
                }
            }
        }
        dock.addView(dockBtn("Speak", UiIcons.Kind.MIC, "#10B981") { startVoiceTurn() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        dock.addView(dockBtn("Snap", UiIcons.Kind.CAMERA, "#7C3AED") { captureScreenWithRibbon() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        dock.addView(dockBtn("Ask", UiIcons.Kind.EDIT, "#3B82F6") { promptTextTurnDialog() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        dock.addView(dockBtn("End", UiIcons.Kind.CLOSE, "#EF4444") { finish() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        mainCol.addView(dock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        wallRoot.addView(mainCol)
        ribbonOverlay = RibbonFlashView(this).apply { visibility = View.GONE }
        wallRoot.addView(ribbonOverlay)
        setContentView(wallRoot)

        tts = TextToSpeech(this, this)
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 201)
        }
    }

    private fun setLiveState(state: String, text: String, level: Float = 0.4f) {
        runOnUiThread {
            activityBar.setState(state)
            activityBar.progressLevel = level
            statusLabel.text = text
        }
    }

    private fun captureScreenWithRibbon() {
        ribbonOverlay.flash()
        SoundFX.play(this, "send")
        try {
            val bmp = Bitmap.createBitmap(wallRoot.width.coerceAtLeast(1), wallRoot.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            wallRoot.draw(Canvas(bmp))
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 78, bos)
            capturedShotB64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
            screenshotPill.visibility = View.VISIBLE
        } catch (e: Exception) {
            setLiveState("error", "Screenshot error: ${e.message}")
        }
    }

    private fun promptTextTurnDialog() {
        val input = EditText(this).apply {
            hint = "Say something to Cel..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Talk to Cel")
            .setView(input)
            .setPositiveButton("Send") { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) dispatchLiveTurn(txt)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startVoiceTurn() {
        tts?.stop()
        avatarCanvas.isTalking = false
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            promptTextTurnDialog()
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = setLiveState("ready", "Listening now • Speak freely...", 0.55f)
                override fun onBeginningOfSpeech() = setLiveState("stt", "Capturing your voice...", 0.75f)
                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                    avatarCanvas.audioLevel = norm; activityBar.progressLevel = norm
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() = setLiveState("stt", "Translating voice to text...", 0.65f)
                override fun onError(error: Int) = setLiveState("ready", "Tap Speak or Ask to talk with Cel", 0.25f)
                override fun onResults(results: Bundle?) {
                    val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim() ?: ""
                    if (heard.isNotEmpty()) dispatchLiveTurn(heard) else setLiveState("ready", "Ready • No speech detected", 0.25f)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val part = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!part.isNullOrBlank()) captionsLabel.text = "You: $part"
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }
        recognizer?.startListening(intent)
    }

    private fun dispatchLiveTurn(userText: String) {
        captionsLabel.text = "You: $userText"
        setLiveState("thinking", "Cel is reasoning & crafting reply...", 0.80f)
        avatarCanvas.setMood("thinking")
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val prefProv = prefs.getString("selected_provider", "Google Gemini") ?: "Google Gemini"
        val prefMod = prefs.getString("selected_model", "gemini-flash-latest") ?: "gemini-flash-latest"
        val shotB64 = pendingScreenshotB64
        pendingScreenshotB64 = null

        scope.launch {
            val reply = withContext(Dispatchers.IO) {
                callLiveProviderHttp(userText, prefProv, prefMod, shotB64)
            }
            playChoreographedReply(reply)
        }
    }

    private fun callLiveProviderHttp(prompt: String, prefProv: String, prefMod: String, shotB64: String?): String {
        val (provider, model, key) = NativeBridge.resolveActiveEndpoint(this, prefProv, prefMod)
        val sys = "Your name is Cel, a warm, witty, expressive AI companion. Start your reply with 'mood: excited, happy' followed by a newline and a concise 1-3 sentence spoken answer."
        if (key.isEmpty() && provider != "Cerebras") {
            return "mood: happy\nPaste your API key in Model Hub so I can respond live with full cloud intelligence."
        }
        try {
            if (provider == "Google Gemini") {
                val cleanModel = model.substringBefore(" ").removePrefix("models/").trim().ifEmpty { "gemini-flash-latest" }
                val encKey = URLEncoder.encode(key, "UTF-8")
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$encKey"
                val parts = JSONArray().put(JSONObject().put("text", "$sys\n\nUser: $prompt"))
                if (!shotB64.isNullOrBlank()) {
                    parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", shotB64)))
                }
                val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                val (code, raw) = NativeBridge.postJson(url, mapOf("x-goog-api-key" to key), body.toString())
                if (code in 200..299) {
                    return JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                }
            } else {
                val url = when (provider) {
                    "Groq" -> "https://api.groq.com/openai/v1/chat/completions"
                    "Cerebras" -> "https://api.cerebras.ai/v1/chat/completions"
                    "DeepSeek" -> "https://api.deepseek.com/v1/chat/completions"
                    "Mistral" -> "https://api.mistral.ai/v1/chat/completions"
                    else -> "https://openrouter.ai/api/v1/chat/completions"
                }
                val msgs = JSONArray()
                    .put(JSONObject().put("role", "system").put("content", sys))
                    .put(JSONObject().put("role", "user").put("content", prompt))
                val body = JSONObject().put("model", model).put("messages", msgs)
                val (code, raw) = NativeBridge.postJson(url, mapOf("Authorization" to "Bearer $key"), body.toString())
                if (code in 200..299) {
                    return JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                }
            }
        } catch (e: Exception) {
            return "mood: worried\nConnection hiccup: ${e.message}"
        }
        return "mood: confused\nCould not reach $provider ($model). Tap Ping All Models in Model Hub to verify your key."
    }

    private fun playChoreographedReply(rawReply: String) {
        SoundFX.play(this, "receive")
        val lines = rawReply.trim().lines()
        val moods = mutableListOf<String>()
        var cleanBody = rawReply.trim()
        if (lines.isNotEmpty() && lines.first().trim().lowercase().startsWith("mood:")) {
            lines.first().substringAfter(":").split(",", ";", "->").map { it.trim() }.filter { it.isNotEmpty() }.forEach { moods.add(it) }
            cleanBody = lines.drop(1).joinToString("\n").trim()
        }
        if (moods.isEmpty()) moods.add(AvatarData.guessMood(cleanBody))
        captionsLabel.text = cleanBody
        setLiveState("tts", "Synthesizing Cel voice & lip-sync...", 0.90f)
        val totalDurationMs = (cleanBody.split(" ").size * 340L).coerceIn(1800L, 11000L)
        avatarCanvas.setMood(moods.first())
        for (i in 1 until moods.size) {
            val mName = moods[i]
            avatarCanvas.postDelayed({ avatarCanvas.setMood(mName) }, (totalDurationMs * i) / moods.size)
        }
        avatarCanvas.isTalking = true
        avatarCanvas.post(lipSyncRunnable)
        tts?.speak(cleanBody.replace(Regex("[*_~`#]"), ""), TextToSpeech.QUEUE_FLUSH, null, "cel_live_utt")
        avatarCanvas.postDelayed({
            avatarCanvas.isTalking = false
            setLiveState("ready", "Ready • Your turn to speak", 0.30f)
        }, totalDurationMs)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = runOnUiThread {
                    avatarCanvas.isTalking = true; avatarCanvas.post(lipSyncRunnable)
                }
                override fun onDone(utteranceId: String?) = runOnUiThread {
                    avatarCanvas.isTalking = false; setLiveState("ready", "Ready • Listening...", 0.30f)
                }
                override fun onError(utteranceId: String?) = runOnUiThread {
                    avatarCanvas.isTalking = false; setLiveState("ready", "Ready", 0.30f)
                }
            })
        }
    }

    override fun onDestroy() {
        avatarCanvas.removeCallbacks(lipSyncRunnable)
        recognizer?.destroy()
        tts?.shutdown()
        scope.cancel()
        super.onDestroy()
    }
}
