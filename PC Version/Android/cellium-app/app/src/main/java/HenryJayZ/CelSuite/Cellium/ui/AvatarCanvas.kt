package HenryJayZ.CelSuite.Cellium.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import HenryJayZ.CelSuite.Cellium.data.AvatarData
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Dot-matrix avatar face. One glowing dot per data point (never polylines),
 * with spring easing, breathing bob, per-side blink slide, and touch repel.
 */
class AvatarCanvas @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null,
) : View(ctx, attrs) {

    private data class Dot(
        var x: Float = 0f, var y: Float = 0f,
        var tx: Float = 0f, var ty: Float = 0f,
        var kind: String = "stem", var left: Boolean = true,
        var alpha: Float = 0f, var targetAlpha: Float = 0f,
        var phase: Float = 0f, var seed: Long = 0L,
    )

    var gender: String = "Female"
    var scale: Float = 1f
        set(v) { field = v.coerceIn(0.2f, 3f); invalidate() }

    private var expr: AvatarData.AExpr? = null
    private val dots = mutableListOf<Dot>()
    private var time = 0.0
    private var shake = 0.6f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handler = Handler(Looper.getMainLooper())
    private var blinkT = 0f
    private var blinkDur = 0.13f
    private var blinkGap = 0f
    private var nextBlink = 3f
    private val tick = object : Runnable {
        override fun run() {
            advance()
            invalidate()
            handler.postDelayed(this, 33)
        }
    }

    // Touch repel state (canonical space).
    private var touchX = -9999f
    private var touchY = -9999f
    private var touchOn = false
    private var touchVel = 0f

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.post(tick)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    fun setExpression(e: AvatarData.AExpr?) {
        expr = e
        blinkT = 0f
        rebuild()
        invalidate()
    }

    fun setMood(mood: String?) {
        AvatarData.moodFace(context, gender, mood)?.let {
            setExpression(it)
            pop()
        }
    }

    /** Gemini-style mood pop: a 260 ms 1→1.07→1 scale kiss on every face change. */
    private fun pop() {
        try {
            val anim = android.animation.ValueAnimator.ofFloat(1f, 1.07f, 1f)
            anim.duration = 260
            anim.addUpdateListener { scale = it.animatedValue as Float }
            anim.start()
        } catch (_: Exception) {
        }
    }

    fun blinkNow() {
        if (expr?.blinkEnabled == true) blinkT = 0.0001f
    }

    // ── engine ──────────────────────────────────────────────────────
    private fun rebuild() {
        val e = expr ?: run {
            dots.forEach { it.targetAlpha = 0f }
            return
        }
        val order = listOf("blush", "perm_blush", "eyelid", "eyebrow", "icon", "stem",
            "mid_bar", "bottom_bar", "tear", "cartoon_sweat", "exclamation", "dust")
        val targets = mutableListOf<Triple<String, Boolean, AvatarData.APoint>>()
        val byKind = e.points.groupBy { it.kind }
        for (kind in order) {
            val pts = byKind[kind] ?: continue
            val sides = pts.groupBy { it.left }
            // Left first, then right - per-side index i mirrors phases.
            for (side in listOf(true, false)) {
                val group = sides[side] ?: continue
                for ((i, p) in group.withIndex()) {
                    targets.add(Triple(kind, side, p))
                }
            }
        }
        while (dots.size < targets.size) dots.add(Dot())
        for ((i, d) in dots.withIndex()) {
            if (i >= targets.size) {
                d.targetAlpha = 0f
                continue
            }
            val (kind, side, p) = targets[i]
            d.kind = kind
            d.left = side
            d.tx = p.x
            d.ty = p.y
            d.targetAlpha = 1f
            // Symmetric jitter phase: same kind+index breathes together both eyes.
            val key = "$kind:${targets.subList(0, i + 1).count { it.first == kind && it.second == side } - 1}"
            d.phase = ((key.hashCode().toLong() and 0xFFFF) / 0xFFFF.toFloat() * 6.2832f)
            d.seed = (e.name + kind + side + i + p.x + p.y).hashCode().toLong()
        }
    }

    private fun advance() {
        time += 0.033
        val e = expr
        shake = when (e?.name?.substringBefore(" - ")) {
            "Excited" -> 2.5f
            "Happy" -> 1.2f
            "Shocked" -> 3.5f
            "Angry" -> 3.0f
            "Fearful" -> 2.1f
            "Crying" -> 1.5f
            "Heavy Sobbing" -> 4.0f
            "Flustered" -> 2.5f
            "Disgusted" -> 1.2f
            "In Love" -> 1.0f
            "Love and Hearts" -> 2.0f
            "Blushing" -> 1.0f
            "Pleading", "Nervous" -> 1.8f
            "Winking" -> 0.6f
            else -> 0.6f
        }
        val bob = sin(time * 4.0) * 2.0
        touchVel *= 0.85f
        // Blink driver.
        if (e != null && e.blinkEnabled) {
            if (blinkT > 0f) {
                blinkT += 0.033f
                if (blinkT >= blinkDur) blinkT = 0f
            } else {
                blinkGap += 0.033f
                if (blinkGap >= nextBlink) {
                    blinkGap = 0f
                    nextBlink = 2.6f + Random.nextFloat() * 3.4f
                    blinkT = 0.0001f
                }
            }
        }
        val sc = drawScale()
        val w = width.toFloat()
        val h = height.toFloat()
        val ox = (w - 600f * sc) / 2f
        val oy = (h - 400f * sc) / 2f
        val cmx = (touchX - ox) / sc.coerceAtLeast(0.01f)
        val cmy = (touchY - oy) / sc.coerceAtLeast(0.01f)
        for (d in dots) {
            if (kotlin.math.abs(d.targetAlpha - d.alpha) > 0.004f) d.alpha += (d.targetAlpha - d.alpha) * 0.16f
            else d.alpha = d.targetAlpha
            if (d.alpha <= 0.004f && d.targetAlpha <= 0f) continue
            // Spring home.
            d.x += (d.tx - d.x) * 0.2f
            d.y += (d.ty - d.y) * 0.2f
            // Touch repel.
            if (touchOn && touchVel > 1.2f) {
                val dx = d.x - cmx
                val dy = d.y - cmy
                val dist = hypot(dx, dy)
                if (dist in 0.1f..55f) {
                    val force = (1f - dist / 55f) * minOf(touchVel * 0.35f, 6f)
                    d.x += (dx / dist) * force
                    d.y += (dy / dist) * force
                }
            }
            // Clamp + deterministic mirrored breathing (both eyes, same force).
            val offX = d.x - d.tx
            val offY = d.y - d.ty
            val off = hypot(offX, offY)
            if (off > 28f) {
                d.x = d.tx + (offX / off) * 28f
                d.y = d.ty + (offY / off) * 28f
            }
            d.x += (sin(time * 7.3 + d.phase) * shake).toFloat()
            d.y += (cos(time * 5.9 + d.phase * 1.31f) * shake).toFloat()
        }
        lastBob = bob
    }

    private var lastBob = 0.0

    private fun lidAmount(left: Boolean): Float {
        val e = expr ?: return 0f
        if (left && !e.blinkLeft) return 0f
        if (!left && !e.blinkRight) return 0f
        if (blinkT <= 0f) return 0f
        val frac = blinkT / blinkDur
        return (if (frac < 0.35f) frac / 0.35f else 1f - (frac - 0.35f) / 0.65f).coerceIn(0f, 1f)
    }

    private fun drawScale(): Float {
        val fit = minOf(width / 600f, height / 400f).coerceAtLeast(0.01f)
        return fit * scale
    }

    private fun dotSize(seed: Long): Float {
        val r = ((seed * 0x9E3779B9L ushr 16) and 0xFFFF) / 65535f
        return 5f + 4f * r
    }

    private fun dotColor(kind: String, seed: Long): Int {
        val r = ((seed * 0x2C1B3C6DL ushr 16) and 0xFFFF) / 65535f
        return when (kind) {
            "blush", "perm_blush" -> Color.rgb(255, 105, 180)
            "tear" -> Color.rgb(0, 150, 255)
            "cartoon_sweat" -> Color.rgb(186, 230, 253)
            "exclamation" -> Color.rgb(255, 50, 50)
            "dust" -> Color.parseColor("#A78BFA")
            "stem" -> Color.parseColor("#F4F4FF")
            else -> Color.rgb((120 + r * 70).toInt(), 0, (195 + r * 60).toInt())
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val px = ev.x
                val py = ev.y
                touchVel = hypot(px - touchX, py - touchY).coerceAtMost(40f)
                touchX = px
                touchY = py
                touchOn = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchOn = false
                touchVel = 0f
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val e = expr ?: return
        val sc = drawScale()
        val ox = (width - 600f * sc) / 2f
        val oy = (height - 400f * sc) / 2f
        if (e.fadeOpacity > 0f) paint.alpha = ((1f - e.fadeOpacity) * 255).toInt().coerceIn(0, 255)
        for (d in dots) {
            if (d.alpha <= 0f) continue
            var drop = 0f
            var fade = 1f
            if (d.kind == "eyelid") {
                val amt = lidAmount(d.left)
                if (amt > 0f) {
                    val depth = if (d.left) e.leftDepth else e.rightDepth
                    drop = amt * depth
                    fade = (1f - amt * 0.85f).coerceAtLeast(0f)
                }
            }
            val size = dotSize(d.seed) * sc
            val col = dotColor(d.kind, d.seed)
            paint.color = col
            paint.alpha = (Color.alpha(col) * d.alpha * fade).toInt().coerceIn(0, 255)
            val cx = ox + d.x * sc
            val cy = oy + (d.y + drop + lastBob.toFloat()) * sc
            c.drawCircle(cx, cy, (size * sc / 2f).coerceAtLeast(0.6f), paint)
        }
        paint.alpha = 255
    }
}
