package HenryJayZ.CelSuite.Cellium.data

import android.content.Context
import org.json.JSONObject
import kotlin.math.sin

/**
 * Dot-matrix avatar data - a straight port of the desktop schema/variants.
 * Faces are DOT CLUSTERS, never polylines. Canonical space is 600x400.
 */
object AvatarData {

    data class APoint(val x: Float, val y: Float, val kind: String, val left: Boolean)

    data class AExpr(
        val name: String,
        val points: List<APoint>,
        val blinkEnabled: Boolean = true,
        val blinkLeft: Boolean = true,
        val blinkRight: Boolean = true,
        val fadeOpacity: Float = 0f,
        val leftDepth: Float = 55f,
        val rightDepth: Float = 55f,
    )

    /** Mood key -> base expressions to wear (first = primary). Mirrors desktop pet.py. */
    val MOODS: Map<String, List<String>> = mapOf(
        "idle" to listOf("Happy", "Kawaii", "Side Eye", "Relieved"),
        "happy" to listOf("Happy", "Excited", "Chibi Joy"),
        "excited" to listOf("Excited", "Happy", "Heart Eyes"),
        "thinking" to listOf("Thinking", "Focused", "Buffering"),
        "working" to listOf("Focused", "Galaxy Brain", "Thinking"),
        "love" to listOf("Heart Eyes", "Flirty", "UwU"),
        "playful" to listOf("Winking", "Derp", "Happy", "Laughing"),
        "sad" to listOf("Sad", "Sarcastic", "Crying"),
        "worried" to listOf("Fearful", "Terrified", "Confused"),
        "tired" to listOf("Tired", "Sleepy", "Waking"),
        "sleepy" to listOf("Sleepy", "Tired", "Waking"),
        "confused" to listOf("Confused", "Disbelief", "Derp"),
        "error" to listOf("Deadpan", "Error 404", "Annoyed"),
        "sassy" to listOf("Tsundere", "Annoyed", "Smug"),
        "shocked" to listOf("Terrified", "Ahegao", "Shocked"),
        "waking" to listOf("Waking", "Sleepy", "Yandere"),
        "gremlin" to listOf("Gremlin", "Menacing", "Derp"),
        "deadpan" to listOf("Deadpan", "Side Eye", "MonkaS"),
        "warm" to listOf("UwU", "Flirty", "Happy"),
        "talk" to listOf("Happy", "Excited"),
        "calm" to listOf("Relieved", "Happy"),
        "shy" to listOf("Blushing", "Shy", "UwU"),
        "proud" to listOf("Smug", "Confident", "Happy"),
        "surprised" to listOf("Shocked", "Surprised", "Confused"),
    )

    val MODIFIERS = listOf(
        "Base", "Chibi", "Cocky", "Downcast", "Intense",
        "Left Glance", "Right Glance", "Subtle", "Unhinged", "Upward",
    )

    private val cache = mutableMapOf<String, Map<String, AExpr>>()

    fun baseNames(ctx: Context, gender: String): List<String> =
        loadBase(ctx, gender).keys.sorted()

    fun loadBase(ctx: Context, gender: String): Map<String, AExpr> {
        cache[gender]?.let { return it }
        val out = LinkedHashMap<String, AExpr>()
        try {
            val files = ctx.assets.list("anim/$gender") ?: emptyArray()
            for (f in files.sorted()) {
                if (!f.endsWith(".json")) continue
                try {
                    val o = JSONObject(ctx.assets.open("anim/$gender/$f").bufferedReader().readText())
                    val pts = mutableListOf<APoint>()
                    val arr = o.optJSONArray("points") ?: continue
                    for (i in 0 until arr.length()) {
                        val p = arr.getJSONArray(i)
                        val kind = p.optString(2, "stem")
                        if (!kind.matches(Regex("[A-Za-z_]{1,32}"))) continue
                        val x = p.optDouble(0, 0.0).toFloat().coerceIn(-500f, 1100f)
                        val y = p.optDouble(1, 1.0).toFloat().coerceIn(-500f, 900f)
                        pts.add(APoint(x, y, kind, p.optBoolean(3, true)))
                    }
                    if (pts.isEmpty() || pts.size > 2048) continue
                    val name = f.removeSuffix(".json")
                    out[name] = AExpr(
                        name = name, points = pts,
                        blinkEnabled = o.optBoolean("blink_enabled", true),
                        blinkLeft = o.optBoolean("blink_left", true),
                        blinkRight = o.optBoolean("blink_right", true),
                        fadeOpacity = o.optDouble("fade_opacity", 0.0).toFloat(),
                        leftDepth = o.optDouble("left_depth", 55.0).toFloat(),
                        rightDepth = o.optDouble("right_depth", 55.0).toFloat(),
                    )
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        cache[gender] = out
        return out
    }

    fun get(ctx: Context, gender: String, name: String): AExpr? {
        val lib = loadBase(ctx, gender)
        lib[name]?.let { return it }
        // "Base - Modifier" on the fly.
        val dash = name.indexOf(" - ")
        if (dash > 0) {
            val base = lib[name.substring(0, dash)] ?: return null
            return try {
                applyModifier(base, name.substring(dash + 3))
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    fun moodFace(ctx: Context, gender: String, mood: String?): AExpr? {
        val key = (mood ?: "idle").lowercase()
        val cands = MOODS[key] ?: MOODS["idle"]!!
        for (c in cands) {
            get(ctx, gender, c)?.let { return it }
        }
        return loadBase(ctx, gender).values.firstOrNull()
    }

    // ── style modifiers: exact port of desktop variants.py ─────────────
    private const val CX = 300f
    private const val CY = 200f
    private val eyeKinds = setOf("eyelid", "eyebrow")
    private val mouthKinds = setOf("stem", "bottom_bar", "mid_bar")

    private fun scaled(p: APoint, sx: Float, sy: Float) =
        APoint(CX + (p.x - CX) * sx, CY + (p.y - CY) * sy, p.kind, p.left)

    private fun moved(p: APoint, dx: Float, dy: Float) =
        APoint(p.x + dx, p.y + dy, p.kind, p.left)

    fun applyModifier(base: AExpr, modifier: String): AExpr {
        val pts = base.points
        val out: List<APoint> = when (modifier) {
            "Base" -> pts
            "Chibi" -> pts.map {
                when {
                    it.kind == "eyelid" -> scaled(it, 1.10f, 1.22f)
                    it.kind in eyeKinds -> scaled(it, 1.06f, 1.14f)
                    it.kind == "blush" -> scaled(it, 1.18f, 1.18f)
                    else -> scaled(it, 1.04f, 1.04f)
                }
            }
            "Cocky" -> pts.map {
                when {
                    it.kind == "eyebrow" && it.left -> moved(it, 0f, -7f)
                    it.kind in mouthKinds && it.left -> moved(it, 0f, 2.5f)
                    else -> it
                }
            }
            "Downcast" -> pts.map {
                when {
                    it.kind in eyeKinds -> moved(it, 0f, 4.5f)
                    it.kind in mouthKinds -> moved(it, 0f, 2f)
                    else -> it
                }
            }
            "Intense" -> pts.map {
                when {
                    it.kind == "eyelid" -> scaled(it, 0.84f, 0.80f)
                    it.kind == "eyebrow" -> moved(it, 0f, 3f)
                    it.kind in mouthKinds -> scaled(it, 0.92f, 0.92f)
                    else -> it
                }
            }
            "Left Glance" -> pts.map { if (it.kind in eyeKinds) moved(it, -11f, 0f) else it }
            "Right Glance" -> pts.map { if (it.kind in eyeKinds) moved(it, 11f, 0f) else it }
            "Subtle" -> {
                val groups = pts.groupBy { it.kind }
                val centroids = groups.mapValues { (_, v) ->
                    (v.sumOf { it.x.toDouble() } / v.size).toFloat() to
                        (v.sumOf { it.y.toDouble() } / v.size).toFloat()
                }
                pts.map {
                    val (cx, cy) = centroids[it.kind] ?: (CX to CY)
                    APoint(it.x + (cx - it.x) * 0.40f, it.y + (cy - it.y) * 0.40f, it.kind, it.left)
                }
            }
            "Unhinged" -> pts.map {
                when {
                    (it.kind in eyeKinds || it.kind in mouthKinds) && it.left -> moved(it, -5f, -5f)
                    it.kind in eyeKinds || it.kind in mouthKinds -> moved(it, 5f, 5f)
                    else -> it
                }
            }
            "Upward" -> pts.map { if (it.kind in eyeKinds) moved(it, 0f, -6f) else it }
            else -> throw IllegalArgumentException("Unknown style modifier: $modifier")
        }
        return base.copy(name = "${base.name} - $modifier", points = out)
    }
}
