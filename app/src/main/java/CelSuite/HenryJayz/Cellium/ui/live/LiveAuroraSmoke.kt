package CelSuite.HenryJayz.Cellium.ui.live

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.isActive
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Gemini-Live style reactive aurora smoke rendered with a tiny curl-noise physics simulation.
 * Smoke plumes rise, curl, sway and brighten from live microphone RMS / TTS mouth energy and pitch.
 */
private class AuroraPhysics {
    data class Plume(
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        val baseRadius: Float, val phase: Float, val hue: Float, val drift: Float,
    )
    data class Mote(
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        val phase: Float, val size: Float, val hue: Float,
    )

    val plumes: List<Plume>
    val motes: List<Mote>

    init {
        val rnd = Random(261219L)
        plumes = List(24) {
            Plume(
                x = rnd.nextFloat(),
                y = 0.35f + rnd.nextFloat() * 0.85f,
                vx = (rnd.nextFloat() - 0.5f) * 0.12f,
                vy = -(0.08f + rnd.nextFloat() * 0.18f),
                baseRadius = 0.12f + rnd.nextFloat() * 0.22f,
                phase = rnd.nextFloat() * 6.283f,
                hue = rnd.nextFloat(),
                drift = (rnd.nextFloat() - 0.5f) * 0.35f,
            )
        }
        motes = List(42) {
            Mote(
                x = rnd.nextFloat(),
                y = 0.45f + rnd.nextFloat() * 0.65f,
                vx = (rnd.nextFloat() - 0.5f) * 0.05f,
                vy = -(0.02f + rnd.nextFloat() * 0.09f),
                phase = rnd.nextFloat() * 6.283f,
                size = 0.7f + rnd.nextFloat() * 2.2f,
                hue = rnd.nextFloat(),
            )
        }
    }

    fun step(dt: Float, t: Float, energy: Float, pitch: Float, active: Boolean) {
        val e = energy.coerceIn(0f, 1f)
        val p = pitch.coerceIn(0f, 1f)
        val wake = if (active) 1f else 0.35f
        // Plumes: curl-like circulation + upward buoyancy + pitch vibration.
        for (b in plumes) {
            val curlX = sin(t * 0.55f + b.phase + b.y * 5.2f) * cos(t * 0.37f + b.x * 3.7f)
            val curlY = cos(t * 0.48f + b.phase * 1.3f + b.x * 4.4f) * sin(t * 0.31f + b.y * 2.8f)
            val vibrato = sin(t * (3.2f + p * 7.5f) + b.phase * 2.1f) * (0.10f + e * 0.48f) * wake
            b.vx += ((curlX * 0.42f + b.drift * 0.22f + vibrato * 0.85f) * dt)
            b.vy += ((curlY * 0.20f - (0.11f + e * 0.55f * wake + b.drift * 0.04f)) * dt)
            b.vx *= 0.991f
            b.vy *= 0.992f
            b.x += b.vx * dt
            b.y += b.vy * dt
            if (b.y < -0.12f) {
                b.y = 1.08f
                b.x = ((b.x * 1.37f + 0.18f) % 1.0f + 1.0f) % 1.0f
                b.vy = -(0.06f + e * 0.12f)
            }
            if (b.x < -0.18f) b.x = 1.16f
            if (b.x > 1.18f) b.x = -0.16f
        }
        for (m in motes) {
            val curl = sin(t * 0.8f + m.phase + m.y * 8.0f)
            m.vx += ((curl * 0.16f + sin(t * (2.4f + p * 5f) + m.phase) * 0.08f * wake) * dt)
            m.vy -= ((0.04f + e * 0.22f * wake) * dt)
            m.x += m.vx * dt
            m.y += m.vy * dt
            if (m.y < 0.28f) {
                m.y = 1.04f
                m.x = ((m.x * 1.61f + 0.31f) % 1.0f + 1.0f) % 1.0f
            }
            if (m.x < -0.04f) m.x = 1.04f
            if (m.x > 1.04f) m.x = -0.04f
        }
    }
}

@Composable
fun LiveAuroraSmoke(
    modifier: Modifier = Modifier,
    energy: Float,
    pitch: Float,
    active: Boolean,
    primary: Color,
    secondary: Color,
    accent: Color,
    smokeEnabled: Boolean = true,
    waveEnabled: Boolean = true,
) {
    val physics = remember { AuroraPhysics() }
    val latestEnergy by rememberUpdatedState(energy)
    val latestPitch by rememberUpdatedState(pitch)
    val latestActive by rememberUpdatedState(active)
    var tick by remember { mutableFloatStateOf(0f) }
    var simTime by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(smokeEnabled, waveEnabled) {
        if (!smokeEnabled && !waveEnabled) return@LaunchedEffect
        var lastNanos = 0L
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNanos == 0L) {
                    lastNanos = now
                    lastFrameNanos = now
                }
                // Cap simulation + redraw to ~30 fps; high-refresh phones were
                // re-running the whole curl-noise loop 60-120x per second.
                if (now - lastFrameNanos < 33_000_000L) return@withFrameNanos
                lastFrameNanos = now
                val dt = ((now - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0.008f, 0.040f)
                lastNanos = now
                simTime += dt
                physics.step(dt, simTime, latestEnergy, latestPitch, latestActive)
                tick = simTime
            }
        }
    }

    // Read tick so every simulation frame invalidates the canvas.
    val frame = tick
    Canvas(modifier = modifier.fillMaxWidth()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val t = frame
        val e = energy.coerceIn(0f, 1f)
        val p = pitch.coerceIn(0f, 1f)
        val minDim = min(w, h)
        val maxDim = max(w, h)
        if (!smokeEnabled && !waveEnabled) return@Canvas

        // Soft dark floor so the smoke feels grounded in the OLED black.
        if (smokeEnabled) {
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.42f to Color(0xFF080417).copy(alpha = 0.18f + e * 0.10f),
                    1.0f to Color(0xFF0D0622).copy(alpha = 0.55f),
                ),
                topLeft = Offset(0f, 0f),
                size = Size(w, h),
            )
        }

        // Large layered smoke plumes built from soft radial gradients.
        if (smokeEnabled) for (b in physics.plumes) {
            val cx = b.x * w
            val cy = b.y * h
            val pulse = 0.88f + 0.22f * sin(t * (1.1f + p * 1.4f) + b.phase) + e * 0.42f
            val radius = (b.baseRadius * maxDim * pulse).coerceAtLeast(24f)
            val baseColor = when {
                b.hue < 0.34f -> primary
                b.hue < 0.68f -> secondary
                else -> accent
            }
            val alpha = ((0.075f + e * 0.15f) * (0.65f + 0.35f * sin(t * 0.75f + b.phase * 2f))).coerceIn(0.025f, 0.28f)
            val brush = Brush.radialGradient(
                colors = listOf(
                    baseColor.copy(alpha = alpha * 1.25f),
                    baseColor.copy(alpha = alpha * 0.55f),
                    Color(0xFF3B1D6E).copy(alpha = alpha * 0.18f),
                    Color.Transparent,
                ),
                center = Offset(cx, cy),
                radius = radius,
            )
            drawOval(
                brush = brush,
                topLeft = Offset(cx - radius * 1.18f, cy - radius * 0.62f),
                size = Size(radius * 2.36f, radius * 1.24f),
            )
        }

        // Flowing aurora ribbons: sway laterally with pitch and breathe with volume.
        if (waveEnabled) {
        fun ribbonPath(seed: Float, ampScale: Float, yBase: Float): Path {
            val path = Path()
            val steps = 42
            var started = false
            for (i in 0..steps) {
                val u = i / steps.toFloat()
                val x = u * w
                val wave1 = sin(u * 7.4f + t * (0.85f + p * 1.3f) + seed)
                val wave2 = sin(u * 13.0f - t * (1.15f + p * 1.7f) + seed * 1.9f)
                val vibrato = sin(t * (4.5f + p * 8f) + u * 24f + seed) * (0.008f + e * 0.030f)
                val y = yBase + (wave1 * 0.095f + wave2 * 0.040f + vibrato) * h * ampScale
                if (!started) {
                    path.moveTo(x, y)
                    started = true
                } else {
                    path.lineTo(x, y)
                }
            }
            return path
        }

        val ribbonColors = listOf(
            primary.copy(alpha = 0.11f + e * 0.20f),
            secondary.copy(alpha = 0.09f + e * 0.18f),
            accent.copy(alpha = 0.07f + e * 0.14f),
            Color(0xFF8B5CF6).copy(alpha = 0.08f + e * 0.16f),
        )
        ribbonColors.forEachIndexed { idx, color ->
            val path = ribbonPath(idx * 1.73f, 0.82f + idx * 0.08f, 0.62f - idx * 0.035f)
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        color,
                        color.copy(alpha = color.alpha * 1.25f),
                        color,
                        Color.Transparent,
                    )
                ),
                style = Stroke(
                    width = (3f + idx * 1.6f + e * 7f).coerceAtMost(18f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }

        }

        // Bottom glow bed that pulses when Cel speaks or listens.
        if (smokeEnabled || waveEnabled) drawRect(
            brush = Brush.verticalGradient(
                0.52f to Color.Transparent,
                0.86f to primary.copy(alpha = 0.05f + e * 0.10f),
                1.0f to secondary.copy(alpha = 0.09f + e * 0.16f),
            ),
            topLeft = Offset(0f, 0f),
            size = Size(w, h),
        )

        // Tiny luminous smoke motes like backlit ash.
        if (smokeEnabled) for (m in physics.motes) {
            val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * (1.8f + p * 3.5f) + m.phase))
            val c = when {
                m.hue < 0.35f -> primary
                m.hue < 0.7f -> secondary
                else -> accent
            }
            drawCircle(
                color = c.copy(alpha = (0.12f + e * 0.42f) * twinkle),
                radius = (m.size + e * 1.4f) * minDim / 320f,
                center = Offset(m.x * w, m.y * h),
            )
        }
    }
}
