package CelSuite.HenryJayz.Cellium.core

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

/**
 * Cellium Video Attachment & Smart Frame/Audio Processor:
 * - Copies picked video to local app storage (protected with .nomedia)
 * - Extracts metadata (duration, resolution), initial keyframes, and optionally audio PCM WAV
 *   for automatic transcription via the user's configured default STT engine
 * - Exposes [extractFramesInRange] so models without native video understanding can chop exact
 *   timestamp intervals (e.g. [CHOP_VIDEO_FRAMES]) like an autonomous skill
 * - Provides raw Base64 video bytes (< 10 MB) for native video-capable models (e.g. Google Gemini)
 */
object VideoProcessor {

    private const val MAX_NATIVE_VIDEO_BYTES = 10 * 1024 * 1024

    data class AttachedVideo(
        val id: String,
        val fileName: String,
        val localPath: String,
        val mimeType: String,
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val fileSizeBytes: Long,
        val thumbnail: Bitmap?,
        val overviewFrames: List<Bitmap>,
        val transcript: String = "",
        val transcriptNote: String = "",
    ) {
        fun formattedDuration(): String {
            val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
            val mins = totalSec / 60L
            val secs = totalSec % 60L
            return "%d:%02d".format(mins, secs)
        }
    }

    fun videosDir(context: Context): File {
        val dir = context.getExternalFilesDir("videos") ?: File(context.filesDir, "videos")
        DocumentExtractor.ensureNomedia(dir)
        return dir
    }

    suspend fun importAndAnalyzeVideo(
        context: Context,
        uri: Uri,
        workspaceDir: File? = null,
    ): Result<AttachedVideo> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            var displayName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "video.mp4" } ?: "video.mp4"
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val n = c.getString(idx).orEmpty().trim()
                        if (n.isNotBlank()) displayName = n
                    }
                }
            }
            val ext = displayName.substringAfterLast('.', "mp4").lowercase(Locale.US).ifBlank { "mp4" }
            val mime = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/$ext"

            val dir = videosDir(context)
            val vidId = "vid_${UUID.randomUUID().toString().take(8)}"
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            val destFile = File(dir, "${vidId}_$safeName")

            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output) }
            } ?: error("Could not read selected video.")

            if (workspaceDir != null) {
                runCatching {
                    val wsVideos = File(workspaceDir, "videos")
                    DocumentExtractor.ensureNomedia(wsVideos)
                    destFile.copyTo(File(wsVideos, destFile.name), overwrite = true)
                }
            }

            val retriever = MediaMetadataRetriever()
            var durationMs = 0L
            var width = 0
            var height = 0
            var overviewFrames = emptyList<Bitmap>()
            try {
                retriever.setDataSource(destFile.absolutePath)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val durSec = (durationMs / 1000.0).coerceAtLeast(1.0)
                overviewFrames = extractFramesWithRetriever(retriever, startSec = 0.0, endSec = durSec, count = 4, maxDim = 960)
            } finally {
                runCatching { retriever.release() }
            }

            AttachedVideo(
                id = vidId,
                fileName = displayName,
                localPath = destFile.absolutePath,
                mimeType = mime,
                durationMs = durationMs,
                width = width,
                height = height,
                fileSizeBytes = destFile.length(),
                thumbnail = overviewFrames.firstOrNull(),
                overviewFrames = overviewFrames,
            )
        }
    }

    suspend fun extractFramesInRange(
        videoPath: String,
        startSec: Double,
        endSec: Double,
        count: Int = 6,
        maxDim: Int = 1024,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val file = File(videoPath)
        if (!file.exists()) return@withContext emptyList()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val durSec = (durMs / 1000.0).coerceAtLeast(0.5)
            val clampedStart = startSec.coerceIn(0.0, durSec)
            val clampedEnd = (if (endSec <= clampedStart) durSec else endSec).coerceIn(clampedStart + 0.1, durSec)
            extractFramesWithRetriever(retriever, clampedStart, clampedEnd, count.coerceIn(1, 10), maxDim)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractFramesWithRetriever(
        retriever: MediaMetadataRetriever,
        startSec: Double,
        endSec: Double,
        count: Int,
        maxDim: Int,
    ): List<Bitmap> {
        val frames = ArrayList<Bitmap>(count)
        val span = (endSec - startSec).coerceAtLeast(0.2)
        val safeCount = count.coerceIn(1, 10)
        for (i in 0 until safeCount) {
            val frac = if (safeCount == 1) 0.5 else i.toDouble() / (safeCount - 1).toDouble()
            val timeUs = ((startSec + span * frac) * 1_000_000.0).toLong().coerceAtLeast(0L)
            val rawBmp = runCatching {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            }.getOrNull()
            if (rawBmp != null) {
                val scaled = scaleBitmap(rawBmp, maxDim)
                if (scaled !== rawBmp) rawBmp.recycle()
                frames.add(scaled)
            }
        }
        return frames
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxDim || longest <= 0) return src
        val ratio = maxDim.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    fun readNativeVideoBase64IfSmall(videoPath: String): Pair<String, String>? {
        val f = File(videoPath)
        if (!f.exists() || !f.isFile || f.length() <= 0L || f.length() > MAX_NATIVE_VIDEO_BYTES) return null
        val bytes = runCatching { f.readBytes() }.getOrNull() ?: return null
        val ext = f.extension.lowercase(Locale.US).ifBlank { "mp4" }
        val mime = when (ext) {
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            else -> "video/mp4"
        }
        return mime to Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    /**
     * Decodes up to 90 seconds of the video's audio track via MediaExtractor + MediaCodec
     * into 16kHz mono 16-bit PCM WAV bytes ready for Whisper/STT transcription.
     */
    suspend fun extractAudioWav16k(videoPath: String, maxDurationSec: Int = 90): ByteArray? = withContext(Dispatchers.IO) {
        val file = File(videoPath)
        if (!file.exists()) return@withContext null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrack < 0 || trackFormat == null) return@withContext null
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext null
            extractor.selectTrack(audioTrack)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            val srcSampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            val srcChannels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            val info = MediaCodec.BufferInfo()
            val pcmMono = ByteArrayOutputStream(64 * 1024)
            var inputDone = false
            var outputDone = false
            val maxUs = maxDurationSec.toLong() * 1_000_000L

            var decodedSampleRate = srcSampleRate
            var decodedChannels = srcChannels

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val sampleTime = extractor.sampleTime
                            if (sampleSize < 0 || sampleTime > maxUs) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            decodedSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            decodedChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val shorts = ShortArray(shortBuf.remaining())
                            shortBuf.get(shorts)
                            // Downmix stereo -> mono if needed
                            if (decodedChannels == 2) {
                                val monoCount = shorts.size / 2
                                val b = ByteArray(monoCount * 2)
                                for (i in 0 until monoCount) {
                                    val avg = ((shorts[i * 2].toInt() + shorts[i * 2 + 1].toInt()) / 2).toShort()
                                    b[i * 2] = (avg.toInt() and 0xFF).toByte()
                                    b[i * 2 + 1] = ((avg.toInt() shr 8) and 0xFF).toByte()
                                }
                                pcmMono.write(b)
                            } else {
                                val b = ByteArray(shorts.size * 2)
                                for (i in shorts.indices) {
                                    val v = shorts[i].toInt()
                                    b[i * 2] = (v and 0xFF).toByte()
                                    b[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                                }
                                pcmMono.write(b)
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            val rawMonoBytes = pcmMono.toByteArray()
            if (rawMonoBytes.size < 2048) return@withContext null
            val targetPcm = if (decodedSampleRate == 16000) {
                rawMonoBytes
            } else {
                resamplePcm16(rawMonoBytes, decodedSampleRate, 16000)
            }
            wrapWav(targetPcm, 16000)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun resamplePcm16(srcBytes: ByteArray, srcRate: Int, dstRate: Int): ByteArray {
        val srcSamples = srcBytes.size / 2
        if (srcSamples <= 1) return srcBytes
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val dstSamples = (srcSamples / ratio).toInt().coerceAtLeast(1)
        val out = ByteArray(dstSamples * 2)
        val inBuf = ByteBuffer.wrap(srcBytes).order(ByteOrder.LITTLE_ENDIAN)
        val src = ShortArray(srcSamples)
        inBuf.asShortBuffer().get(src)
        for (i in 0 until dstSamples) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcSamples - 1)
            val idx1 = (idx0 + 1).coerceIn(0, srcSamples - 1)
            val frac = pos - idx0
            val valFloat = src[idx0] * (1.0 - frac) + src[idx1] * frac
            val s = valFloat.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun wrapWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2
        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte(); header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte(); header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
        header[20] = 1; header[21] = 0 // PCM
        header[22] = 1; header[23] = 0 // Mono
        header[24] = (sampleRate and 0xff).toByte(); header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte(); header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte(); header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte(); header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = 2; header[33] = 0
        header[34] = 16; header[35] = 0
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        header[40] = (pcm.size and 0xff).toByte(); header[41] = ((pcm.size shr 8) and 0xff).toByte()
        header[42] = ((pcm.size shr 16) and 0xff).toByte(); header[43] = ((pcm.size shr 24) and 0xff).toByte()
        return header + pcm
    }
}
