package HenryJayZ.CelSuite.Cellium.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import HenryJayZ.CelSuite.Cellium.R
import HenryJayZ.CelSuite.Cellium.data.AvatarData
import HenryJayZ.CelSuite.Cellium.data.ChatStore
import HenryJayZ.CelSuite.Cellium.data.KeyStore
import HenryJayZ.CelSuite.Cellium.data.Providers
import HenryJayZ.CelSuite.Cellium.net.ChatClient
import java.util.Locale

/**
 * Full-screen live voice call. The face fills the stage (centered, close),
 * captions show the turn, the VU bar follows mic energy. Hang up restores chat.
 */
class LiveCallActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FROM_ASSIST = "from_assist"
    }

    private lateinit var face: AvatarCanvas
    private lateinit var captions: TextView
    private lateinit var statusText: TextView
    private lateinit var vuBar: ProgressBar
    private lateinit var hangBtn: Button
    private lateinit var talkBtn: Button

    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var speaking = false
    private var ttsReady = false
    private val acc = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(false)
        setContentView(R.layout.activity_live)
        face = findViewById(R.id.live_face)
        captions = findViewById(R.id.live_captions)
        statusText = findViewById(R.id.live_status)
        vuBar = findViewById(R.id.live_vu)
        hangBtn = findViewById(R.id.btn_hangup)
        talkBtn = findViewById(R.id.btn_talk)

        face.gender = KeyStore.getString(this, "gender", "Female").ifBlank { "Female" }
        // Centered + close: the stage IS the face (see layout weights).
        face.setMood("idle")
        captions.text = "Tap Talk, then speak"

        hangBtn.setOnClickListener { hangUp() }
        talkBtn.setOnClickListener {
            if (listening) stopListening() else startListening()
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 41)
        } else {
            begin()
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 41 && res.firstOrNull() == PackageManager.PERMISSION_GRANTED) begin()
        else {
            toast("Microphone needed for live calls")
            finish()
        }
    }

    private fun begin() {
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            tts?.language = Locale.US
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    speaking = true
                    runOnUiThread { statusText.text = "Cel is speaking…" }
                }

                override fun onDone(id: String?) {
                    speaking = false
                    runOnUiThread {
                        statusText.text = "Listening…"
                        startListening()
                    }
                }

                @Deprecated("unused")
                override fun onError(id: String?) {
                    speaking = false
                }
            })
        }
        face.setMood("happy")
        captions.text = if (intent.getBooleanExtra(EXTRA_FROM_ASSIST, false)) {
            "Hey - what can I do for you?"
        } else {
            "Tap Talk, then speak"
        }
        if (intent.getBooleanExtra(EXTRA_FROM_ASSIST, false)) startListening()
    }

    private fun startListening() {
        if (listening || speaking) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Speech recognition unavailable")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toString())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {
                listening = true
                runOnUiThread {
                    statusText.text = "Listening…"
                    talkBtn.text = "Stop"
                }
            }

            override fun onRmsChanged(rms: Float) {
                // VU meter 0..100, hidden under the noise floor (stray-pixel fix).
                val v = ((rms + 2f) / 10f * 100f).toInt().coerceIn(0, 100)
                runOnUiThread {
                    vuBar.progress = v
                    vuBar.visibility = if (v < 3) View.INVISIBLE else View.VISIBLE
                }
            }

            override fun onPartialResults(p: Bundle?) {
                val t = p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                runOnUiThread { captions.text = t }
            }

            override fun onResults(r: Bundle?) {
                listening = false
                runOnUiThread { talkBtn.text = "Talk" }
                val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                if (t.isNullOrBlank()) {
                    runOnUiThread {
                        captions.text = "Didn't catch that - tap Talk and try again"
                        statusText.text = ""
                    }
                    return
                }
                runOnUiThread { captions.text = t }
                askCel(t)
            }

            override fun onError(e: Int) {
                listening = false
                runOnUiThread {
                    talkBtn.text = "Talk"
                    statusText.text = ""
                    if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        captions.text = "Didn't catch that - tap Talk and try again"
                    }
                }
            }

            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            listening = false
        }
    }

    private fun stopListening() {
        try {
            recognizer?.stopListening()
        } catch (_: Exception) {
        }
        listening = false
        talkBtn.text = "Talk"
    }

    private fun askCel(userText: String) {
        val provider = KeyStore.getString(this, "provider", "Google Gemini").ifBlank { "Google Gemini" }
        val model = KeyStore.getString(this, "model_name", "")
        val def = Providers.defOf(provider)
        val modelId = model.ifBlank { def.models.firstOrNull() ?: "" }
        val key = KeyStore.getKey(this, provider)
        if (key.isBlank() || modelId.isBlank()) {
            captions.text = "Add a $provider key in Model Hub first"
            return
        }
        statusText.text = "Cel is thinking…"
        face.setMood("thinking")
        acc.clear()
        ChatClient.complete(provider, modelId, def.baseUrl, key,
            listOf(ChatClient.ChatMsg("user", userText)),
            Providers.systemPrompt(KeyStore.getString(this, "persona", "")),
            object : ChatClient.Listener {
                override fun onStatus(s: String) {
                    runOnUiThread { statusText.text = s }
                }

                override fun onDelta(t: String) {
                    acc.append(t)
                    runOnUiThread {
                        val (clean, _) = ChatStore.splitThink(acc.toString())
                        val (noMood, mood) = ChatStore.splitMoodFirst(clean)
                        captions.text = ChatStore.stripInlineMood(noMood).take(420)
                        if (mood != null) face.setMood(mood)
                    }
                }

                override fun onDone(full: String) {
                    val text = full.ifBlank { acc.toString() }
                    val (clean, _) = ChatStore.splitThink(text)
                    val (noMood, mood) = ChatStore.splitMoodFirst(clean)
                    val show = ChatStore.stripInlineMood(noMood)
                    runOnUiThread {
                        captions.text = show.take(420)
                        face.setMood(mood ?: ChatStore.guessMood(show))
                        statusText.text = ""
                        speak(show)
                    }
                }

                override fun onError(msg: String) {
                    runOnUiThread {
                        statusText.text = ""
                        captions.text = msg
                        face.setMood("error")
                    }
                }
            })
    }

    private fun speak(text: String) {
        // Barge-in: talking over her stops her first.
        if (ttsReady) {
            val clean = text.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(1200)
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "cel-live")
        }
        // Mouth moves while she talks (word ticker).
        face.setMood("talk")
    }

    private fun hangUp() {
        try {
            stopListening()
        } catch (_: Exception) {
        }
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        finish()
        overridePendingTransition(
            HenryJayZ.CelSuite.Cellium.R.anim.fade_in,
            HenryJayZ.CelSuite.Cellium.R.anim.fade_out)
    }

    override fun onDestroy() {
        hangUp()
        super.onDestroy()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
