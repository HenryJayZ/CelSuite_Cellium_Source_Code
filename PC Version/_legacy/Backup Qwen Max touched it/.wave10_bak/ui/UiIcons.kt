package HenryJayZ.CelSuite.Cellium.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.math.sin

/**
 * Hardware-accelerated Vector Icon Drawable Engine (`UiIcons.kt`).
 * Replaces emojis across the entire Android UI with crisp, scalable 24dp vector paths.
 */
object UiIcons {
    enum class Kind {
        MENU, HISTORY, SETTINGS, SPARKLE, BOLT, WAVEFORM_LIVE, MIC, SEND, STOP,
        PLUS, EYE, COPY, EDIT, BRANCH, PLAY, CHECK, SHIELD, TERMINAL, TRASH,
        VOLUME, USER, REFRESH, BACK, CLOSE, CAMERA, PIN, SLIDERS, BOOKMARK
    }

    fun drawable(context: Context, kind: Kind, color: Int = Color.WHITE, sizeDp: Int = 20): Drawable {
        val px = (sizeDp * context.resources.displayMetrics.density).toInt().coerceAtLeast(16)
        return object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = px * 0.095f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.FILL
            }

            override fun getIntrinsicWidth(): Int = px
            override fun getIntrinsicHeight(): Int = px

            override fun draw(canvas: Canvas) {
                val b = bounds
                val w = b.width().toFloat().coerceAtLeast(1f)
                val h = b.height().toFloat().coerceAtLeast(1f)
                val s = min(w, h) / 24f
                canvas.save()
                canvas.translate(b.left + (w - 24f * s) * 0.5f, b.top + (h - 24f * s) * 0.5f)
                canvas.scale(s, s)
                paint.strokeWidth = 2.1f
                val path = Path()

                when (kind) {
                    Kind.MENU -> {
                        canvas.drawLine(4f, 7f, 20f, 7f, paint)
                        canvas.drawLine(4f, 12f, 16f, 12f, paint)
                        canvas.drawLine(4f, 17f, 20f, 17f, paint)
                    }
                    Kind.HISTORY -> {
                        canvas.drawCircle(12f, 12f, 8.5f, paint)
                        canvas.drawLine(12f, 7.5f, 12f, 12f, paint)
                        canvas.drawLine(12f, 12f, 15.5f, 14f, paint)
                    }
                    Kind.SETTINGS, Kind.SLIDERS -> {
                        canvas.drawLine(4f, 7f, 20f, 7f, paint)
                        canvas.drawCircle(9f, 7f, 2.3f, fillPaint)
                        canvas.drawLine(4f, 12f, 20f, 12f, paint)
                        canvas.drawCircle(15f, 12f, 2.3f, fillPaint)
                        canvas.drawLine(4f, 17f, 20f, 17f, paint)
                        canvas.drawCircle(11f, 17f, 2.3f, fillPaint)
                    }
                    Kind.SPARKLE -> {
                        path.moveTo(12f, 3f)
                        path.quadTo(12f, 12f, 21f, 12f)
                        path.quadTo(12f, 12f, 12f, 21f)
                        path.quadTo(12f, 12f, 3f, 12f)
                        path.quadTo(12f, 12f, 12f, 3f)
                        canvas.drawPath(path, fillPaint)
                    }
                    Kind.BOLT -> {
                        path.moveTo(13f, 2.5f)
                        path.lineTo(5.5f, 13.5f)
                        path.lineTo(11.5f, 13.5f)
                        path.lineTo(10.5f, 21.5f)
                        path.lineTo(18.5f, 10.5f)
                        path.lineTo(12.5f, 10.5f)
                        path.close()
                        canvas.drawPath(path, fillPaint)
                    }
                    Kind.WAVEFORM_LIVE -> {
                        canvas.drawLine(4f, 10f, 4f, 14f, paint)
                        canvas.drawLine(8f, 6f, 8f, 18f, paint)
                        canvas.drawLine(12f, 3.5f, 12f, 20.5f, paint)
                        canvas.drawLine(16f, 7f, 16f, 17f, paint)
                        canvas.drawLine(20f, 9.5f, 20f, 14.5f, paint)
                    }
                    Kind.MIC -> {
                        canvas.drawRoundRect(RectF(9f, 3.5f, 15f, 13.5f), 3f, 3f, paint)
                        canvas.drawArc(RectF(6f, 7.5f, 18f, 17f), 0f, 180f, false, paint)
                        canvas.drawLine(12f, 17f, 12f, 20.5f, paint)
                        canvas.drawLine(8.5f, 20.5f, 15.5f, 20.5f, paint)
                    }
                    Kind.SEND -> {
                        path.moveTo(3.5f, 11.5f)
                        path.lineTo(20.5f, 4f)
                        path.lineTo(14f, 20.5f)
                        path.lineTo(11f, 13.5f)
                        path.close()
                        canvas.drawPath(path, fillPaint)
                    }
                    Kind.STOP -> {
                        canvas.drawRoundRect(RectF(6.5f, 6.5f, 17.5f, 17.5f), 2.5f, 2.5f, fillPaint)
                    }
                    Kind.PLUS -> {
                        canvas.drawLine(12f, 5f, 12f, 19f, paint)
                        canvas.drawLine(5f, 12f, 19f, 12f, paint)
                    }
                    Kind.EYE -> {
                        path.moveTo(2.5f, 12f)
                        path.quadTo(12f, 4.5f, 21.5f, 12f)
                        path.quadTo(12f, 19.5f, 2.5f, 12f)
                        canvas.drawPath(path, paint)
                        canvas.drawCircle(12f, 12f, 2.5f, fillPaint)
                    }
                    Kind.COPY -> {
                        canvas.drawRoundRect(RectF(8.5f, 8.5f, 19.5f, 19.5f), 2f, 2f, paint)
                        path.moveTo(15.5f, 8.5f)
                        path.lineTo(15.5f, 5.5f)
                        path.lineTo(5f, 5.5f)
                        path.lineTo(5f, 15.5f)
                        path.lineTo(8.5f, 15.5f)
                        canvas.drawPath(path, paint)
                    }
                    Kind.EDIT -> {
                        path.moveTo(4.5f, 19.5f)
                        path.lineTo(8.5f, 18.5f)
                        path.lineTo(19f, 8f)
                        path.lineTo(16f, 5f)
                        path.lineTo(5.5f, 15.5f)
                        path.close()
                        canvas.drawPath(path, paint)
                    }
                    Kind.BRANCH -> {
                        canvas.drawCircle(7f, 6f, 2.2f, paint)
                        canvas.drawCircle(17f, 8f, 2.2f, paint)
                        canvas.drawCircle(7f, 18f, 2.2f, paint)
                        canvas.drawLine(7f, 8.2f, 7f, 15.8f, paint)
                        path.moveTo(17f, 10.2f)
                        path.quadTo(17f, 14f, 7f, 14f)
                        canvas.drawPath(path, paint)
                    }
                    Kind.PLAY -> {
                        path.moveTo(7f, 5f)
                        path.lineTo(19f, 12f)
                        path.lineTo(7f, 19f)
                        path.close()
                        canvas.drawPath(path, fillPaint)
                    }
                    Kind.CHECK -> {
                        path.moveTo(4.5f, 12.5f)
                        path.lineTo(9.5f, 17.5f)
                        path.lineTo(19.5f, 6.5f)
                        canvas.drawPath(path, paint)
                    }
                    Kind.SHIELD -> {
                        path.moveTo(12f, 3f)
                        path.lineTo(19.5f, 6f)
                        path.quadTo(19.5f, 15.5f, 12f, 21f)
                        path.quadTo(4.5f, 15.5f, 4.5f, 6f)
                        path.close()
                        canvas.drawPath(path, paint)
                    }
                    Kind.TERMINAL -> {
                        canvas.drawRoundRect(RectF(3.5f, 4.5f, 20.5f, 19.5f), 2.5f, 2.5f, paint)
                        path.moveTo(7.5f, 9.5f)
                        path.lineTo(10.5f, 12f)
                        path.lineTo(7.5f, 14.5f)
                        canvas.drawPath(path, paint)
                        canvas.drawLine(12.5f, 14.5f, 16.5f, 14.5f, paint)
                    }
                    Kind.TRASH -> {
                        canvas.drawLine(5f, 6.5f, 19f, 6.5f, paint)
                        canvas.drawRoundRect(RectF(7f, 6.5f, 17f, 20f), 1.8f, 1.8f, paint)
                        canvas.drawLine(9.5f, 4f, 14.5f, 4f, paint)
                    }
                    Kind.VOLUME -> {
                        path.moveTo(5f, 9.5f)
                        path.lineTo(9f, 9.5f)
                        path.lineTo(13.5f, 5.5f)
                        path.lineTo(13.5f, 18.5f)
                        path.lineTo(9f, 14.5f)
                        path.lineTo(5f, 14.5f)
                        path.close()
                        canvas.drawPath(path, paint)
                        canvas.drawArc(RectF(13f, 8f, 18.5f, 16f), -60f, 120f, false, paint)
                    }
                    Kind.USER -> {
                        canvas.drawCircle(12f, 8f, 3.6f, paint)
                        canvas.drawArc(RectF(5f, 14f, 19f, 23f), 180f, 180f, false, paint)
                    }
                    Kind.REFRESH -> {
                        canvas.drawArc(RectF(4.5f, 4.5f, 19.5f, 19.5f), -30f, 290f, false, paint)
                        path.moveTo(16f, 3.5f)
                        path.lineTo(20f, 6.5f)
                        path.lineTo(15.5f, 8.5f)
                        canvas.drawPath(path, paint)
                    }
                    Kind.BACK -> {
                        path.moveTo(15f, 5f)
                        path.lineTo(8f, 12f)
                        path.lineTo(15f, 19f)
                        canvas.drawPath(path, paint)
                    }
                    Kind.CLOSE -> {
                        canvas.drawLine(6f, 6f, 18f, 18f, paint)
                        canvas.drawLine(18f, 6f, 6f, 18f, paint)
                    }
                    Kind.CAMERA -> {
                        canvas.drawRoundRect(RectF(3.5f, 6.5f, 20.5f, 19f), 2.5f, 2.5f, paint)
                        canvas.drawCircle(12f, 12.8f, 3.2f, paint)
                    }
                    Kind.PIN, Kind.BOOKMARK -> {
                        path.moveTo(6.5f, 4f)
                        path.lineTo(17.5f, 4f)
                        path.lineTo(17.5f, 20f)
                        path.lineTo(12f, 15.5f)
                        path.lineTo(6.5f, 20f)
                        path.close()
                        canvas.drawPath(path, paint)
                    }
                }
                canvas.restore()
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
                fillPaint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                paint.colorFilter = colorFilter
                fillPaint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }
}

// Studio Sound Effects Engine (SoundFX).
// Plays bundled audio files from assets/sounds/ if present, or synthesizes harmonic UI chimes.
object SoundFX {
    fun isEnabled(context: Context): Boolean {
        return context.getSharedPreferences("cellium_prefs", Context.MODE_PRIVATE)
            .getBoolean("sound_effects_enabled", true)
    }

    fun play(context: Context, kind: String) {
        if (!isEnabled(context)) return
        thread {
            try {
                val assetFiles = context.assets.list("sounds") ?: emptyArray()
                val match = assetFiles.firstOrNull { it.lowercase().contains(kind.lowercase()) }
                if (match != null) {
                    val afd = context.assets.openFd("sounds/$match")
                    val mp = MediaPlayer()
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    mp.setOnCompletionListener { it.release() }
                    mp.prepare()
                    mp.start()
                    return@thread
                }
            } catch (_: Throwable) {
            }
            // Procedural Studio Harmonic Chime Fallback
            val (f1, f2, durMs) = when (kind) {
                "send" -> Triple(587.3f, 880.0f, 85)
                "receive" -> Triple(659.3f, 987.8f, 115)
                "live" -> Triple(523.3f, 1046.5f, 140)
                "error" -> Triple(246.9f, 196.0f, 130)
                else -> Triple(740.0f, 987.8f, 42)
            }
            synthChime(f1, f2, durMs)
        }
    }

    private fun synthChime(freq1: Float, freq2: Float, durationMs: Int) {
        try {
            val sr = 24000
            val totalSamples = (sr * durationMs) / 1000
            val pcm = ShortArray(totalSamples)
            for (i in 0 until totalSamples) {
                val u = i.toFloat() / totalSamples.toFloat()
                val env = (1f - u) * (1f - u)
                val f = if (u < 0.45f) freq1 else freq2
                val v = sin(2.0 * Math.PI * f * (i.toDouble() / sr)) * env * 0.22
                pcm[i] = (v * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(wave9Boost(pcm), 0, pcm.size)
            track.play()
            Thread.sleep(durationMs.toLong() + 30L)
            track.release()
        } catch (_: Throwable) {
        }
    }

// wave9: 200% volume - clamp-doubled 16-bit PCM before AudioTrack write
private fun wave9Boost(b: ByteArray): ByteArray {
    val sb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    for (i in 0 until sb.limit()) {
        val v = (sb.get(i).toInt() * 2).coerceIn(-32768, 32767)
        sb.put(i, v.toShort())
    }
    return b
}
}
