package HenryJayZ.CelSuite.Cellium.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.color.DynamicColors
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import HenryJayZ.CelSuite.Cellium.R
import HenryJayZ.CelSuite.Cellium.data.AvatarData
import HenryJayZ.CelSuite.Cellium.data.ChatStore
import HenryJayZ.CelSuite.Cellium.data.KeyStore
import HenryJayZ.CelSuite.Cellium.data.Providers
import HenryJayZ.CelSuite.Cellium.net.ChatClient
import HenryJayZ.CelSuite.Cellium.sys.NotificationHelper

/** Main chat: sessions, streaming replies, moods, think cards, avatar reacts. */
class MainActivity : AppCompatActivity() {

    private lateinit var face: AvatarCanvas
    private lateinit var list: RecyclerView
    private lateinit var input: EditText
    private lateinit var sendBtn: View
    private lateinit var callBtn: View
    private lateinit var modelSpin: Spinner
    private lateinit var statusText: TextView
    private lateinit var adapter: ChatAdapter

    private var sessions = mutableMapOf<String, ChatStore.Session>()
    private var currentId: String? = null
    private val shown = mutableListOf<Item>()
    private var streaming = false
    private var attachedB64: String? = null
    private lateinit var personaSpin: Spinner
    private lateinit var attachBtn: View

    sealed class Item {
        data class Msg(val role: String, val text: String) : Item()
        data class Think(val thought: String) : Item()
        data class Status(val text: String) : Item()
        data class Error(val text: String) : Item()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        face = findViewById(R.id.face)
        list = findViewById(R.id.chat_list)
        input = findViewById(R.id.input)
        sendBtn = findViewById(R.id.btn_send)
        callBtn = findViewById(R.id.btn_call)
        modelSpin = findViewById(R.id.model_spin)
        statusText = findViewById(R.id.status_text)

        sessions = ChatStore.load(this)
        if (sessions.isEmpty()) {
            val s = ChatStore.newSession()
            sessions[s.id] = s
        }
        currentId = sessions.keys.lastOrNull()
        renderSession()

        adapter = ChatAdapter(shown)
        list.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        list.adapter = adapter

        val models = availableModels()
        modelSpin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, models.ifEmpty { listOf("Add keys in Model Hub") }.toMutableList())
        val savedModel = KeyStore.getString(this, "model", "")
        val idx = models.indexOf(savedModel).takeIf { it >= 0 } ?: 0
        if (models.isNotEmpty()) modelSpin.setSelection(idx)

        val gender = KeyStore.getString(this, "gender", "Female")
        face.gender = gender.ifBlank { "Female" }
        face.setMood("idle")

        sendBtn.setOnClickListener { send() }
        callBtn.setOnClickListener {
            go(LiveCallActivity::class.java)
        }
        findViewById<Button>(R.id.btn_hub).setOnClickListener {
            go(ModelHubActivity::class.java)
        }
        findViewById<Button>(R.id.btn_studio).setOnClickListener {
            go(AvatarStudioActivity::class.java)
        }
        findViewById<Button>(R.id.btn_perm).setOnClickListener {
            go(PermissionActivity::class.java)
        }
        findViewById<Button>(R.id.btn_new).setOnClickListener {
            val s = ChatStore.newSession()
            sessions[s.id] = s
            currentId = s.id
            ChatStore.save(this, sessions)
            renderSession()
            updateSubtitle()
            buildSessionDrawer()
        }
        personaSpin = findViewById(R.id.persona_spin)
        attachBtn = findViewById(R.id.btn_attach)
        val personaNames = Providers.PERSONAS.map { it.first }
        personaSpin.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item, personaNames)
        val savedPersona = KeyStore.getString(this, "persona_name", personaNames[0])
        personaSpin.setSelection(maxOf(0, personaNames.indexOf(savedPersona)))
        personaSpin.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                KeyStore.setString(this@MainActivity, "persona_name", personaNames[pos])
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        attachBtn.setOnClickListener { pickPhoto.launch("image/*") }
        findViewById<View>(R.id.btn_menu).setOnClickListener {
            findViewById<DrawerLayout>(R.id.drawer_layout).openDrawer(GravityCompat.START)
        }
        onBackPressedDispatcher.addCallback(this) {
            val drawer = findViewById<DrawerLayout>(R.id.drawer_layout)
            if (drawer.isDrawerOpen(GravityCompat.START)) drawer.closeDrawer(GravityCompat.START)
            else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
        }
        updateSubtitle()
        buildSessionDrawer()
        NotificationHelper.showCompanion(this, KeyStore.getBool(this, "wake_on", false))
    }

    override fun onResume() {
        super.onResume()
        sessions = ChatStore.load(this)
        renderSession()
        val models = availableModels()
        (modelSpin.adapter as? ArrayAdapter<String>)?.let {
            it.clear()
            it.addAll(models.ifEmpty { listOf("Add keys in Model Hub") })
        }
        updateSubtitle()
    }

    private val pickPhoto = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        attachedB64 = uri?.let { downscaleB64(it) }
        statusText.text = if (attachedB64 != null) "Photo attached" else if (uri != null) "Photo unreadable" else ""
    }

    private fun downscaleB64(uri: android.net.Uri): String? {
        return try {
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            }
            var sample = 1
            while (maxOf(opts.outWidth, opts.outHeight) / sample > 1280) sample *= 2
            opts.inJustDecodeBounds = false
            opts.inSampleSize = sample
            val bmp = contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
            bmp.recycle()
            android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private fun session(): ChatStore.Session? = sessions[currentId]

    private fun availableModels(): List<String> {
        val out = mutableListOf<String>()
        for (d in Providers.DEFS) {
            if (!KeyStore.hasKey(this, d.name)) continue
            val live = KeyStore.getString(this, "live_models_" + d.name, "")
                .split("\n").map { it.trim() }.filter { it.isNotBlank() }
            for (m in (if (live.isNotEmpty()) live else d.models)) out.add("$m [${d.name}]")
        }
        // Custom models saved from the hub.
        val custom = KeyStore.getString(this, "custom_models", "")
        if (custom.isNotBlank()) out.addAll(custom.split("\n").filter { it.isNotBlank() })
        return out
    }

    private fun renderSession() {
        shown.clear()
        val s = session() ?: run {
            syncEmptyState()
            return
        }
        for (m in s.memory) {
            if (m.role == "system") continue
            if (m.role == "user") {
                shown.add(Item.Msg("user", m.content))
            } else {
                val (clean, thoughts) = ChatStore.splitThink(m.content)
                for (t in thoughts) shown.add(Item.Think(t.take(2000)))
                val (noMood, mood) = ChatStore.splitMoodFirst(clean)
                shown.add(Item.Msg("cel", ChatStore.stripInlineMood(noMood)))
                face.setMood(mood ?: ChatStore.guessMood(noMood))
            }
        }
        if (::adapter.isInitialized) {
            adapter.notifyDataSetChanged()
            list.scrollToPosition(maxOf(0, shown.size - 1))
        }
        syncEmptyState()
    }

    private fun syncEmptyState() {
        val empty = shown.isEmpty()
        findViewById<TextView>(R.id.empty_state).visibility = if (empty) View.VISIBLE else View.GONE
        if (::list.isInitialized) list.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun addItem(i: Item) {
        shown.add(i)
        adapter.notifyItemInserted(shown.size - 1)
        list.scrollToPosition(shown.size - 1)
        syncEmptyState()
    }

    private fun send() {
        if (streaming) return
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        val picked = (modelSpin.selectedItem as? String) ?: return
        if (picked.startsWith("Add keys")) {
            toast("Add a provider key in Model Hub first")
            go(ModelHubActivity::class.java)
            return
        }
        val s = session() ?: return
        val model = picked.substringBefore(" [").trim()
        val provider = picked.substringAfter(" [", "").removeSuffix("]").ifBlank { "Google Gemini" }
        val def = Providers.defOf(provider)
        var key = KeyStore.getKey(this, provider)
        if (key.isBlank()) {
            key = when (provider) {
                "GitHub Copilot" -> System.getenv("GITHUB_TOKEN") ?: ""
                else -> ""
            }
        }
        if (key.isBlank() && provider != "Custom (OpenAI)") {
            toast("$provider needs a key - opening Model Hub")
            go(ModelHubActivity::class.java)
            return
        }
        KeyStore.setString(this, "model", picked)
        input.setText("")
        s.memory.add(ChatStore.Msg("user", text + if (attachedB64 != null) "\n[Photo attached]" else ""))
        addItem(Item.Msg("user", text + if (attachedB64 != null) "\n[Photo attached]" else ""))
        if (s.title == "New Chat") {
            s.title = text.take(42)
            ChatStore.save(this, sessions)
        }
        face.setMood("thinking")
        val statusIdx = shown.size
        addItem(Item.Status("Cel is thinking…"))
        streaming = true
        val history = s.memory.filter { it.role != "system" }
            .takeLast(20).map { ChatClient.ChatMsg(it.role, it.content) }.toMutableList()
        // Vision: the photo rides on the newest user turn only.
        val photo = attachedB64
        if (photo != null) {
            val lastUser = history.indexOfLast { it.role == "user" }
            if (lastUser >= 0) history[lastUser] = history[lastUser].copy(imageB64 = photo)
        }
        attachedB64 = null
        val personaName = KeyStore.getString(this, "persona_name", Providers.PERSONAS[0].first)
        val personaBlurb = Providers.PERSONAS.firstOrNull { it.first == personaName }?.second ?: ""
        val persona = if (personaBlurb.isBlank()) personaName else "$personaName - $personaBlurb"
        ChatClient.complete(provider, model, def.baseUrl, key, history,
            Providers.systemPrompt(persona), object : ChatClient.Listener {
                val acc = StringBuilder()
                override fun onStatus(st: String) {
                    runOnUiThread { statusText.text = st }
                }
                override fun onDelta(t: String) {
                    acc.append(t)
                    runOnUiThread {
                        // Live-update the last message (streaming reveal).
                        val (clean, _) = ChatStore.splitThink(acc.toString())
                        val (noMood, mood) = ChatStore.splitMoodFirst(clean)
                        val show = ChatStore.stripInlineMood(noMood)
                        if (shown.size > statusIdx && shown[statusIdx] is Item.Msg) {
                            shown[statusIdx] = Item.Msg("cel", show)
                        } else if (shown.size == statusIdx) {
                            shown.add(statusIdx, Item.Msg("cel", show))
                        } else {
                            shown.add(Item.Msg("cel", show))
                        }
                        adapter.notifyDataSetChanged()
                        list.scrollToPosition(shown.size - 1)
                        if (mood != null) face.setMood(mood)
                    }
                }
                override fun onDone(full: String) {
                    runOnUiThread {
                        streaming = false
                        statusText.text = ""
                        val (clean, thoughts) = ChatStore.splitThink(full.ifBlank { acc.toString() })
                        // Insert thought cards above the finished bubble.
                        var at = statusIdx
                        for (t in thoughts) {
                            shown.add(at, Item.Think(t.take(2000)))
                            at++
                        }
                        val (noMood, mood) = ChatStore.splitMoodFirst(clean)
                        val show = ChatStore.stripInlineMood(noMood)
                        if (shown.size > at && shown[at] is Item.Msg) {
                            shown[at] = Item.Msg("cel", show)
                        } else {
                            shown.add(Item.Msg("cel", show))
                        }
                        adapter.notifyDataSetChanged()
                        list.scrollToPosition(shown.size - 1)
                        val finalMood = mood ?: ChatStore.guessMood(show)
                        face.setMood(finalMood)
                        face.blinkNow()
                        s.memory.add(ChatStore.Msg("assistant", full.ifBlank { acc.toString() }))
                        ChatStore.save(this@MainActivity, sessions)
                        NotificationHelper.showReply(this@MainActivity, show.take(120))
                    }
                }
                override fun onError(msg: String) {
                    runOnUiThread {
                        streaming = false
                        statusText.text = ""
                        if (shown.size > statusIdx && shown[statusIdx] is Item.Status) {
                            shown.removeAt(statusIdx)
                            adapter.notifyItemRemoved(statusIdx)
                        }
                        addItem(Item.Error(msg))
                        face.setMood("error")
                    }
                }
            })
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun go(cls: Class<*>) {
        startActivity(android.content.Intent(this, cls))
        overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)
    }

    private fun updateSubtitle() {
        val model = KeyStore.getString(this, "model", "").substringBefore(" [").ifBlank { "No model" }
        val persona = KeyStore.getString(this, "persona_name", Providers.PERSONAS[0].first)
        findViewById<TextView>(R.id.chat_subtitle).text = "$model • $persona"
    }

    private fun buildSessionDrawer() {
        val box = findViewById<LinearLayout>(R.id.session_list)
        box.removeAllViews()
        val ordered = sessions.values.sortedByDescending { it.created }
        for (s in ordered) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(4, 8, 4, 8)
            }
            val title = TextView(this).apply {
                text = (if (s.id == currentId) "● " else "") + s.title
                setTextColor(getColor(R.color.cel_text))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    currentId = s.id
                    ChatStore.save(this@MainActivity, sessions)
                    renderSession()
                    updateSubtitle()
                    buildSessionDrawer()
                    findViewById<DrawerLayout>(R.id.drawer_layout).closeDrawer(GravityCompat.START)
                }
                setOnLongClickListener { renameDialog(s.id, s.title); true }
            }
            val del = celButton(this, "×", R.style.Widget_Cellium_Button_Danger).apply {
                setOnClickListener {
                    sessions.remove(s.id)
                    if (currentId == s.id) {
                        val next = sessions.values.firstOrNull()
                        if (next == null) {
                            val ns = ChatStore.newSession()
                            sessions[ns.id] = ns
                            currentId = ns.id
                        } else currentId = next.id
                    }
                    ChatStore.save(this@MainActivity, sessions)
                    renderSession()
                    updateSubtitle()
                    buildSessionDrawer()
                }
            }
            row.addView(title)
            row.addView(del)
            box.addView(row)
        }
    }

    private fun renameDialog(id: String, old: String) {
        val edit = EditText(this).apply {
            setText(old)
            setTextColor(getColor(R.color.cel_text))
        }
        AlertDialog.Builder(this)
            .setTitle("Rename chat")
            .setView(edit)
            .setPositiveButton("Save") { _, _ ->
                val t = edit.text.toString().trim()
                if (t.isNotEmpty()) {
                    sessions[id]?.title = t
                    ChatStore.save(this, sessions)
                    renderSession()
                    buildSessionDrawer()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── list ────────────────────────────────────────────────────────
    inner class ChatAdapter(private val items: List<Item>) :
        RecyclerView.Adapter<ChatAdapter.Holder>() {

        inner class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val who: TextView = v.findViewById(R.id.who)
            val body: TextView = v.findViewById(R.id.body)
            val card: LinearLayout = v.findViewById(R.id.card)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = layoutInflater.inflate(R.layout.item_message, parent, false)
            return Holder(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(h: Holder, position: Int) {
            val item = items[position]
            // Gemini-style entrance: quick fade + rise per new row.
            h.itemView.alpha = 0f
            h.itemView.translationY = 24f
            h.itemView.animate().alpha(1f).translationY(0f).setDuration(220).start()
            when (item) {
                is Item.Msg -> {
                    val mine = item.role == "user"
                    h.who.text = if (mine) "YOU" else "CEL"
                    h.who.setTextColor(h.itemView.context.getColor(R.color.cel_accent))
                    h.body.text = item.text
                    h.card.setBackgroundResource(
                        if (mine) R.drawable.bubble_user else R.drawable.bubble_cel)
                    (h.card.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
                        it.marginStart = if (mine) 96 else 8
                        it.marginEnd = if (mine) 8 else 96
                        h.card.layoutParams = it
                    }
                }
                is Item.Think -> {
                    h.who.text = "THOUGHT"
                    h.who.setTextColor(h.itemView.context.getColor(R.color.cel_accent))
                    h.body.text = item.thought
                    h.card.setBackgroundResource(R.drawable.bubble_think)
                }
                is Item.Status -> {
                    h.who.text = ""
                    h.body.text = item.text
                    h.card.setBackgroundResource(R.drawable.bubble_think)
                }
                is Item.Error -> {
                    h.who.text = "ERROR"
                    h.who.setTextColor(h.itemView.context.getColor(R.color.cel_bad))
                    h.body.text = item.text
                    h.card.setBackgroundResource(R.drawable.bubble_error)
                }
            }
        }
    }
}
