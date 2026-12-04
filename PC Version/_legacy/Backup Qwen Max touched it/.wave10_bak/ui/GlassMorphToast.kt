package HenryJayZ.CelSuite.Cellium.ui

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.max
import kotlin.math.min

class GlassMorphToast(context: Context, private val fullMessage: String) : View(context) {

    private val circleD = (44f * resources.displayMetrics.density)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8F4FF")
        textSize = 13f * resources.displayMetrics.scaledDensity
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
        color = Color.parseColor("#D946EF")
    }

    private var phase = "RISE"
    private var phaseT0 = SystemClock.uptimeMillis()
    private var curW = circleD
    private var curYOffset = 90f * resources.displayMetrics.density
    private var visText = ""

    private fun cubicBezierOut(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        val elapsed = (now - phaseT0).toFloat()
        val density = resources.displayMetrics.density
        val maxPillW = (width - 32f * density).coerceAtLeast(circleD)
        val fullTextW = textPaint.measureText(fullMessage) + 42f * density
        val targetPillW = min(maxPillW, max(circleD + 40f * density, fullTextW))

        when (phase) {
            "RISE" -> {
                val u = cubicBezierOut((elapsed / 260f).coerceIn(0f, 1f))
                curYOffset = (1f - u) * 90f * density
                curW = circleD
                visText = "✦"
                if (elapsed >= 260f) {
                    phase = "TYPING"
                    phaseT0 = now
                }
            }
            "TYPING" -> {
                curYOffset = 0f
                val n = fullMessage.length.coerceAtLeast(1)
                val chars = ((elapsed / 20f).toInt() + 1).coerceIn(1, n)
                visText = fullMessage.substring(0, chars)
                val curTextW = textPaint.measureText(visText) + 42f * density
                curW = min(targetPillW, max(circleD, curTextW))
                if (chars >= n) {
                    phase = "HOLD"
                    phaseT0 = now
                }
            }
            "HOLD" -> {
                curYOffset = 0f
                visText = fullMessage
                curW = targetPillW
                if (elapsed >= 3800f) {
                    phase = "BACKSPACE"
                    phaseT0 = now
                }
            }
            "BACKSPACE" -> {
                val n = fullMessage.length.coerceAtLeast(1)
                val deleted = (elapsed / 16f).toInt() + 1
                val rem = (n - deleted).coerceAtLeast(0)
                visText = if (rem > 0) fullMessage.substring(0, rem) else ""
                val curTextW = if (rem > 0) textPaint.measureText(visText) + 42f * density else circleD
                curW = max(circleD, min(targetPillW, curTextW))
                if (rem <= 0) {
                    phase = "DROP"
                    phaseT0 = now
                }
            }
            "DROP" -> {
                val u = (elapsed / 220f).coerceIn(0f, 1f)
                curYOffset = u * u * 95f * density
                curW = circleD
                visText = ""
                if (elapsed >= 220f) {
                    (parent as? ViewGroup)?.removeView(this)
                    return
                }
            }
        }

        val cx = width * 0.5f
        val top = (height - circleD - 86f * density) + curYOffset
        val rect = RectF(cx - curW * 0.5f, top, cx + curW * 0.5f, top + circleD)
        bgPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            Color.argb(242, 26, 14, 48),
            Color.argb(245, 14, 9, 28),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, circleD * 0.5f, circleD * 0.5f, bgPaint)
        canvas.drawRoundRect(rect, circleD * 0.5f, circleD * 0.5f, borderPaint)

        if (visText.isNotEmpty()) {
            val availTextW = (curW - 28f * density).coerceAtLeast(10f)
            val displayStr = if (textPaint.measureText(visText) > availTextW && visText.length > 6) {
                "…" + visText.takeLast((availTextW / (textPaint.textSize * 0.58f)).toInt().coerceAtLeast(4))
            } else {
                visText
            }
            val tw = textPaint.measureText(displayStr)
            val fm = textPaint.fontMetrics
            val ty = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(displayStr, cx - tw * 0.5f, ty, textPaint)
        }

        postInvalidateOnAnimation()
    }

    companion object {
        fun show(activity: Activity, message: String) {
            activity.runOnUiThread {
                val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return@runOnUiThread
                val toast = GlassMorphToast(activity, message)
                val lp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                }
                toast.isClickable = false
                root.addView(toast, lp)
            }
        }
    }
}
