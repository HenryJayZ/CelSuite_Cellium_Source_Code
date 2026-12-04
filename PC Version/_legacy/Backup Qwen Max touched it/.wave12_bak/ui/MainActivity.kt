package HenryJayZ.CelSuite.Cellium.ui

import HenryJayZ.CelSuite.Cellium.data.AvatarData
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.drawerlayout.widget.DrawerLayout
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    data class ChatTurn(
        var role: String,
        var content: String,
        var time: String,
        var model: String = "gemini-flash-latest",
        var tokens: Int = 24,
        var thinkTime: Float = 0.8f,
        var codeRunLog: String = ""
    )

    data class ChatSession(
        val id: String,
        var title: String,
        var created: String,
        var lastActive: String,
        var pinned: Boolean = false,
        val memory: MutableList<ChatTurn> = mutableListOf()
    )

    data class QueuedPrompt(val text: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var wallRoot: WallpaperFrameLayout
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var workspaceStack: FrameLayout
    private lateinit var topModelPill: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var chatListLayout: LinearLayout
    private lateinit var emptyStateLayout: LinearLayout
    private lateinit var emptyAvatarPreview: AvatarCanvas
    private lateinit var emptyGreetingTitle: TextView
    private lateinit var emptyGreetingSub: TextView
    private lateinit var queueBarLayout: LinearLayout
    private lateinit var queueTextLabel: TextView
    private lateinit var inputEdit: EditText
    private lateinit var sendBtn: ImageButton
    private lateinit var rightHistoryLayout: LinearLayout

    private val sessions = linkedMapOf<String, ChatSession>()
    private var currentSid: String = ""
    private var isGenerating = false
    private val messageQueue = mutableListOf<QueuedPrompt>()
    private var editingTurnIndex: Int? = null
    private var agentModeEnabled = false
    private var thinkingLevel = "Low(getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE).getString("think_level", "Low") ?: "Low")
    private val devLogs = mutableListOf<String>()
    private var tts: TextToSpeech? = null

    private val personas = linkedMapOf(
        "Cel (Default)" to "Your name is Cel, a warm, witty, expressive AI companion. Never repeat your persona as a motto.",
        "Senior Coder" to "You are Cel in Senior Architect mode: write clean, production-grade, well-structured code with zero fluff.",
        "STEM Scholar" to "You are Cel in Research Scholar mode: explain physics, math, and engineering with rigorous clarity.",
        "Tsundere" to "You are Cel with a playful tsundere streak - helpful and brilliant, but teasingly reluctant."
    )

    private val greetingsPool = listOf(
        "Hello, {name}" to "How can I help you build, reason, or explore today?",
        "I have been summoned" to "Ready for physics, coding, or live voice whenever you are, {name}.",
        "Cellium Studio Online" to "Tap the Live waveform button in the bottom bar for hands-free voice & vision."
    )

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun logDev(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        devLogs.add("[$ts] $msg")
        if (devLogs.size > 200) devLogs.removeAt(0)
    }

    private fun glassDrawable(bgHex: String = "#DF140D28", strokeHex: String = "#55C084FC", radiusDp: Int = 18): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun vectorIconBtn(kind: UiIcons.Kind, sizeDp: Int = 40, primary: Boolean = false, onClick: () -> Unit): ImageButton {
        return ImageButton(this).apply {
    scaleType = ImageView.ScaleType.CENTER_INSIDE  // wave9: icon center
    setPadding(dp(7), dp(7), dp(7), dp(7))
            setImageDrawable(UiIcons.drawable(context, kind, Color.WHITE, 19))
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (primary) intArrayOf(Color.parseColor("#A855F7"), Color.parseColor("#7C3AED"))
                else intArrayOf(Color.parseColor("#38A855F7"), Color.parseColor("#241838"))
            ).apply {
                cornerRadius = dp(sizeDp / 2).toFloat()
                setStroke(dp(1), Color.parseColor(if (primary) "#E879F9" else "#55C084FC"))
            }
            setOnClickListener {
                SoundFX.play(context, "click")
                onClick()
            }
        }
    }

    private fun pillButton(label: String, iconKind: UiIcons.Kind? = null, primary: Boolean = false, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            isSingleLine = true
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            if (iconKind != null) {
                setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, iconKind, Color.WHITE, 15), null, null, null)
                compoundDrawablePadding = dp(6)
            }
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (primary) intArrayOf(Color.parseColor("#A855F7"), Color.parseColor("#7C3AED"))
                else intArrayOf(Color.parseColor("#33A855F7"), Color.parseColor("#221636"))
            ).apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor(if (primary) "#E879F9" else "#55C084FC"))
            }
            setOnClickListener {
                SoundFX.play(context, "click")
                onClick()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // wave5: dns resilience (negative-cache + IPv4 prefer)
        System.setProperty("networkaddress.cache.negative.ttl", "0")
        System.setProperty("java.net.preferIPv4Stack", "true")



        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        if ((prefs.getString("selected_model", "") ?: "").isEmpty() || prefs.getString("selected_model", "") == "gemini-2.5-flash") {
            prefs.edit().putString("selected_model", "gemini-flash-latest").apply()
        }
        tts = TextToSpeech(this, this)
        loadSessionsFromDisk()

        wallRoot = WallpaperFrameLayout(this).apply { reloadFromPrefs() }
        drawerLayout = DrawerLayout(this)

        val mainColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
        }
        mainColumn.addView(buildGoogleStandardTopBar())

        workspaceStack = FrameLayout(this)
        workspaceStack.addView(buildChatWorkspace())
        mainColumn.addView(workspaceStack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        drawerLayout.addView(mainColumn, DrawerLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        drawerLayout.addView(buildLeftNavDrawer(), DrawerLayout.LayoutParams(dp(280), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        drawerLayout.addView(buildRightHistoryDrawer(), DrawerLayout.LayoutParams(dp(285), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

        wallRoot.addView(drawerLayout, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        if (!prefs.getBoolean("terms_accepted", false)) {
            wallRoot.addView(buildFullWindowOnboardingOverlay(wallRoot))
        }

        setContentView(wallRoot)
        switchSession(currentSid)
        SoundFX.play(this, "receive")
        logDev("Cellium Google-Standard Workstation initialized (gemini-flash-latest active).")
    }

    // ── Google Gemini Official Style Single-Row Top App Bar ─────────────────
    private fun buildGoogleStandardTopBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable("#E6100920", "#44A855F7", 0)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        bar.addView(vectorIconBtn(UiIcons.Kind.MENU, 38) {
            drawerLayout.openDrawer(Gravity.START)
        }, LinearLayout.LayoutParams(dp(38), dp(38)))

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
        }
        centerCol.addView(TextView(this).apply {
            text = "Cellium"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val curModel = prefs.getString("selected_model", "gemini-flash-latest") ?: "gemini-flash-latest"
        topModelPill = TextView(this).apply {
            text = "$curModel ▾"
            setTextColor(Color.parseColor("#D8B4FE"))
            textSize = 11.5f
            isSingleLine = true
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener {
                SoundFX.play(this@MainActivity, "click")
                startActivity(Intent(this@MainActivity, ModelHubActivity::class.java))
            }
        }
        centerCol.addView(topModelPill)
        bar.addView(centerCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        bar.addView(vectorIconBtn(UiIcons.Kind.SETTINGS, 38) {
            openSettingsWorkspace()
        }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(6) })

        bar.addView(vectorIconBtn(UiIcons.Kind.HISTORY, 38) {
            refreshHistoryDrawer()
            drawerLayout.openDrawer(Gravity.END)
        }, LinearLayout.LayoutParams(dp(38), dp(38)))

        return bar
    }

    // ── Full-Window Onboarding Wizard with Provider Dropdown (Gemini Default) ──
    private fun buildFullWindowOnboardingOverlay(host: FrameLayout): View {
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F8090514"))
            setPadding(dp(18), dp(20), dp(18), dp(20))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#F5140C2A", "#AAC084FC", 22)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        val stepTag = TextView(this).apply {
            text = "STEP 1 OF 4  •  TERMS & PRIVACY COVENANT"
            setTextColor(Color.parseColor("#E879F9"))
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        card.addView(stepTag)

        val stepTitle = TextView(this).apply {
            text = "Welcome to Cellium"
            setTextColor(Color.WHITE)
            textSize = 21f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(6))
        }
        card.addView(stepTitle)

        val stepBody = TextView(this).apply {
            text = "1. 100% Local Privacy: Chats, personas, and API keys stay on your device.\n\n" +
                "2. Guarded Agent & Shizuku Tools: Privileged shell and file tools require confirmation.\n\n" +
                "3. Official Gemini Flash Latest & Offline Voice: Bundled oh_kay_sell.tflite + 380 expressions.\n\n" +
                "Closing or declining without accepting these terms will immediately exit Cellium."
            setTextColor(Color.parseColor("#E9D5FF"))
            textSize = 12.5f
            background = glassDrawable("#CC090514", "#44A855F7", 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        card.addView(stepBody, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8); bottomMargin = dp(12)
        })

        // Provider Dropdown (Google Gemini as Default!)
        val providerNames = NativeBridge.PROVIDERS.keys.toList()
        val providerSpinner = Spinner(this).apply {
            visibility = View.GONE
            background = glassDrawable("#CC160E2E", "#88A855F7", 10)
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, providerNames)
        }
        card.addView(providerSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        val keyInput = EditText(this).apply {
            hint = "Paste Google Gemini API Key (AIzaSy...)"
            setHintTextColor(Color.parseColor("#77C4B5FD"))
            setTextColor(Color.WHITE)
            textSize = 13f
            visibility = View.GONE
            background = glassDrawable("#CC080512", "#66A855F7", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        providerSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                (view as? TextView)?.setTextColor(Color.WHITE)
                val p = providerNames[position]
                keyInput.hint = when (p) {
                    "Google Gemini" -> "Paste Google Gemini API Key (AIzaSy...)"
                    "Groq" -> "Paste Groq API Key (gsk_...)"
                    "Cerebras" -> "Paste Cerebras API Key (csk-...)"
                    "OpenRouter" -> "Paste OpenRouter API Key (sk-or-v1-...)"
                    else -> "Paste $p API Key"
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        card.addView(keyInput)

        val nameInput = EditText(this).apply {
            hint = "Your Display Name (e.g. Henry)"
            setHintTextColor(Color.parseColor("#77C4B5FD"))
            setTextColor(Color.WHITE)
            textSize = 13f
            visibility = View.GONE
            background = glassDrawable("#CC080512", "#66A855F7", 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        card.addView(nameInput)

        val chkAgree = CheckBox(this).apply {
            text = "I accept the Cellium Terms of Use & Privacy Covenant"
            setTextColor(Color.parseColor("#F5D0FE"))
            textSize = 12.5f
        }
        card.addView(chkAgree)

        var stepIdx = 0
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14), 0, 0)
        }
        btnRow.addView(pillButton("Decline & Exit", UiIcons.Kind.CLOSE) { finishAffinity() })
        btnRow.addView(Space(this).apply { minimumWidth = dp(10) })
        btnRow.addView(pillButton("Accept & Continue", UiIcons.Kind.CHECK, primary = true) {
            if (stepIdx == 0 && !chkAgree.isChecked) {
                GlassMorphToast.show(this, "Please accept the Terms to continue")
                return@pillButton
            }
            stepIdx++
            when (stepIdx) {
                1 -> {
                    stepTag.text = "STEP 2 OF 4  •  WAKE-WORD & 380 EXPRESSIONS"
                    stepTitle.text = "Offline Voice & 5 Avatar Styles"
                    stepBody.text = "Bundled oh_kay_sell.tflite wake-word model, studio audio chimes, and all 5 companion styles (Female, Male, Detailed Female, Detailed Male, Chibi)."
                    chkAgree.visibility = View.GONE
                }
                2 -> {
                    stepTag.text = "STEP 3 OF 4  •  SELECT PROVIDER & API KEY"
                    stepTitle.text = "Choose AI Provider (Gemini Default)"
                    stepBody.text = "Select your provider from the dropdown below and paste your API key. Defaults to Google Gemini (gemini-flash-latest)."
                    providerSpinner.visibility = View.VISIBLE
                    keyInput.visibility = View.VISIBLE
                }
                3 -> {
                    stepTag.text = "STEP 4 OF 4  •  PERSONALIZE YOUR PROFILE"
                    stepTitle.text = "What Should Cel Call You?"
                    stepBody.text = "Enter your display name below to launch Cellium Studio."
                    providerSpinner.visibility = View.GONE
                    keyInput.visibility = View.GONE
                    nameInput.visibility = View.VISIBLE
                }
                else -> {
                    val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
                    val chosenProv = providerNames.getOrElse(providerSpinner.selectedItemPosition) { "Google Gemini" }
                    val cleanKey = NativeBridge.sanitizeKey(keyInput.text.toString())
                    val actualProv = NativeBridge.detectProviderFromKey(cleanKey) ?: chosenProv
                    val defModel = NativeBridge.PROVIDERS[actualProv]?.firstOrNull() ?: "gemini-flash-latest"
                    val ed = prefs.edit()
                        .putBoolean("terms_accepted", true)
                        .putString("selected_provider", actualProv)
                        .putString("selected_model", defModel)
                    if (cleanKey.isNotEmpty()) {
                        NativeBridge.saveApiKey(this, actualProv, cleanKey)
                    }
                    val n = nameInput.text.toString().trim()
                    if (n.isNotEmpty()) ed.putString("user_name", n)
                    ed.apply()
                    topModelPill.text = "$defModel ▾"
                    host.removeView(overlay)
                    refreshEmptyGreeting()
                    SoundFX.play(this, "receive")
                    GlassMorphToast.show(this, "Welcome to Cellium Studio")
                }
            }
        })
        card.addView(btnRow)
        overlay.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return overlay
    }

    // ── Left Navigation Drawer with Crisp Vector Icons (Zero Emojis) ────────
    private fun buildLeftNavDrawer(): View {
        val drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#F4100920", "#77A855F7", 0)
            setPadding(dp(16), dp(22), dp(16), dp(16))
            isClickable = true
        }
        drawer.addView(TextView(this).apply {
            text = "Cellium"
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, UiIcons.Kind.SPARKLE, Color.parseColor("#E879F9"), 20), null, null, null)
            compoundDrawablePadding = dp(8)
        })
        drawer.addView(TextView(this).apply {
            text = "A Made Easy LLM Bridge • 2026"
            setTextColor(Color.parseColor("#C084FC"))
            textSize = 11.5f
            setPadding(0, dp(2), 0, dp(14))
        })

        fun navItem(label: String, icon: UiIcons.Kind, action: () -> Unit) {
            val b = pillButton(label, icon, primary = false) {
                drawerLayout.closeDrawers()
                action()
            }.apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }
            drawer.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(7)
            })
        }

        navItem("New Chat", UiIcons.Kind.PLUS) { showChatWorkspace(); createNewSession() }
        navItem("CelAS Live Voice Call", UiIcons.Kind.WAVEFORM_LIVE) { startActivity(Intent(this, LiveCallActivity::class.java)) }
        navItem("Model Hub & Ping Verifier", UiIcons.Kind.BOLT) { startActivity(Intent(this, ModelHubActivity::class.java)) }
        navItem("Avatar Studio (380 Faces)", UiIcons.Kind.USER) { startActivity(Intent(this, AvatarStudioActivity::class.java)) }
        navItem("Settings & Personas", UiIcons.Kind.SETTINGS) { openSettingsWorkspace() }
        navItem("Floating Pet Companion", UiIcons.Kind.SPARKLE) {
            try {
                startService(Intent(this, PetService::class.java))
                GlassMorphToast.show(this, "Floating Pet Companion active")
            } catch (_: Exception) {
                startActivity(Intent(this, PermissionActivity::class.java))
            }
        }
        // wave11: hide focus
        // navItem("Focus Studio (Pomodoro)"...
        navItem("Analytics Dashboard", UiIcons.Kind.SLIDERS) { openAnalyticsWorkspace() }
        navItem("Permissions & Shizuku", UiIcons.Kind.SHIELD) { startActivity(Intent(this, PermissionActivity::class.java)) }
        navItem("Dev Console & Logs", UiIcons.Kind.TERMINAL) { openDevLogsWorkspace() }

        drawer.addView(Space(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        drawer.addView(pillButton("Free RAM & Cache", UiIcons.Kind.REFRESH, primary = true) {
            System.gc()
            logDev("Freed JVM heap & caches")
            GlassMorphToast.show(this, "RAM & caches cleaned")
        })
        return drawer
    }

    // ── Settings Workspace: Non-Clipping 2-Column Grids + Personas + Sounds ──
    private fun openSettingsWorkspace() {
        workspaceStack.removeAllViews()
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(24))
        }

        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(pillButton("Back", UiIcons.Kind.BACK, primary = true) { showChatWorkspace() })
        hdr.addView(TextView(this).apply {
            text = "  Studio Settings, Personas & Audio"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        page.addView(hdr)

        // 1. Companion Gender & 5 Avatar Styles (2-Column Responsive Grid - Zero Clipping!)
        val curStyle0 = prefs.getString("companion_gender", "Female") ?: "Female"
        val genderCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#E5140D28", "#88A855F7", 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        genderCard.addView(TextView(this).apply {
            text = "Companion Gender & Style ($curStyle0)"
            setTextColor(Color.parseColor("#F5D0FE"))
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        genderCard.addView(TextView(this).apply {
            text = "All 5 desktop styles (76 expressions × 5 = 380 faces) bundled offline:"
            setTextColor(Color.parseColor("#C4B5FD"))
            textSize = 12f
            setPadding(0, dp(2), 0, dp(8))
        })

        val previewCanvas = AvatarCanvas(this).apply {
            showNebula = true
            userZoom = 1.05f
            setStyleAndExpression(curStyle0, listOf("happy", "flirty", "shy", "smug", "shocked", "kawaii", "winking").random())
        }
        genderCard.addView(previewCanvas, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140)).apply {
            bottomMargin = dp(10)
        })

        val styles = AvatarData.STYLES
        var idx = 0
        while (idx < styles.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0..1) {
                if (idx + col < styles.size) {
                    val st = styles[idx + col]
                    val count = AvatarData.listNames(this, st).size
                    val b = pillButton("$st ($count)", UiIcons.Kind.USER, primary = (st == curStyle0)) {
                        prefs.edit().putString("companion_gender", st).apply()
                        openSettingsWorkspace()
                        GlassMorphToast.show(this, "Companion style: $st")
                    }
                    row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (col == 0) rightMargin = dp(8)
                        bottomMargin = dp(8)
                    })
                } else {
                    row.addView(Space(this), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
            }
            genderCard.addView(row)
            idx += 2
        }
        page.addView(genderCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        // 2. Wallpaper & Equal-Weight Dimness Buttons (Fixes "Dee / p / Spa / ce" Squish!)
        // 3. Persona, System Prompt, Temperature Slider & Long-Term Memory Vault (Full PySide6 Parity!)
        val personaCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#E5140D28", "#88A855F7", 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        personaCard.addView(TextView(this).apply {
            text = "Persona, Temperature & Memory Vault"
            setTextColor(Color.parseColor("#F5D0FE"))
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        val promptEdit = EditText(this).apply {
            setText(prefs.getString("custom_system_prompt", personas["Cel (Default)"]) ?: personas["Cel (Default)"])
            setTextColor(Color.WHITE)
            textSize = 12.5f
            minLines = 2
            maxLines = 4
            background = glassDrawable("#CC080512", "#66A855F7", 10)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val pGrid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val pScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        for ((pTitle, pPrompt) in personas) {
            pGrid.addView(pillButton(pTitle) {
                promptEdit.setText(pPrompt)
                prefs.edit().putString("active_persona_name", pTitle).putString("custom_system_prompt", pPrompt).apply()
                GlassMorphToast.show(this, "Persona set: $pTitle")
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
        pScroll.addView(pGrid)
        personaCard.addView(pScroll)
        personaCard.addView(promptEdit)

        // Temperature Slider (0.0 to 1.5)
        val curTemp = prefs.getFloat("temperature", 0.7f)
        val tempLabel = TextView(this).apply {
            text = String.format(Locale.US, "Creativity Temperature: %.2f", curTemp)
            setTextColor(Color.parseColor("#DDD6FE"))
            textSize = 12f
            setPadding(0, dp(10), 0, dp(4))
        }
        personaCard.addView(tempLabel)
        val tempSeek = SeekBar(this).apply {
            max = 150
            progress = (curTemp * 100f).toInt().coerceIn(0, 150)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val tVal = progress / 100f
                    tempLabel.text = String.format(Locale.US, "Creativity Temperature: %.2f", tVal)
                    prefs.edit().putFloat("temperature", tVal).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    SoundFX.play(this@MainActivity, "click")
                }
            })
        }
        personaCard.addView(tempSeek)

        // Long-Term Memory Vault (Injected into System Prompt)
        personaCard.addView(TextView(this).apply {
            text = "Long-Term Memory Facts (Cel remembers these across all chats):"
            setTextColor(Color.parseColor("#DDD6FE"))
            textSize = 12f
            setPadding(0, dp(8), 0, dp(4))
        })
        val memEdit = EditText(this).apply {
            hint = "e.g. Studying Physics & Python, loves dark glass UI..."
            setHintTextColor(Color.parseColor("#77C4B5FD"))
            setText(prefs.getString("user_memory_vault", "") ?: "")
            setTextColor(Color.WHITE)
            textSize = 12.5f
            minLines = 2
            maxLines = 4
            background = glassDrawable("#CC080512", "#66A855F7", 10)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        personaCard.addView(memEdit)

        personaCard.addView(pillButton("Save Persona, Temp & Memory", UiIcons.Kind.CHECK, primary = true) {
            prefs.edit()
                .putString("custom_system_prompt", promptEdit.text.toString().trim())
                .putString("user_memory_vault", memEdit.text.toString().trim())
                .apply()
            GlassMorphToast.show(this, "Saved Persona & Memory Vault")
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        page.addView(personaCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        // 4. Wake-Word & Profile Card
        val wakeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#E5140D28", "#88A855F7", 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val tfliteKb = runCatching { assets.open("models/oh_kay_sell.tflite").use { it.available() / 1024 } }.getOrDefault(105)
        wakeCard.addView(TextView(this).apply {
            text = "Wake-Word (oh_kay_sell.tflite • $tfliteKb KB) & Profile"
            setTextColor(Color.parseColor("#F5D0FE"))
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        wakeCard.addView(CheckBox(this).apply {
            text = "Enable Background 'Okay Cel' Wake-Word Listening"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("wakeword_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("wakeword_enabled", checked).apply()
            }
        })
        val nameEdit = EditText(this).apply {
            setText(prefs.getString("user_name", "Henry") ?: "Henry")
            setTextColor(Color.WHITE)
            background = glassDrawable("#CC080512", "#66A855F7", 10)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        wakeCard.addView(nameEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6); bottomMargin = dp(8)
        })
        val profBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profBtns.addView(pillButton("Save Name", UiIcons.Kind.CHECK, primary = true) {
            val n = nameEdit.text.toString().trim().ifEmpty { "Henry" }
            prefs.edit().putString("user_name", n).apply()
            GlassMorphToast.show(this, "Saved display name: $n")
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        profBtns.addView(pillButton("Setup Wizard", UiIcons.Kind.SHIELD) {
            wallRoot.addView(buildFullWindowOnboardingOverlay(wallRoot))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        wakeCard.addView(profBtns)
        page.addView(wakeCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        scroll.addView(page)
        workspaceStack.addView(scroll)
    }

    // ── Right History Drawer ────────────────────────────────────────────────
    private fun buildRightHistoryDrawer(): View {
        val drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#F4100920", "#77A855F7", 0)
            setPadding(dp(14), dp(22), dp(14), dp(14))
            isClickable = true
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(TextView(this).apply {
            text = "Recent Chats"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hdr.addView(pillButton("New", UiIcons.Kind.PLUS, primary = true) {
            drawerLayout.closeDrawers()
            showChatWorkspace()
            createNewSession()
        })
        drawer.addView(hdr)

        val scroll = ScrollView(this).apply { setPadding(0, dp(12), 0, 0) }
        rightHistoryLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(rightHistoryLayout)
        drawer.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return drawer
    }

    private fun refreshHistoryDrawer() {
        rightHistoryLayout.removeAllViews()
        val ordered = sessions.values.sortedWith(compareByDescending<ChatSession> { it.pinned }.thenByDescending { it.lastActive })
        for (ses in ordered) {
            val isCur = ses.id == currentSid
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glassDrawable(if (isCur) "#669333EA" else "#33181030", if (isCur) "#E879F9" else "#44A855F7", 12)
                setPadding(dp(10), dp(8), dp(8), dp(8))
            }
            val titleTv = TextView(this).apply {
                text = (if (ses.pinned) "[Pinned] " else "") + ses.title
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.create(Typeface.SANS_SERIF, if (isCur) Typeface.BOLD else Typeface.NORMAL)
                setOnClickListener {
                    drawerLayout.closeDrawers()
                    showChatWorkspace()
                    switchSession(ses.id)
                }
                setOnLongClickListener { showSessionContextMenu(ses); true }
            }
            row.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(vectorIconBtn(UiIcons.Kind.SLIDERS, 30) { showSessionContextMenu(ses) }, LinearLayout.LayoutParams(dp(30), dp(30)))
            rightHistoryLayout.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
    }

    private fun showSessionContextMenu(ses: ChatSession) {
        val options = arrayOf(
            if (ses.pinned) "Unpin Chat" else "Pin Chat",
            "Rename Chat",
            "AI Name Chat",
            "Duplicate Chat",
            "Export Chat to Clipboard (Markdown)",
            "Delete Chat"
        )
        android.app.AlertDialog.Builder(this)
            .setTitle(ses.title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> { ses.pinned = !ses.pinned; saveSessionsToDisk(); refreshHistoryDrawer() }
                    1 -> {
                        val inp = EditText(this).apply { setText(ses.title) }
                        android.app.AlertDialog.Builder(this).setTitle("Rename Chat").setView(inp)
                            .setPositiveButton("Save") { _, _ ->
                                val t = inp.text.toString().trim()
                                if (t.isNotEmpty()) { ses.title = t; saveSessionsToDisk(); refreshHistoryDrawer() }
                            }.show()
                    }
                    2 -> {
                        val firstUser = ses.memory.firstOrNull { it.role == "user" }?.content ?: ses.title
                        val words = firstUser.replace(Regex("[^A-Za-z0-9 ]"), " ").trim().split(Regex("\\s+")).take(4)
                        ses.title = if (words.isNotEmpty()) words.joinToString(" ").replaceFirstChar { it.uppercase() } else "AI Topic Chat"
                        saveSessionsToDisk(); refreshHistoryDrawer()
                    }
                    3 -> {
                        val newId = "ses_" + System.currentTimeMillis()
                        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                        sessions[newId] = ChatSession(newId, "${ses.title} (Copy)", nowStr, nowStr, ses.pinned, ses.memory.map { it.copy() }.toMutableList())
                        switchSession(newId); saveSessionsToDisk(); refreshHistoryDrawer()
                    }
                    4 -> {
                        val sb = StringBuilder("# ").append(ses.title).append("\n\n")
                        for (t in ses.memory) {
                            sb.append("### ").append(if (t.role == "user") "You" else "Cel (${t.model})").append(" • ").append(t.time).append("\n")
                            sb.append(t.content).append("\n\n")
                        }
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("chat_export", sb.toString()))
                        GlassMorphToast.show(this, "Exported Markdown to clipboard")
                    }
                    5 -> {
                        val orderedIds = sessions.values.sortedWith(compareByDescending<ChatSession> { it.pinned }.thenByDescending { it.lastActive }).map { it.id }
                        val idx = orderedIds.indexOf(ses.id)
                        sessions.remove(ses.id)
                        if (sessions.isEmpty()) createNewSession()
                        else if (currentSid == ses.id) {
                            val rem = orderedIds.filter { it != ses.id }
                            switchSession(if (idx >= 0 && idx < rem.size) rem[idx] else rem.last())
                        }
                        saveSessionsToDisk(); refreshHistoryDrawer()
                    }
                }
            }.show()
    }

    // ── Google Gemini Official Style Chat Workspace & Bottom Composer ───────
    private fun buildChatWorkspace(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
        }

        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val curStyle = prefs.getString("companion_gender", "Female") ?: "Female"

        emptyStateLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = glassDrawable("#B8120B24", "#55A855F7", 22)
            setPadding(dp(16), dp(16), dp(16), dp(18))
        }
        emptyAvatarPreview = AvatarCanvas(this).apply {
            showNebula = true
            userZoom = 1.08f
            setStyleAndExpression(curStyle, listOf("happy", "flirty", "shy", "smug", "shocked", "kawaii", "winking").random())
        }
        emptyStateLayout.addView(emptyAvatarPreview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(155)))

        emptyGreetingTitle = TextView(this).apply {
            text = "Hello, Henry"
            setTextColor(Color.WHITE)
            textSize = 19f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, dp(6), 0, 0)
        }
        emptyGreetingSub = TextView(this).apply {
            text = "Style: $curStyle • Tap Live in the bottom bar for voice & vision."
            setTextColor(Color.parseColor("#D8B4FE"))
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        emptyStateLayout.addView(emptyGreetingTitle)
        emptyStateLayout.addView(emptyGreetingSub)
        root.addView(emptyStateLayout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        chatScroll = ScrollView(this).apply { isFillViewport = true }
        chatListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(6), dp(2), dp(12))
        }
        chatScroll.addView(chatListLayout)
        root.addView(chatScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        queueBarLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = glassDrawable("#EE1B1035", "#C084FC", 14)
            setPadding(dp(12), dp(8), dp(10), dp(8))
        }
        queueTextLabel = TextView(this).apply {
            text = "Queued (1): ..."
            setTextColor(Color.parseColor("#F5D0FE"))
            textSize = 12f
        }
        queueBarLayout.addView(queueTextLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        queueBarLayout.addView(pillButton("Undo & Edit", UiIcons.Kind.BACK, primary = true) {
            if (messageQueue.isNotEmpty()) {
                val popped = messageQueue.removeAt(0)
                val curDraft = inputEdit.text.toString().trim()
                val combined = if (curDraft.isNotEmpty()) "$curDraft\n${popped.text}" else popped.text
                inputEdit.setText(combined)
                inputEdit.setSelection(combined.length)
                refreshQueueBar()
            }
        })
        root.addView(queueBarLayout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        // Non-Clipping 3-Item Equal-Width Mode Strip above Bottom Composer
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(6))
        }
        val btnThink = pillButton("Think: $thinkingLevel", UiIcons.Kind.SPARKLE) {}
        btnThink.setOnClickListener {
            SoundFX.play(this, "click")
            wave8SaveThink(thinkingLevel)  // wave8: think save
            val levels = listOf("Off", "Low", "Medium", "High")
            thinkingLevel = levels[(levels.indexOf(thinkingLevel) + 1) % levels.size]
            btnThink.text = "Think: $thinkingLevel"
        }
        modeRow.addView(btnThink, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })

        val btnAgent = pillButton("Agent: OFF", UiIcons.Kind.TERMINAL) {}
        btnAgent.setOnClickListener {
            SoundFX.play(this, "click")
            agentModeEnabled = !agentModeEnabled
            btnAgent.text = if (agentModeEnabled) "Agent: ON" else "Agent: OFF"
        }
        modeRow.addView(btnAgent, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })

        val btnStyleQuick = pillButton(curStyle, UiIcons.Kind.USER) { openSettingsWorkspace() }
        modeRow.addView(btnStyleQuick, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(modeRow)

        // Google Gemini Official Bottom Composer Bar (Input + Send + Prominent Live Mode Waveform Button)
        val inputPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable("#EE150D2A", "#99A855F7", 26)
            setPadding(dp(14), dp(6), dp(8), dp(6))
        }
        inputEdit = EditText(this).apply {
            hint = "Ask Cellium..."
            setHintTextColor(Color.parseColor("#99C4B5FD"))
            setTextColor(Color.WHITE)
            textSize = 14.5f
            background = null
            maxLines = 4
        }
        inputPill.addView(inputEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        sendBtn = vectorIconBtn(UiIcons.Kind.SEND, 40, primary = true) { onSendOrStopClicked() }
        inputPill.addView(liveBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        runCatching { (liveBtn.layoutParams as? ViewGroup.LayoutParams)?.let { it.width = dp(34); it.height = dp(34); liveBtn.layoutParams = it } }
        inputPill.addView(sendBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(6) })

        // Prominent Google Gemini-Style Live Mode Waveform Button right next to Send!
        val liveBtn = Button(this).apply {
            text = "Live"
            isAllCaps = false
            isSingleLine = true
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, UiIcons.Kind.WAVEFORM_LIVE, Color.WHITE, 16), null, null, null)
            compoundDrawablePadding = dp(5)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#EC4899"), Color.parseColor("#8B5CF6"))
            ).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#F9A8D4"))
            }
            setOnClickListener {
                SoundFX.play(context, "live")
                startActivity(Intent(this@MainActivity, LiveCallActivity::class.java))
            }
        }
        root.addView(inputPill)

        return root
    }

    private fun renderConversation() {
        val ses = sessions[currentSid] ?: return
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val curModel = prefs.getString("selected_model", "gemini-flash-latest") ?: "gemini-flash-latest"
        topModelPill.text = "$curModel ▾"

        chatListLayout.removeAllViews()
        if (ses.memory.isEmpty()) {
            emptyStateLayout.visibility = View.VISIBLE
            refreshEmptyGreeting()
            return
        }
        emptyStateLayout.visibility = View.GONE
        for ((idx, turn) in ses.memory.withIndex()) {
            chatListLayout.addView(buildMessageBubble(ses, turn, idx))
        }
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun buildMessageBubble(ses: ChatSession, turn: ChatTurn, turnIdx: Int): View {
        val isUser = turn.role == "user"
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(dp(4), dp(4), dp(4), dp(6))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable(
                if (isUser) "#DF2E1C4A" else "#E6130C24",
                if (isUser) "#77C084FC" else "#889333EA",
                20
            )
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        var openAnchor: String? = null
        val topInfoSlot = FrameLayout(this)
        val bottomInfoSlot = FrameLayout(this)

        fun buildInfoBox(): View {
            val words = turn.content.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.size
            val speed = String.format(Locale.US, "%.1f", turn.tokens / turn.thinkTime.coerceAtLeast(0.1f))
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = glassDrawable("#F20C0818", "#9333EA", 10)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                for (line in listOf(
                    "Model: ${turn.model}",
                    "Tokens: ${turn.tokens}  •  Speed: $speed tok/s",
                    "Think Time: ${turn.thinkTime}s  •  Words: $words  •  ${turn.time}"
                )) {
                    addView(TextView(this@MainActivity).apply {
                        text = line
                        setTextColor(Color.parseColor("#E9D5FF"))
                        textSize = 11.5f
                    })
                }
            }
        }

        fun toggleInfoDrawer(anchor: String) {
            SoundFX.play(this, "click")
            topInfoSlot.removeAllViews()
            bottomInfoSlot.removeAllViews()
            if (openAnchor == anchor) { openAnchor = null; return }
            openAnchor = anchor
            if (anchor == "top") topInfoSlot.addView(buildInfoBox()) else bottomInfoSlot.addView(buildInfoBox())
        }

        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(TextView(this).apply {
            text = (if (isUser) "You" else "Cel") + "  •  " + turn.time
            setTextColor(Color.parseColor("#C084FC"))
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        var rawMode = false
        val bodyContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun miniVectorBtn(icon: UiIcons.Kind, onClick: () -> Unit): ImageView {
            return ImageView(this).apply {
                setImageDrawable(UiIcons.drawable(context, icon, Color.parseColor("#E9D5FF"), 15))
                setPadding(dp(6), dp(3), dp(6), dp(3))
                setOnClickListener {
                    SoundFX.play(context, "click")
                    onClick()
                }
            }
        }

        if (!isUser) {
            hdr.addView(miniVectorBtn(UiIcons.Kind.SPARKLE) { toggleInfoDrawer("top") })
            hdr.addView(miniVectorBtn(UiIcons.Kind.VOLUME) {
                tts?.speak(turn.content.replace(Regex("<think>[\\s\\S]*?</think>"), ""), TextToSpeech.QUEUE_FLUSH, null, "utt_$turnIdx")
            })
        }
        hdr.addView(miniVectorBtn(UiIcons.Kind.EYE) {
            rawMode = !rawMode
            populateBubbleBody(bodyContainer, turn, rawMode)
        })
        hdr.addView(miniVectorBtn(UiIcons.Kind.COPY) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("cellium", turn.content))
            GlassMorphToast.show(this, "Copied to clipboard")
        })
        hdr.addView(miniVectorBtn(UiIcons.Kind.EDIT) {
            editingTurnIndex = turnIdx
            inputEdit.setText(turn.content)
            inputEdit.setSelection(turn.content.length)
            GlassMorphToast.show(this, if (isUser) "Editing message"
                // wave11: autosend
                if (isUser && txt != turn.content) {
                    runCatching { dispatchLiveTurn(txt) }
                } else "Editing Cel reply in-place")
        })
        if (!isUser) {
            hdr.addView(miniVectorBtn(UiIcons.Kind.BRANCH) { branchChatAt(ses, turnIdx) })
        }

        card.addView(hdr)
        card.addView(topInfoSlot)
        populateBubbleBody(bodyContainer, turn, rawMode = false)
        card.addView(bodyContainer)
        card.addView(bottomInfoSlot)
        outer.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (!isUser) {
            val bookmarkTab = TextView(this).apply {
                text = "Info"
                setTextColor(Color.parseColor("#F3E8FF"))
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, UiIcons.Kind.BOOKMARK, Color.parseColor("#F3E8FF"), 12), null, null, null)
                compoundDrawablePadding = dp(4)
                setPadding(dp(10), dp(3), dp(10), dp(5))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.parseColor("#EA4C1D95"), Color.parseColor("#F59333EA"))
                ).apply {
                    cornerRadii = floatArrayOf(dp(2).toFloat(), dp(2).toFloat(), dp(2).toFloat(), dp(2).toFloat(), dp(10).toFloat(), dp(10).toFloat(), dp(10).toFloat(), dp(10).toFloat())
                    setStroke(dp(1), Color.parseColor("#A6D8B4FE"))
                }
                setOnClickListener { toggleInfoDrawer("bottom") }
            }
            outer.addView(bookmarkTab, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END; rightMargin = dp(16)
            })
        }
        return outer
    }

    private fun populateBubbleBody(container: LinearLayout, turn: ChatTurn, rawMode: Boolean) {
        container.removeAllViews()
        if (rawMode) {
            container.addView(TextView(this).apply {
                text = turn.content
                setTextColor(Color.parseColor("#C4B5FD"))
                typeface = Typeface.MONOSPACE
                textSize = 12f
                background = glassDrawable("#CC080512", "#66A855F7", 10)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            })
            return
        }

        var display = turn.content
        val thinkRegex = Regex("<think>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)
        val thoughts = thinkRegex.findAll(display).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
        display = thinkRegex.replace(display, "").trim()
        display = display.replace(Regex("(?im)^\\s*mood\\s*:[^\\n]*\\n?"), "").trim()

        if (thoughts.isNotEmpty()) {
            val thoughtBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = glassDrawable("#B3140E26", "#66A855F7", 10)
                setPadding(dp(10), dp(6), dp(10), dp(6))
            }
            val thoughtBody = TextView(this).apply {
                text = thoughts.joinToString("\n\n")
                setTextColor(Color.parseColor("#A7F3D0"))
                typeface = Typeface.MONOSPACE
                textSize = 11.5f
                visibility = View.GONE
                setPadding(0, dp(6), 0, 0)
            }
            val hdrBtn = TextView(this).apply {
                text = "Thought Process & Reasoning (Tap to Expand)"
                setTextColor(Color.parseColor("#C084FC"))
                textSize = 11.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setCompoundDrawablesWithIntrinsicBounds(UiIcons.drawable(context, UiIcons.Kind.SPARKLE, Color.parseColor("#C084FC"), 13), null, null, null)
                compoundDrawablePadding = dp(6)
                setOnClickListener {
                    thoughtBody.visibility = if (thoughtBody.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            }
            thoughtBox.addView(hdrBtn)
            thoughtBox.addView(thoughtBody)
            container.addView(thoughtBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4); bottomMargin = dp(6)
            })
        }

        val parts = display.split("```")
        for (i in parts.indices) {
            val chunk = parts[i]
            if (i % 2 == 0) {
                val clean = chunk.trim()
                if (clean.isNotEmpty()) {
                    container.addView(TextView(this).apply {
                        text = CelMarkdown.toSpanned(clean)
                        setTextColor(Color.parseColor("#F8F4FF"))
                        textSize = 14f
                        setLineSpacing(0f, 1.25f)
                        setPadding(0, dp(4), 0, dp(4))
                    })
                }
            } else {
                val firstNl = chunk.indexOf("\n")
                val lang = if (firstNl >= 0) chunk.substring(0, firstNl).trim() else ""
                val codeText = if (firstNl >= 0) chunk.substring(firstNl + 1).trim() else chunk.trim()
                container.addView(buildCodeCard(lang, codeText, turn))
            }
        }
    }

    private fun buildCodeCard(lang: String, code: String, turn: ChatTurn): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#F00C0916", "#9333EA", 12)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val cleanLang = lang.trim().lowercase()
        hdr.addView(TextView(this).apply {
            text = if (cleanLang.isEmpty() || cleanLang == "code") "Text Block" else cleanLang.uppercase()
            setTextColor(Color.parseColor("#C084FC"))
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val codeView = TextView(this).apply {
            text = code
            setTextColor(Color.parseColor("#4ADE80"))
            typeface = Typeface.MONOSPACE
            textSize = 12f
            maxLines = 9
            setPadding(0, dp(6), 0, dp(6))
        }
        val consoleView = TextView(this).apply {
            text = ""
            visibility = View.GONE
            setTextColor(Color.parseColor("#38BDF8"))
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            background = glassDrawable("#CC06040E", "#44A855F7", 8)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        var expanded = false
        hdr.addView(pillButton("Expand") { expanded = !expanded; codeView.maxLines = if (expanded) 200 else 9 })
        hdr.addView(Space(this).apply { minimumWidth = dp(6) })
        hdr.addView(pillButton("Copy", UiIcons.Kind.COPY) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("code", code))
            GlassMorphToast.show(this, "Code copied")
        })
        hdr.addView(Space(this).apply { minimumWidth = dp(6) })
        hdr.addView(pillButton("Run", UiIcons.Kind.PLAY, primary = true) {
            consoleView.visibility = View.VISIBLE
            consoleView.text = "Executing via Shizuku / Shell..."
            scope.launch {
                val (out, rc) = withContext(Dispatchers.IO) { NativeBridge.runCommand(code) }
                val report = "$out\n\nExit code: $rc"
                consoleView.text = report
                turn.codeRunLog = "[Last Code Execution Output]:\n$report"
                saveSessionsToDisk()
            }
        })
        card.addView(hdr); card.addView(codeView); card.addView(consoleView)
        return card
    }

    private fun branchChatAt(ses: ChatSession, upToIdx: Int) {
        val newId = "branch_" + System.currentTimeMillis()
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sliced = ses.memory.take(upToIdx + 1).map { it.copy() }.toMutableList()
        sessions[newId] = ChatSession(newId, "${ses.title} (Branch)", nowStr, nowStr, pinned = true, memory = sliced)
        switchSession(newId); saveSessionsToDisk(); refreshHistoryDrawer()
        GlassMorphToast.show(this, "Branched chat pinned to top of Recent Chats")
    }

    private fun onSendOrStopClicked() {
        val ses = sessions[currentSid] ?: return
        val editIdx = editingTurnIndex
        if (editIdx != null) {
            val newTxt = inputEdit.text.toString().trim()
            if (newTxt.isNotEmpty() && editIdx in ses.memory.indices) {
                ses.memory[editIdx].content = newTxt
                editingTurnIndex = null
                inputEdit.setText("")
                saveSessionsToDisk(); renderConversation()
                GlassMorphToast.show(this, "Saved edit in-place")
            }
            return
        }
        val text = inputEdit.text.toString().trim()
        if (text.isEmpty()) return
        inputEdit.setText("")
        SoundFX.play(this, "send")
        if (isGenerating) {
            messageQueue.add(QueuedPrompt(text))
            refreshQueueBar()
            return
        }
        dispatchChatTurn(text)
    }

    private fun refreshQueueBar() {
        if (messageQueue.isEmpty()) queueBarLayout.visibility = View.GONE
        else {
            queueBarLayout.visibility = View.VISIBLE
            queueTextLabel.text = "Queued (${messageQueue.size}): ${messageQueue.first().text}"
        }
    }

    private fun dispatchChatTurn(userText: String) {
        val ses = sessions[currentSid] ?: return
        val nowHm = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        ses.memory.add(ChatTurn("user", userText, nowHm))
        if (ses.title == "New Chat" && ses.memory.size == 1) ses.title = userText.take(24)
        ses.lastActive = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val prefProv = prefs.getString("selected_provider", "Google Gemini") ?: "Google Gemini"
        val prefMod = prefs.getString("selected_model", "gemini-flash-latest") ?: "gemini-flash-latest"
        val (provider, modelName, apiKey) = NativeBridge.resolveActiveEndpoint(this, prefProv, prefMod)

        val placeholder = ChatTurn("assistant", "Cel is reasoning ($thinkingLevel thinking)...", nowHm, model = modelName)
        ses.memory.add(placeholder)
        renderConversation()

        isGenerating = true
        val t0 = SystemClock.uptimeMillis()

        scope.launch {
            val reply = withContext(Dispatchers.IO) {
                executeModelTurnHttp(ses, provider, modelName, apiKey)
            }
            val elapsedSec = ((SystemClock.uptimeMillis() - t0) / 1000f).coerceAtLeast(0.2f)
            val estTokens = (reply.split(Regex("\\s+")).size * 1.35f).toInt().coerceAtLeast(6)
            placeholder.content = reply
            placeholder.thinkTime = (Math.round(elapsedSec * 10f) / 10f)
            placeholder.tokens = estTokens
            recordAnalyticsTurn(modelName, estTokens, placeholder.thinkTime)

            isGenerating = false
            SoundFX.play(this@MainActivity, "receive")
            saveSessionsToDisk()
            renderConversation()

            if (messageQueue.isNotEmpty()) {
                val nextPrompt = messageQueue.removeAt(0)
                refreshQueueBar()
                dispatchChatTurn(nextPrompt.text)
            }
        }
    }

    private fun executeModelTurnHttp(ses: ChatSession, provider: String, model: String, apiKey: String): String {
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val userName = prefs.getString("user_name", "Henry") ?: "Henry"
        val style = prefs.getString("companion_gender", "Female") ?: "Female"
        val customPersona = prefs.getString("custom_system_prompt", personas["Cel (Default)"]) ?: personas["Cel (Default)"]!!
        val memoryVault = (prefs.getString("user_memory_vault", "") ?: "").trim()
        val tempVal = prefs.getFloat("temperature", 0.7f).toDouble()
        val thinkRule = when (thinkingLevel) {
            "Off" -> "Do NOT output <think> tags. Answer directly."
            "Low" -> "Think briefly in 1-2 sentences inside <think>...</think> before your answer."
            "Medium" -> "Reason step-by-step inside <think>...</think> before your final answer."
            else -> "Perform deep multi-angle verification inside <think>...</think> before answering."
        }
        val memSuffix = if (memoryVault.isNotEmpty()) " [User Memory Vault: $memoryVault]" else ""
        val sysPrompt = "$customPersona (Companion style: $style, chatting with $userName).$memSuffix $thinkRule"

        // If user entered a bare key while writing in chat (e.g., pasted AIzaSy... or gsk_... directly into chat!), auto-save it!
        val lastUserMsg = ses.memory.dropLast(1).lastOrNull()?.content?.trim() ?: ""
        val autoDetected = NativeBridge.detectProviderFromKey(lastUserMsg)
        if (autoDetected != null && !lastUserMsg.contains(" ")) {
            NativeBridge.saveApiKey(this, autoDetected, lastUserMsg)
            val defM = NativeBridge.PROVIDERS[autoDetected]?.firstOrNull() ?: "gemini-flash-latest"
            prefs.edit().putString("selected_provider", autoDetected).putString("selected_model", defM).apply()
            return "Saved your **$autoDetected** API key automatically! Send your message now and I will reply using `$defM`."
        }

        if (apiKey.isBlank() && provider != "Cerebras") {
            return "<think>No API key configured for $provider ($model).</think>\n" +
                "Hello $userName - tap **$model ▾** at the top (or open **Model Hub**) to paste your **$provider** API key, or paste your `AIza...` / `gsk_...` key right here in chat and I will configure it automatically."
        }

        try {
            if (provider == "Google Gemini") {
                val cleanModel = model.substringBefore(" ").removePrefix("models/").trim().ifEmpty { "gemini-flash-latest" }
                val encKey = URLEncoder.encode(apiKey, "UTF-8")
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$encKey"
                val transcript = StringBuilder().append(sysPrompt).append("\n\n")
                for (m in ses.memory.dropLast(1).takeLast(8)) {
                    transcript.append(m.role.uppercase()).append(": ").append(m.content).append("\n")
                    if (m.codeRunLog.isNotEmpty()) transcript.append(m.codeRunLog).append("\n")
                }
                val body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", transcript.toString())))))
                    .put("generationConfig", JSONObject().put("temperature", tempVal))
                val (code, raw) = NativeBridge.postJson(url, mapOf("x-goog-api-key" to apiKey), body.toString())
                if (code in 200..299) {
                    return JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                }
                if (cleanModel != "gemini-2.5-flash" && (code == 404 || code == 400)) {
                    val fbUrl = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$encKey"
                    val (fbCode, fbRaw) = NativeBridge.postJson(fbUrl, mapOf("x-goog-api-key" to apiKey), body.toString())
                    if (fbCode in 200..299) {
                        return JSONObject(fbRaw).getJSONArray("candidates").getJSONObject(0)
                            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                    }
                }
                return "API Error (HTTP $code on $cleanModel): Please verify your $provider key in Model Hub or tap 'Ping All Models' to test active models."
            } else {
                val baseUrl = when (provider) {
                    "Groq" -> "https://api.groq.com/openai/v1/chat/completions"
                    "Cerebras" -> "https://api.cerebras.ai/v1/chat/completions"
                    "DeepSeek" -> "https://api.deepseek.com/v1/chat/completions"
                    "Mistral" -> "https://api.mistral.ai/v1/chat/completions"
                    else -> "https://openrouter.ai/api/v1/chat/completions"
                }
                val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", sysPrompt))
                for (m in ses.memory.dropLast(1).takeLast(8)) {
                    val c = if (m.codeRunLog.isNotEmpty()) "${m.content}\n\n${m.codeRunLog}" else m.content
                    msgs.put(JSONObject().put("role", m.role).put("content", c))
                }
                val payload = JSONObject().put("model", model).put("messages", msgs).put("temperature", tempVal)
                val (code, raw) = NativeBridge.postJson(baseUrl, mapOf("Authorization" to "Bearer $apiKey"), payload.toString())
                if (code in 200..299) {
                    return JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                }
                return "API Error (HTTP $code on $provider / $model): Tap 'Ping All Models' in Model Hub to verify your key."
            }
        } catch (e: Exception) {
            return "Network error: ${e.message}"
        }
    }

    private fun openFocusStudioWorkspace() {
        workspaceStack.removeAllViews()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(pillButton("Back", UiIcons.Kind.BACK, primary = true) { showChatWorkspace() })
        hdr.addView(TextView(this).apply {
            text = "  Focus Studio & Pomodoro"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        page.addView(hdr)

        var totalSec = 25 * 60
        var remSec = totalSec
        var running = false

        val timerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = glassDrawable("#E5150D2A", "#99A855F7", 20)
            setPadding(dp(20), dp(22), dp(20), dp(22))
        }
        val timeTv = TextView(this).apply {
            text = "25:00"
            setTextColor(Color.WHITE)
            textSize = 42f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        timerCard.addView(TextView(this).apply {
            text = "DEEP FOCUS SESSION"
            setTextColor(Color.parseColor("#E879F9"))
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        timerCard.addView(timeTv)

        fun updateClockLabel() {
            timeTv.text = String.format(Locale.US, "%02d:%02d", remSec / 60, remSec % 60)
        }
        val tickRunnable = object : Runnable {
            override fun run() {
                if (running && remSec > 0) {
                    remSec--; updateClockLabel(); timeTv.postDelayed(this, 1000L)
                } else if (running && remSec == 0) {
                    running = false; SoundFX.play(this@MainActivity, "receive")
                    GlassMorphToast.show(this@MainActivity, "Focus round complete")
                }
            }
        }
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(10))
        }
        for ((i, pair) in listOf("25m" to 25, "50m" to 50, "15m" to 15).withIndex()) {
            presetRow.addView(pillButton(pair.first) {
                running = false; totalSec = pair.second * 60; remSec = totalSec; updateClockLabel()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i < 2) rightMargin = dp(6) })
        }
        timerCard.addView(presetRow)

        val ctlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ctlRow.addView(pillButton("Start / Pause", UiIcons.Kind.PLAY, primary = true) {
            running = !running; if (running) timeTv.postDelayed(tickRunnable, 1000L)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        ctlRow.addView(pillButton("Reset", UiIcons.Kind.REFRESH) {
            running = false; remSec = totalSec; updateClockLabel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        timerCard.addView(ctlRow)
        page.addView(timerCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        workspaceStack.addView(page)
    }

    private fun recordAnalyticsTurn(model: String, tokens: Int, seconds: Float) {
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString("analytics_turns", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        arr.put(JSONObject().put("day", day).put("model", model).put("tokens", tokens).put("seconds", seconds.toDouble()))
        prefs.edit().putString("analytics_turns", arr.toString()).apply()
    }

    private fun openAnalyticsWorkspace() {
        workspaceStack.removeAllViews()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(pillButton("Back", UiIcons.Kind.BACK, primary = true) { showChatWorkspace() })
        hdr.addView(TextView(this).apply {
            text = "  Token & Speed Analytics"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        page.addView(hdr)

        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString("analytics_turns", "[]") ?: "[]") }.getOrDefault(JSONArray())
        var totalTokens = 0; var totalSec = 0.0
        val byModel = linkedMapOf<String, Int>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val tok = o.optInt("tokens", 0)
            totalTokens += tok; totalSec += o.optDouble("seconds", 1.0)
            val m = o.optString("model", "gemini-flash-latest")
            byModel[m] = (byModel[m] ?: 0) + tok
        }
        val avgSpeed = if (totalSec > 0) String.format(Locale.US, "%.1f tok/s", totalTokens / totalSec) else "0.0 tok/s"
        val kpiCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#E5150D2A", "#88A855F7", 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        kpiCard.addView(TextView(this).apply {
            text = "Turns: ${arr.length()}   •   Tokens: $totalTokens   •   Avg Speed: $avgSpeed"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        for ((m, tok) in byModel) {
            kpiCard.addView(TextView(this).apply {
                text = "$m  -  $tok tokens"
                setTextColor(Color.parseColor("#E9D5FF"))
                textSize = 12.5f
                setPadding(0, dp(6), 0, 0)
            })
        }
        page.addView(kpiCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        workspaceStack.addView(page)
    }

    private fun openDevLogsWorkspace() {
        workspaceStack.removeAllViews()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hdr.addView(pillButton("Back", UiIcons.Kind.BACK, primary = true) { showChatWorkspace() })
        hdr.addView(TextView(this).apply {
            text = "  Dev Console & Logs"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })
        page.addView(hdr)
        val logScroll = ScrollView(this).apply {
            background = glassDrawable("#EE080512", "#66A855F7", 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        logScroll.addView(TextView(this).apply {
            text = if (devLogs.isEmpty()) "No log entries yet." else devLogs.joinToString("\n")
            setTextColor(Color.parseColor("#4ADE80"))
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
        })
        page.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(12) })
        workspaceStack.addView(page)
    }

    private fun showChatWorkspace() {
        workspaceStack.removeAllViews()
        workspaceStack.addView(buildChatWorkspace())
        renderConversation()
    }

    private fun refreshEmptyGreeting() {
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val userName = prefs.getString("user_name", "Henry")?.takeIf { it.isNotBlank() } ?: "Henry"
        val curStyle = prefs.getString("companion_gender", "Female") ?: "Female"
        val pick = greetingsPool.random()
        emptyGreetingTitle.text = pick.first.replace("{name}", userName)
        emptyGreetingSub.text = "Style: $curStyle • ${pick.second.replace("{name}", userName)}"
        if (::emptyAvatarPreview.isInitialized) emptyAvatarPreview.setStyleAndExpression(curStyle, listOf("happy", "flirty", "shy", "smug", "shocked", "kawaii", "winking").random())
    }

    private fun createNewSession() {
        val id = "ses_" + System.currentTimeMillis()
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sessions[id] = ChatSession(id, "New Chat", nowStr, nowStr)
        currentSid = id
        saveSessionsToDisk()
        renderConversation()
    }

    private fun switchSession(sid: String) {
        if (!sessions.containsKey(sid)) {
            if (sessions.isEmpty()) createNewSession() else currentSid = sessions.keys.first()
        } else currentSid = sid
        renderConversation()
    }

    private fun loadSessionsFromDisk() {
        val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("sessions_json", "") ?: ""
        if (raw.isNotBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getString("id")
                    val ses = ChatSession(id, o.optString("title", "Chat"), o.optString("created", ""), o.optString("lastActive", ""), o.optBoolean("pinned", false))
                    val mArr = o.optJSONArray("memory") ?: JSONArray()
                    for (j in 0 until mArr.length()) {
                        val mo = mArr.getJSONObject(j)
                        ses.memory.add(ChatTurn(mo.optString("role", "user"), mo.optString("content", ""), mo.optString("time", "12:00"), mo.optString("model", "gemini-flash-latest"), mo.optInt("tokens", 20), mo.optDouble("thinkTime", 0.8).toFloat(), mo.optString("codeRunLog", "")))
                    }
                    sessions[id] = ses
                }
            } catch (_: Exception) {}
        }
        if (sessions.isEmpty()) createNewSession() else currentSid = sessions.keys.first()
    }

    private fun saveSessionsToDisk() {
        val arr = JSONArray()
        for (ses in sessions.values) {
            val mArr = JSONArray()
            for (t in ses.memory) {
                mArr.put(JSONObject().put("role", t.role).put("content", t.content).put("time", t.time).put("model", t.model).put("tokens", t.tokens).put("thinkTime", t.thinkTime.toDouble()).put("codeRunLog", t.codeRunLog))
            }
            arr.put(JSONObject().put("id", ses.id).put("title", ses.title).put("created", ses.created).put("lastActive", ses.lastActive).put("pinned", ses.pinned).put("memory", mArr))
        }
        getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE).edit().putString("sessions_json", arr.toString()).apply()
    }

    override fun onResume() {
        super.onResume()
        if (::wallRoot.isInitialized) wallRoot.reloadFromPrefs()
        if (::topModelPill.isInitialized) {
            val prefs = getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
            val m = prefs.getString("selected_model", "gemini-flash-latest") ?: "gemini-flash-latest"
            topModelPill.text = "$m ▾"
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.US
    }

    override fun onDestroy() {
        tts?.shutdown()
        scope.cancel()
        super.onDestroy()
    }
}


// wave7: mini markdown renderer (M#7 parity with the PC mistune pipeline)
object CelMarkdown {
    fun toHtml(md: String): String {
        var s = md.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val codes = mutableListOf<String>()
        s = Regex("`([^`\n]+)`").replace(s) { m ->
            codes.add(m.groupValues[1]); "\u0000C" + (codes.size - 1) + "\u0000"
        }
        s = Regex("(?m)^#{1,6}\\s+(.+)$").replace(s) { m ->
            "<br><b><font color=\"#E9D5FF\">\u2726 " + m.groupValues[1] + "</font></b><br>"
        }
        s = Regex("\\*\\*([^*]+)\\*\\*").replace(s) { "<b>" + it.groupValues[1] + "</b>" }
        s = Regex("__([^_]+)__").replace(s) { "<b>" + it.groupValues[1] + "</b>" }
        s = Regex("\\*([^*\n]+)\\*").replace(s) { "<i>" + it.groupValues[1] + "</i>" }
        s = Regex("(?<!_)_([^_\n]+)_(?!_)").replace(s) { "<i>" + it.groupValues[1] + "</i>" }
        s = Regex("~~([^~]+)~~").replace(s) { "<strike>" + it.groupValues[1] + "</strike>" }
        s = Regex("\\[([^\\]]+)\\]\\(([^)\\s]+)\\)").replace(s) { m ->
            "<a href=\"" + m.groupValues[2] + "\">" + m.groupValues[1] + "</a>"
        }
        s = Regex("(?m)^\\s*[-\u2022]\\s+(.+)$").replace(s) { "<br>\u2022 " + it.groupValues[1] }
        s = Regex("(?m)^&gt;\\s*(.+)$").replace(s) { m ->
            "<br><font color=\"#94A3B8\">\u2503 " + m.groupValues[1] + "</font>"
        }
        s = s.replace("\n", "<br>")
        for (i in codes.indices) {
            s = s.replace("\u0000C" + i + "\u0000",
                          "<font color=\"#4ADE80\"><tt>" + codes[i] + "</tt></font>")
        }
        return s
    }
    fun toSpanned(md: String): android.text.Spanned =
        androidx.core.text.HtmlCompat.fromHtml(
            toHtml(md), androidx.core.text.HtmlCompat.FROM_HTML_MODE_COMPACT)
}

// wave8: think-mode memory (M#14)
private fun android.content.Context.wave8SaveThink(v: String) {
    getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
        .edit().putString("think_level", v).apply()
}
