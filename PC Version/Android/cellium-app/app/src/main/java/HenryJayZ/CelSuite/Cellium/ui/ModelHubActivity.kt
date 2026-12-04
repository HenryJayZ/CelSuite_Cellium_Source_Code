package HenryJayZ.CelSuite.Cellium.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.enableEdgeToEdge
import com.google.android.material.color.DynamicColors
import HenryJayZ.CelSuite.Cellium.R
import HenryJayZ.CelSuite.Cellium.data.KeyStore
import HenryJayZ.CelSuite.Cellium.data.Providers
import HenryJayZ.CelSuite.Cellium.net.ChatClient

/** Model Hub: provider keys, paste, show/hide, per-model readiness. */
class ModelHubActivity : AppCompatActivity() {

    private lateinit var provSpin: Spinner
    private lateinit var keyEdit: EditText
    private lateinit var statusText: TextView
    private lateinit var modelList: LinearLayout
    private var showKey = false

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_hub)
        provSpin = findViewById(R.id.hub_provider)
        keyEdit = findViewById(R.id.hub_key)
        statusText = findViewById(R.id.hub_status)
        modelList = findViewById(R.id.hub_models)

        provSpin.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item,
            Providers.DEFS.map { it.name })
        val saved = KeyStore.getString(this, "provider", Providers.DEFS[0].name)
        provSpin.setSelection(maxOf(0, Providers.DEFS.indexOfFirst { it.name == saved }))
        provSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = refresh()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        findViewById<ImageButton>(R.id.hub_eye).setOnClickListener {
            showKey = !showKey
            keyEdit.inputType = if (showKey) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            keyEdit.setSelection(keyEdit.text.length)
        }
        findViewById<Button>(R.id.hub_paste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip: ClipData? = cm.primaryClip
            val t = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this).toString() else ""
            if (t.isBlank()) {
                toast("Clipboard is empty")
            } else {
                keyEdit.setText(t.trim())
            }
        }
        findViewById<Button>(R.id.hub_save).setOnClickListener {
            val prov = currentProv()
            KeyStore.setKey(this, prov, keyEdit.text.toString().trim())
            KeyStore.setString(this, "provider", prov)
            toast(if (keyEdit.text.isBlank()) "Key cleared" else "Key saved")
            refresh()
        }
        findViewById<Button>(R.id.hub_ping).setOnClickListener { ping() }
        refresh()
    }

    private fun currentProv(): String = provSpin.selectedItem as String

    /** Test the key against the live /models endpoint and cache the result. */
    private fun ping() {
        val prov = currentProv()
        val def = Providers.defOf(prov)
        val key = keyEdit.text.toString().trim().ifBlank { KeyStore.getKey(this, prov) }
        if (key.isBlank()) {
            statusText.text = "Status: enter a key first"
            statusText.setTextColor(getColor(android.R.color.holo_orange_light))
            return
        }
        if (prov == "GitHub Copilot" || prov == "Custom (OpenAI)") {
            statusText.text = "Status: no listing endpoint - using built-in models"
            statusText.setTextColor(getColor(android.R.color.holo_orange_light))
            return
        }
        statusText.text = "Status: pinging live models…"
        statusText.setTextColor(getColor(android.R.color.holo_orange_light))
        ChatClient.fetchModels(def.baseUrl, key) { live ->
            runOnUiThread {
                if (live == null) {
                    statusText.text = "Status: key rejected or network failed"
                    statusText.setTextColor(getColor(R.color.cel_bad))
                } else {
                    KeyStore.setString(this, "live_models_$prov", live.joinToString("\n"))
                    KeyStore.setKey(this, prov, key)
                    statusText.text = "Status: key OK - ${live.size} live models"
                    statusText.setTextColor(getColor(R.color.cel_good))
                    refresh()
                }
            }
        }
    }

    private fun refresh() {
        val prov = currentProv()
        val def = Providers.defOf(prov)
        val key = KeyStore.getKey(this, prov)
        if (keyEdit.text.toString() != key) keyEdit.setText(key)
        keyEdit.hint = def.keyHint
        val ready = key.isNotBlank()
        statusText.text = if (ready) "Status: Configured" else "Status: No Key Entered (Endpoint Locked)"
        statusText.setTextColor(
            if (ready) getColor(R.color.cel_good)
            else getColor(R.color.cel_warn))
        modelList.removeAllViews()
        val live = KeyStore.getString(this, "live_models_$prov", "")
            .split("\n").map { it.trim() }.filter { it.isNotBlank() }
        val shown = if (live.isNotEmpty()) live else def.models
        if (shown.isEmpty()) {
            modelList.addView(row("Custom endpoint - any model ID works", ready))
        } else {
            for (m in shown) {
                modelList.addView(row(m, ready))
            }
        }
    }

    private fun row(model: String, ready: Boolean): View {
        val t = TextView(this)
        t.text = "$model  ${if (ready) "[Ready]" else "[Key Required]"}"
        t.background = getDrawable(R.drawable.chip_bg)
        t.setPadding(16, 20, 16, 20)
        t.setTextColor(getColor(if (ready) R.color.cel_text else R.color.cel_text_dim))
        t.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        t.setOnClickListener {
            KeyStore.setString(this, "provider", currentProv())
            KeyStore.setString(this, "model_name", model.substringBefore(" ["))
            toast("Selected $model")
            finish()
        }
        return t
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
