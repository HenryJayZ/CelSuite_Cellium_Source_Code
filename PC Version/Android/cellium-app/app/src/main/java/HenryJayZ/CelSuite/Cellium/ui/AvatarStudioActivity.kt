package HenryJayZ.CelSuite.Cellium.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import HenryJayZ.CelSuite.Cellium.R
import HenryJayZ.CelSuite.Cellium.data.AvatarData
import HenryJayZ.CelSuite.Cellium.data.KeyStore

/** Avatar Studio: gender, search, base list, modifier chips, live preview. */
class AvatarStudioActivity : AppCompatActivity() {

    private lateinit var stage: AvatarCanvas
    private lateinit var genderSpin: Spinner
    private lateinit var search: EditText
    private lateinit var baseList: LinearLayout
    private lateinit var chips: GridLayout
    private lateinit var countText: TextView

    private var gender = "Female"
    private var base = "Happy"
    private var modifier = "Base"

    override fun onCreate(savedInstanceState: Bundle?) {
        com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) window.setDecorFitsSystemWindows(false)
        setContentView(R.layout.activity_studio)
        stage = findViewById(R.id.studio_stage)
        genderSpin = findViewById(R.id.studio_gender)
        search = findViewById(R.id.studio_search)
        baseList = findViewById(R.id.studio_bases)
        chips = findViewById(R.id.studio_chips)
        countText = findViewById(R.id.studio_count)

        gender = KeyStore.getString(this, "gender", "Female").ifBlank { "Female" }
        genderSpin.adapter = ArrayAdapter(this,
            android.R.layout.simple_spinner_dropdown_item, listOf("Female", "Male"))
        genderSpin.setSelection(if (gender == "Male") 1 else 0)
        genderSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                gender = if (pos == 1) "Male" else "Female"
                KeyStore.setString(this@AvatarStudioActivity, "gender", gender)
                stage.gender = gender
                rebuild()
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = rebuild()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        findViewById<Button>(R.id.studio_prev).setOnClickListener { step(-1) }
        findViewById<Button>(R.id.studio_next).setOnClickListener { step(1) }
        findViewById<Button>(R.id.studio_blink).setOnClickListener { stage.blinkNow() }
        findViewById<Button>(R.id.studio_pet).setOnClickListener {
            PetService.toggle(this)
            toast("Companion toggled")
        }
        stage.gender = gender
        rebuild()
    }

    private fun bases(): List<String> {
        val q = search.text.toString().trim().lowercase()
        val all = AvatarData.baseNames(this, gender)
        if (!all.contains(base)) base = all.firstOrNull() ?: "Happy"
        return if (q.isBlank()) all else all.filter { it.lowercase().contains(q) }
    }

    private fun rebuild() {
        val list = bases()
        countText.text = "${list.size} bases × ${AvatarData.MODIFIERS.size} styles"
        baseList.removeAllViews()
        for (name in list.take(200)) {
            val b = celButton(this, name).apply {
                setOnClickListener {
                    base = name
                    preview()
                    rebuildChips()
                }
            }
            baseList.addView(b)
        }
        rebuildChips()
        preview()
    }

    private fun rebuildChips() {
        chips.removeAllViews()
        for (m in AvatarData.MODIFIERS) {
            val c = celButton(this, m).apply {
                alpha = if (m == modifier) 1f else 0.55f
                setOnClickListener {
                    modifier = m
                    preview()
                    rebuildChips()
                }
            }
            chips.addView(c)
        }
    }

    private fun preview() {
        val expr = AvatarData.get(this, gender, base)?.let {
            if (modifier == "Base") it else AvatarData.applyModifier(it, modifier)
        }
        if (expr != null) {
            stage.setExpression(expr)
        } else {
            toast("Missing: $base ($modifier)")
        }
    }

    private fun step(d: Int) {
        val list = bases()
        if (list.isEmpty()) return
        val i = (list.indexOf(base).takeIf { it >= 0 } ?: 0)
        base = list[(i + d + list.size) % list.size]
        preview()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
