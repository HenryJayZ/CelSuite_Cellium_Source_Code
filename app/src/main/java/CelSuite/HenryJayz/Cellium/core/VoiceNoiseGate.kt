package CelSuite.HenryJayz.Cellium.core

import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Shared audio helpers for voice input:
 *  - SteadyNoiseTracker: learns the room floor and spots steady music/fan beds
 *    that should not keep extending the recording or count as speech.
 *  - denoisePcm16: lightweight high-pass + adaptive stationary noise gate +
 *    peak normalization applied before cloud Whisper sends a clip.
 */
object VoiceNoiseGate {
    data class LevelState(
        val ambientDb: Float,
        val isModulatedSpeech: Boolean,
        val isSteadyNoise: Boolean,
        val meanDb: Float,
        val stdDb: Float,
    )

    class SteadyNoiseTracker(private val windowSize: Int = 30) {
        private val levels = ArrayDeque<Float>()
        private var lastMs = 0L
        var ambientDb: Float = 2.5f
            private set
        var isSteadyNoise: Boolean = false
            private set

        fun reset() {
            levels.clear()
            lastMs = 0L
            ambientDb = 2.5f
            isSteadyNoise = false
        }

        fun onLevel(rmsDb: Float, nowMs: Long = SystemClock.elapsedRealtime()): LevelState {
            val v = rmsDb.coerceIn(-2f, 30f)
            if (lastMs != 0L && nowMs - lastMs > 2500L) {
                levels.clear()
                isSteadyNoise = false
            }
            lastMs = nowMs
            levels.addLast(v)
            while (levels.size > windowSize) levels.removeFirst()
            val mean = levels.average().toFloat()
            var variance = 0.0
            for (x in levels) variance += (x - mean) * (x - mean)
            variance /= levels.size.coerceAtLeast(1)
            val std = sqrt(variance).toFloat()
            val range = (levels.maxOrNull() ?: v) - (levels.minOrNull() ?: v)
            val loudEnough = mean > ambientDb + 0.9f
            // A steady loudness plateau for ~1s (low variance, narrow range) is
            // treated as background music / fan / AC rather than syllables.
            isSteadyNoise = levels.size >= 18 && std <= 0.85f && range <= 3.4f && loudEnough
            val modulated = (v - ambientDb) > 2.4f && v > 2.2f && !isSteadyNoise
            if (!isSteadyNoise && (mean < ambientDb + 1.2f || v < ambientDb + 1.2f)) {
                // Keep the quiet-room floor while a steady bed is active; if ambient
                // chased the bed, loudEnough would fail and the plateau would toggle off.
                ambientDb = ambientDb * 0.88f + v * 0.12f
            }
            return LevelState(ambientDb, modulated, isSteadyNoise, mean, std)
        }
    }

    /**
     * Clean 16-bit mono PCM without touching duration or speech formants.
     * Hardware NoiseSuppressor handles the device DSP; this removes leftover
     * steady floor/hum and normalizes quiet speech for Whisper.
     */
    fun denoisePcm16(pcm: ByteArray, sampleRate: Int = 16000): ByteArray {
        if (pcm.size < 1280) return pcm
        val n = pcm.size / 2
        val x = FloatArray(n)
        var i = 0
        while (i < n) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            x[i] = ((hi shl 8) or lo).toShort().toFloat() / 32768f
            i++
        }
        // 130 Hz one-pole high-pass for rumble / AC / desk thump.
        val hp = FloatArray(n)
        val rc = 1f - (2f * Math.PI.toFloat() * 130f / sampleRate.coerceAtLeast(8000))
        var prevX = 0f
        var prevY = 0f
        for (k in 0 until n) {
            val y = rc * (prevY + x[k] - prevX)
            prevX = x[k]
            prevY = y
            hp[k] = y
        }
        val frame = (sampleRate / 50).coerceAtLeast(160)
        val frames = (n + frame - 1) / frame
        val rms = FloatArray(frames)
        for (f in 0 until frames) {
            val start = f * frame
            val end = minOf(n, start + frame)
            var sum = 0.0
            for (k in start until end) sum += hp[k] * hp[k]
            rms[f] = sqrt(sum / (end - start).coerceAtLeast(1)).toFloat()
        }
        val sorted = rms.copyOf().also { it.sort() }
        val floor = sorted[(sorted.size * 0.20f).toInt().coerceIn(0, sorted.lastIndex)]
        val gain = FloatArray(frames)
        var prevGain = 1f
        for (f in 0 until frames) {
            val ratio = rms[f] / (floor + 1e-5f)
            val target = when {
                ratio <= 1.15f -> 0.14f
                ratio >= 1.80f -> 1f
                else -> 0.14f + ((ratio - 1.15f) / 0.65f) * 0.86f
            }
            prevGain = prevGain * 0.55f + target * 0.45f
            gain[f] = prevGain
        }
        val out = FloatArray(n)
        var peak = 0f
        for (k in 0 until n) {
            val g = gain[(k / frame).coerceIn(0, frames - 1)]
            val y = hp[k] * g
            out[k] = y
            val a = abs(y)
            if (a > peak) peak = a
        }
        val norm = if (peak > 0.012f && peak < 0.65f) minOf(3.2f, 0.72f / peak) else 1f
        val result = ByteArray(n * 2)
        for (k in 0 until n) {
            val v = (out[k] * norm * 32767f).coerceIn(-32768f, 32767f).toInt()
            result[k * 2] = (v and 0xFF).toByte()
            result[k * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return result
    }
}
