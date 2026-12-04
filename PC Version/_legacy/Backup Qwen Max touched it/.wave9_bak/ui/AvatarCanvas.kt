package HenryJayZ.CelSuite.Cellium.ui

import HenryJayZ.CelSuite.Cellium.data.AvatarData
import HenryJayZ.CelSuite.Cellium.data.AvatarExpression
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.*
import kotlin.random.Random

class AvatarCanvas @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private class Particle(
        var cx: Float,
        var cy: Float,
        var tx: Float,
        var ty: Float,
        var vx: Float = 0f,
        var vy: Float = 0f,
        var alpha: Float = 255f,
        var size: Float = 7f,
        var kind: String = "eyelid",
        var left: Boolean = true
    )

    private class BgTextItem(
        val text: String,
        val spawnMs: Long,
        var renderY: Float = -1f
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val particles = mutableListOf<Particle>()
    private val bgTextQueue = mutableListOf<BgTextItem>()
    private var lastQueuedName: String = ""

    private var currentExpr: AvatarExpression? = null
    var gender: String = "Female"
    var userZoom: Float = 1.0f
    var showNebula: Boolean = false
    var audioLevel: Float = 0f
    var talkOpenness: Float = 0f
    var isTalking: Boolean = false

    var dirtCounter: Float = 0f
    private var dirtPassiveAccumMs: Float = 0f
    private var blinkActive: Boolean = false
    private var blinkHoldUntilMs: Long = 0L
    var currentBlinkOffset: Float = 0f
    private var targetBlink: Float = 0f

    private var touchCanvasX: Float = -9999f
    private var touchCanvasY: Float = -9999f
    private var touchRelX: Float = 0f
    private var touchRelY: Float = 0f
    private var touchSpeed: Float = 0f
    private var touchActiveUntilMs: Long = 0L

    private var lastInteractionMs: Long = SystemClock.uptimeMillis()
    private var idleStage: Int = 0
    private var preIdleExpr: AvatarExpression? = null
    private var lastStepMs: Long = SystemClock.uptimeMillis()

    var onAvatarTapped: (() -> Unit)? = null

    private val noBlinkSet = setOf(
        "sleepy", "dead", "dizzy", "flustered", "blank", "disgusted",
        "feeling cool", "derp", "in love", "love and hearts", "happy",
        "annoyed", "uwu", "chibi joy", "pepelaugh", "starstruck", "excited",
        "blushing", "smitten", "error 404", "api crash", "net crash",
        "buffering", "hypnotized", "deadpan", "sarcastic"
    )

    private val intenseShakeSet = setOf(
        "angry", "rage", "baka", "shocked", "terrified", "scared",
        "heavy sobbing", "crying", "menacing", "nani"
    )

    private val laughBout = floatArrayOf(0f, 2f, 1.5f, 1.5f, 1f, 1f, 2f, 0f)
    private val sobBout = floatArrayOf(0f, 2.2f, 1.4f, 0.9f, 1.8f, 0.5f, 0.2f, 0f)

    fun setStyleAndExpression(style: String, exprName: String) {
        gender = style
        val exp = AvatarData.get(context, style, exprName)
        if (exp != null) {
            setExpression(exp)
        }
    }

    fun setMood(mood: String) {
        val exp = AvatarData.forMood(context, gender, mood)
        if (exp != null) {
            setExpression(exp)
        }
    }

    fun blinkNow() {
        triggerBlink()
    }

    fun triggerBlink() {
        blinkActive = true
        blinkHoldUntilMs = SystemClock.uptimeMillis() + 165L
        dirtCounter = 0f
        invalidate()
    }

    fun setExpression(expr: AvatarExpression, fromIdle: Boolean = false) {
        if (!fromIdle) {
            lastInteractionMs = SystemClock.uptimeMillis()
            idleStage = 0
        }
        currentExpr = expr
        queueBgExpressionText(expr.name)
        syncParticles(expr)
        invalidate()
    }

    private fun queueBgExpressionText(rawName: String) {
        val clean = rawName.substringBefore(" - ").trim()
        if (clean.isEmpty() || clean.equals(lastQueuedName, ignoreCase = true)) return
        lastQueuedName = clean
        bgTextQueue.add(BgTextItem(clean, SystemClock.uptimeMillis()))
        if (bgTextQueue.size > 6) {
            bgTextQueue.removeAt(0)
        }
    }

    private fun syncParticles(expr: AvatarExpression) {
        val pts = expr.points
        val rng = Random(20261017)
        val isFirst = particles.isEmpty()
        val next = ArrayList<Particle>(pts.size)
        for (i in pts.indices) {
            val p = pts[i]
            val sz = rng.nextInt(5, 10).toFloat()
            if (!isFirst && i < particles.size) {
                val old = particles[i]
                next.add(Particle(old.cx, old.cy, p.x, p.y, old.vx, old.vy, old.alpha, sz, p.kind, p.left))
            } else if (!isFirst && particles.isNotEmpty()) {
                val donor = particles[i % particles.size]
                next.add(Particle(donor.cx, donor.cy, p.x, p.y, 0f, 0f, donor.alpha, sz, p.kind, p.left))
            } else {
                next.add(Particle(p.x, p.y, p.x, p.y, 0f, 0f, 255f, sz, p.kind, p.left))
            }
        }
        particles.clear()
        particles.addAll(next)
    }

    private fun sampleBout(curve: FloatArray, tSec: Float, cycleSec: Float): Float {
        val n = curve.size
        val pos = ((tSec / cycleSec) % 1f) * n
        val idx = pos.toInt() % n
        val frac = (pos - pos.toInt()).pow(0.62f)
        return curve[idx] * (1f - frac) + curve[(idx + 1) % n] * frac
    }

    private fun stepPhysics() {
        val expr = currentExpr ?: return
        val nowMs = SystemClock.uptimeMillis()
        val dtMs = (nowMs - lastStepMs).coerceIn(1L, 100L).toFloat()
        lastStepMs = nowMs
        val tSec = nowMs * 0.001f
        val bl = expr.name.lowercase()
        val isCrash = bl == "api crash" || bl == "net crash"

        val idleElapsed = nowMs - lastInteractionMs
        if (!isCrash && !isTalking) {
            if (idleStage == 0 && idleElapsed > 26000L) {
                idleStage = 1
                preIdleExpr = expr
                lastInteractionMs = nowMs
                AvatarData.get(context, gender, "Tired")?.let { setExpression(it, fromIdle = true) }
            } else if (idleStage == 1 && idleElapsed > 10000L) {
                idleStage = 2
                AvatarData.get(context, gender, "Sleepy")?.let { setExpression(it, fromIdle = true) }
            }
        }

        val canBlink = expr.blinkEnabled && !noBlinkSet.contains(bl)
        if (canBlink) {
            dirtPassiveAccumMs += dtMs
            if (dirtPassiveAccumMs >= 1000f) {
                dirtPassiveAccumMs -= 1000f
                dirtCounter += Random.nextFloat() * 2f + 1f
            }
            if (!blinkActive && dirtCounter >= 15f) {
                blinkActive = true
                blinkHoldUntilMs = nowMs + 150L
                dirtCounter = 0f
            }
        }
        if (blinkActive && nowMs >= blinkHoldUntilMs) {
            blinkActive = false
            dirtCounter = 0f
        }

        targetBlink = if (blinkActive && canBlink) 160f else 0f
        val blinkLerp = if (bl.contains("tired")) 0.06f else 0.35f
        currentBlinkOffset += (targetBlink - currentBlinkOffset) * blinkLerp
        if (currentBlinkOffset < 0.3f && targetBlink == 0f) currentBlinkOffset = 0f

        val extraEdge = when {
            bl.contains("tired") -> 45f
            bl.contains("annoyed") || bl.contains("smug") || bl.contains("sad") -> 30f
            else -> 0f
        }
        val eyelidEdge = 150f + extraEdge + currentBlinkOffset

        val breathY = sin(nowMs * 0.003f) * 8f
        val jitterAmp = if (intenseShakeSet.any { bl.contains(it) }) 3.0f else 0.45f
        val laughDy = when {
            bl.contains("laugh") || bl.contains("chibi joy") -> -sampleBout(laughBout, tSec, 1.35f) * 6.5f
            bl.contains("sob") || bl.contains("crying") -> sampleBout(sobBout, tSec, 1.70f) * 5.0f
            else -> 0f
        }
        val isDizzy = bl.contains("dizzy") || bl.contains("hypnotized")

        val touchActive = nowMs <= touchActiveUntilMs && touchSpeed > 0.15f
        val speedFactor = (touchSpeed / 26f).coerceIn(0f, 1f)
        val repulseStrength = 0.42f * speedFactor
        val mouthDrop = if (isTalking) talkOpenness * 14f else 0f

        for (i in particles.indices) {
            val p = particles[i]
            if (i < expr.points.size) {
                p.tx = expr.points[i].x
                p.ty = expr.points[i].y
            }
            val kind = p.kind
            val isLeft = p.left
            val sideBlinks = if (isLeft) expr.blinkLeft else expr.blinkRight
            val effBlink = if (canBlink && sideBlinks) currentBlinkOffset else 0f

            if (isCrash && kind == "dust") {
                p.vy += 0.8f
                p.vx *= 0.95f
                if (touchActive && hypot(touchCanvasX - p.cx, touchCanvasY - p.cy) <= 55f) {
                    p.vx += touchRelX * 0.8f
                    p.vy += touchRelY * 0.8f
                }
                p.cx += p.vx
                p.cy += p.vy
                if (p.cy >= 340f) {
                    p.cy = 340f
                    p.vy *= -0.3f
                }
                p.cx = p.cx.coerceIn(20f, 580f)
                p.alpha = 255f
                continue
            }

            var tx = p.tx
            var ty = p.ty + breathY + laughDy
            if (isTalking && (kind == "icon" || kind == "bottom_bar")) {
                ty += mouthDrop
            }
            val restingTy = ty

            if (isDizzy && (kind == "eyelid" || kind == "stem")) {
                val ecx = if (isLeft) 200f else 400f
                val ecy = 215f + breathY
                val dx0 = tx - ecx
                val dy0 = p.ty - 215f
                val ang = tSec * if (isLeft) 4.5f else -4.5f
                tx = ecx + dx0 * cos(ang) - dy0 * sin(ang)
                ty = ecy + dx0 * sin(ang) + dy0 * cos(ang)
            }

            if (kind == "tear") {
                ty += (tSec * 44f + (if (isLeft) 0f else 11f) + p.ty * 0.35f) % 28f
            } else if (kind == "cartoon_sweat") {
                val ph = (tSec * 0.85f + (if (isLeft) 0.3f else 0f)) % 1f
                ty += (ph * 1.45f).coerceAtMost(1f).pow(1.6f) * 22f
            }

            when (kind) {
                "eyelid" -> {
                    ty = (ty + effBlink).coerceAtMost(300f)
                    p.alpha = 255f
                }
                "mid_bar" -> {
                    ty += effBlink.coerceAtMost(25f)
                    p.alpha = if (effBlink > 1.5f && restingTy < eyelidEdge) {
                        (p.alpha - 80f).coerceAtLeast(0f)
                    } else {
                        (p.alpha + 80f).coerceAtMost(255f)
                    }
                }
                "stem", "bottom_bar" -> {
                    p.alpha = if (effBlink > 1.5f && restingTy < eyelidEdge) {
                        (p.alpha - 80f).coerceAtLeast(0f)
                    } else {
                        (p.alpha + 80f).coerceAtMost(255f)
                    }
                }
                "eyebrow" -> {
                    val dip = if (isLeft) expr.leftEyebrowDip else expr.rightEyebrowDip
                    ty += (effBlink * 0.08f).coerceAtMost(dip)
                    p.alpha = 255f
                }
                else -> p.alpha = 255f
            }

            if (touchActive && repulseStrength > 0.001f) {
                val dist = hypot(touchCanvasX - p.cx, touchCanvasY - p.cy)
                if (dist < 65f) {
                    val falloff = 1f - (dist / 65f)
                    val push = repulseStrength * falloff
                    p.cx -= (touchCanvasX - p.cx) * push - touchRelX * (0.28f * falloff)
                    ty -= (touchCanvasY - ty) * push - touchRelY * (0.28f * falloff)
                }
            }

            p.cx += (tx - p.cx) * 0.24f
            p.cy += (ty - p.cy) * 0.24f
            if (jitterAmp > 0f) {
                p.cx += (Random.nextFloat() * 2f - 1f) * jitterAmp
                p.cy += (Random.nextFloat() * 2f - 1f) * jitterAmp
            }
        }

        touchRelX *= 0.18f
        touchRelY *= 0.18f
        touchSpeed = hypot(touchRelX, touchRelY)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val s = min(w / 600f, h / 400f) * userZoom
        val ox = (w - 600f * s) * 0.5f
        val oy = (h - 400f * s) * 0.5f
        val nx = (event.x - ox) / s.coerceAtLeast(0.01f)
        val ny = (event.y - oy) / s.coerceAtLeast(0.01f)

        val nowMs = SystemClock.uptimeMillis()
        lastInteractionMs = nowMs
        if (idleStage > 0 && preIdleExpr != null) {
            val restore = preIdleExpr
            preIdleExpr = null
            idleStage = 0
            if (restore != null) setExpression(restore)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchCanvasX = nx
                touchCanvasY = ny
                val hitEye = particles.any { hypot(nx - it.cx, ny - it.cy) <= 24f }
                if (hitEye) {
                    dirtCounter += 4f
                    if (Random.nextFloat() < 0.55f) triggerBlink()
                }
                onAvatarTapped?.invoke()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = nx - touchCanvasX
                val dy = ny - touchCanvasY
                if (hypot(dx, dy) < 180f) {
                    touchRelX = dx
                    touchRelY = dy
                    touchSpeed = hypot(dx, dy)
                    touchActiveUntilMs = nowMs + 35L
                    dirtCounter += 0.35f
                }
                touchCanvasX = nx
                touchCanvasY = ny
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun drawNebula(canvas: Canvas, w: Float, h: Float) {
        val nowSec = SystemClock.uptimeMillis() * 0.001f
        val cx = w * 0.5f
        val cy = h * 0.48f
        val baseRad = min(w, h) * 0.46f
        val boost = audioLevel.coerceIn(0f, 1f)
        val colors = intArrayOf(
            Color.rgb(168, 85, 247),
            Color.rgb(232, 121, 249),
            Color.rgb(59, 130, 246),
            Color.rgb(139, 92, 246),
            Color.rgb(6, 182, 212),
            Color.rgb(217, 70, 239)
        )
        for (i in 0 until 18) {
            val ang = nowSec * (0.35f + (i % 4) * 0.12f) + i * (6.28318f / 18f)
            val orbit = baseRad * (0.18f + 0.25f * sin(nowSec * 0.7f + i)) * (1f + 0.55f * boost)
            val px = cx + cos(ang) * orbit
            val py = cy + sin(ang) * orbit * 0.78f
            val r = baseRad * (0.38f + (i % 3) * 0.11f) * (1f + 0.45f * boost)
            val col = colors[i % colors.size]
            val alpha = (26 + (boost * 54).toInt()).coerceIn(14, 98)
            paint.shader = RadialGradient(
                px, py, r.coerceAtLeast(10f),
                Color.argb(alpha, Color.red(col), Color.green(col), Color.blue(col)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(px, py, r, paint)
        }
        paint.shader = null
    }

    private fun drawBgTypewriterStack(canvas: Canvas, w: Float, h: Float) {
        if (bgTextQueue.isEmpty()) return
        val nowMs = SystemClock.uptimeMillis()
        val fontPx = (min(w, h) * 0.068f).coerceIn(22f, 48f)
        bgTextPaint.textSize = fontPx
        val lineH = fontPx + 10f
        val baseTopY = (h * 0.06f).coerceAtLeast(24f)

        val alive = mutableListOf<Pair<BgTextItem, Pair<String, Float>>>()
        for (item in bgTextQueue) {
            val n = item.text.length
            if (n == 0) continue
            val elapsed = (nowMs - item.spawnMs).coerceAtLeast(0L).toFloat()
            val typeDur = n * 38f
            val holdEnd = typeDur + 30000f
            val bsDur = n * 26f
            val totalDur = holdEnd + bsDur
            if (elapsed >= totalDur) continue

            val vis: String
            val aMult: Float
            if (elapsed < typeDur) {
                val chars = ((elapsed / 38f).toInt() + 1).coerceIn(1, n)
                vis = item.text.substring(0, chars) + "▎"
                aMult = (0.4f + 0.6f * (chars / n.toFloat())).coerceAtMost(1f)
            } else if (elapsed < holdEnd) {
                vis = item.text
                aMult = 1f
            } else {
                val deleted = ((elapsed - holdEnd) / 26f).toInt() + 1
                val rem = (n - deleted).coerceAtLeast(0)
                if (rem <= 0) continue
                vis = item.text.substring(0, rem) + "▎"
                aMult = (rem / n.toFloat()).coerceAtLeast(0.35f)
            }
            alive.add(item to (vis to aMult))
        }
        bgTextQueue.clear()
        bgTextQueue.addAll(alive.map { it.first })

        for (idx in alive.indices) {
            val (item, pair) = alive[idx]
            val (visTxt, am) = pair
            val targetY = baseTopY + idx * lineH
            if (item.renderY < 0f) item.renderY = targetY
            else item.renderY += (targetY - item.renderY) * 0.25f

            val tw = bgTextPaint.measureText(visTxt)
            val tx = ((w - tw) * 0.5f).coerceAtLeast(12f)
            val ty = item.renderY + fontPx

            bgTextPaint.color = Color.argb((95 * am).toInt(), 46, 16, 101)
            canvas.drawText(visTxt, tx + 2f, ty + 2f, bgTextPaint)

            bgTextPaint.color = Color.argb((148 * am).toInt(), 192, 132, 252)
            canvas.drawText(visTxt, tx, ty, bgTextPaint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (currentExpr == null) {
            setStyleAndExpression(gender, "Happy")
        }
        stepPhysics()

        val w = width.toFloat()
        val h = height.toFloat()
        if (showNebula) {
            drawNebula(canvas, w, h)
        }
        drawBgTypewriterStack(canvas, w, h)

        val s = min(w / 600f, h / 400f) * userZoom
        val ox = (w - 600f * s) * 0.5f
        val oy = (h - 400f * s) * 0.5f

        paint.style = Paint.Style.FILL
        for (p in particles) {
            val a = p.alpha.toInt().coerceIn(0, 255)
            if (a <= 2) continue
            val baseCol = when (p.kind) {
                "eyelid", "mid_bar", "bottom_bar" -> Color.rgb(168, 85, 247)
                "eyebrow", "icon" -> Color.rgb(192, 132, 252)
                "stem" -> Color.rgb(248, 244, 255)
                "blush", "perm_blush" -> Color.rgb(244, 114, 182)
                "tear" -> Color.rgb(56, 189, 248)
                "cartoon_sweat" -> Color.rgb(103, 232, 249)
                "exclamation" -> Color.rgb(248, 113, 113)
                "dust" -> Color.rgb(245, 248, 255)
                else -> Color.rgb(168, 85, 247)
            }
            paint.color = Color.argb(a, Color.red(baseCol), Color.green(baseCol), Color.blue(baseCol))
            val cx = p.cx.coerceIn(24f, 576f)
            val cy = p.cy.coerceIn(18f, 382f)
            val px = ox + cx * s
            val py = oy + cy * s
            val sz = (p.size * s).coerceAtLeast(2.8f)
            val rad = (sz * 0.28f).coerceAtLeast(1.4f)
            canvas.drawRoundRect(
                RectF(px - sz * 0.5f, py - sz * 0.5f, px + sz * 0.5f, py + sz * 0.5f),
                rad, rad, paint
            )
        }

        postInvalidateOnAnimation()
    }
}
