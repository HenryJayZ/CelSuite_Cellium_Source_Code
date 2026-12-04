package CelSuite.HenryJayz.Cellium.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import CelSuite.HenryJayz.Cellium.MainActivity
import CelSuite.HenryJayz.Cellium.R
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "WakeWordService"
private const val LEGACY_CHANNEL_ID = "cellium_wake_word"
private const val CHANNEL_ID = "cellium_wake_word_silent_v2"
private const val NOTIF_ID = 4108
private const val SAMPLE_RATE = 16000
private const val CHUNK_SAMPLES = 1280 // 80ms @ 16kHz

/**
 * Shared low-CPU openWakeWord ("Okay Cel") audio runner.
 * Hosted natively inside CelliumVoiceInteractionService with ZERO notification when Cellium is
 * the Default Digital Assistant (matching Google Gemini), or hosted by WakeWordService as a
 * minimal silent fallback when Cellium is not set as Default Assistant.
 */
internal class WakeWordLoopController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val onWakeDetected: () -> Unit,
    private val onFatalStopped: () -> Unit = {},
) {
    private var listenJob: Job? = null
    private var prefsJob: Job? = null
    private var engine: WakeWordEngine? = null

    @Volatile private var isScreenOn = true
    @Volatile private var sensitivityThreshold = 0.25f
    @Volatile private var screenOnOnly = true
    @Volatile private var customModelPath = ""
    @Volatile private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> isScreenOn = false
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> isScreenOn = true
            }
        }
    }

    fun start() {
        if (listenJob?.isActive == true) return
        val pm = appContext.getSystemService(PowerManager::class.java)
        isScreenOn = pm?.isInteractive ?: true
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appContext.registerReceiver(screenReceiver, filter)
                }
                receiverRegistered = true
            }
        }
        observePrefsLive()
        startListeningLoop()
    }

    fun stop() {
        prefsJob?.cancel()
        prefsJob = null
        listenJob?.cancel()
        listenJob = null
        runCatching { engine?.close() }
        engine = null
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        WakeWordService.publishState(running = false, micActive = false, score = 0f)
    }

    private fun observePrefsLive() {
        if (prefsJob?.isActive == true) return
        val store = PreferencesStore(appContext)
        prefsJob = scope.launch {
            store.preferencesFlow.collectLatest { p ->
                sensitivityThreshold = p.wakeWordSensitivity.coerceIn(0.05f, 0.90f)
                screenOnOnly = p.wakeWordScreenOnOnly
                customModelPath = p.wakeWordCustomPath
            }
        }
    }

    private val audioSources = intArrayOf(
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
        MediaRecorder.AudioSource.MIC,
        MediaRecorder.AudioSource.UNPROCESSED,
    )
    private var audioSourceIndex = 0

    private fun openAudioRecorder(minBuf: Int): AudioRecord? {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        fun trySource(source: Int): AudioRecord? = try {
            val r = AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf,
            )
            if (r.state == AudioRecord.STATE_INITIALIZED) r else {
                r.release()
                null
            }
        } catch (_: Throwable) {
            null
        }
        for (offset in audioSources.indices) {
            val idx = (audioSourceIndex + offset) % audioSources.size
            val opened = trySource(audioSources[idx])
            if (opened != null) {
                audioSourceIndex = idx
                return opened
            }
        }
        return null
    }

    private fun startListeningLoop() {
        listenJob?.cancel()
        listenJob = scope.launch {
            WakeWordService.publishState(running = true, micActive = false, score = 0f)
            val initialPrefs = PreferencesStore(appContext).preferencesFlow.first()
            sensitivityThreshold = initialPrefs.wakeWordSensitivity.coerceIn(0.05f, 0.90f)
            screenOnOnly = initialPrefs.wakeWordScreenOnOnly
            customModelPath = initialPrefs.wakeWordCustomPath

            val wakeEngine = WakeWordEngine(appContext, customModelPath)
            engine = wakeEngine
            if (!wakeEngine.initialize()) {
                DevLogBuffer.add("ERROR", "WakeWord", "Could not initialize openWakeWord TFLite models.")
                WakeWordService.publishState(running = false, micActive = false, score = 0f)
                onFatalStopped()
                return@launch
            }

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(CHUNK_SAMPLES * 4)

            val pcm = ShortArray(CHUNK_SAMPLES)
            var recorder: AudioRecord? = null
            var lastTriggerMs = 0L
            var lastPeakLogMs = 0L
            var lastDiagLogMs = 0L
            var consecutiveZeroChunks = 0

            fun releaseRecorder() {
                recorder?.let { r ->
                    runCatching { r.stop() }
                    runCatching { r.release() }
                }
                recorder = null
                WakeWordService.publishState(running = true, micActive = false, score = 0f)
            }

            try {
                DevLogBuffer.add("INFO", "WakeWord", "Listening for 'Okay Cel' (threshold=${"%.2f".format(sensitivityThreshold)})")
                while (isActive) {
                    // Self-healing watchdog: if externally paused without an active mic holder for > 4s, auto-resume!
                    if (WakeWordService.isExternallyPaused && WakeWordService.shouldAutoRecoverPause()) {
                        DevLogBuffer.add("INFO", "WakeWord", "Auto-recovered stale wake-word pause state.")
                        WakeWordService.setPaused(appContext, false)
                    }
                    val shouldHoldMic = !WakeWordService.isExternallyPaused && (!screenOnOnly || isScreenOn)
                    if (!shouldHoldMic) {
                        if (recorder != null) {
                            releaseRecorder()
                            wakeEngine.resetState()
                        }
                        consecutiveZeroChunks = 0
                        delay(300L)
                        continue
                    }

                    if (recorder == null) {
                        val opened = openAudioRecorder(minBuf)
                        if (opened == null) {
                            delay(600L)
                            continue
                        }
                        runCatching { opened.startRecording() }
                            .onFailure {
                                runCatching { opened.release() }
                                delay(600L)
                                continue
                            }
                        recorder = opened
                        consecutiveZeroChunks = 0
                        WakeWordService.publishState(running = true, micActive = true, score = 0f)
                        wakeEngine.resetState()
                    }

                    val activeRec = recorder ?: continue
                    var offset = 0
                    while (offset < CHUNK_SAMPLES && isActive) {
                        if (WakeWordService.isExternallyPaused || (screenOnOnly && !isScreenOn)) break
                        val read = activeRec.read(pcm, offset, CHUNK_SAMPLES - offset)
                        if (read <= 0) break
                        offset += read
                    }
                    if (offset < CHUNK_SAMPLES) {
                        delay(30L)
                        continue
                    }

                    // Measure live PCM energy to detect Android silent-zero mic gating & apply mild AGC for quiet mics
                    var maxAbs = 0
                    var sumSq = 0.0
                    for (i in 0 until CHUNK_SAMPLES) {
                        val v = pcm[i].toInt()
                        val av = if (v < 0) -v else v
                        if (av > maxAbs) maxAbs = av
                        sumSq += v.toDouble() * v.toDouble()
                    }
                    val chunkRms = kotlin.math.sqrt(sumSq / CHUNK_SAMPLES.toDouble()).toFloat()

                    if (maxAbs == 0) {
                        consecutiveZeroChunks++
                        if (consecutiveZeroChunks >= 15) {
                            consecutiveZeroChunks = 0
                            audioSourceIndex = (audioSourceIndex + 1) % audioSources.size
                            DevLogBuffer.add(
                                "WARN",
                                "WakeWord",
                                "Mic returned silent zero-PCM; switching AudioSource index to $audioSourceIndex.",
                            )
                            releaseRecorder()
                            delay(250L)
                            continue
                        }
                    } else {
                        consecutiveZeroChunks = 0
                        // Gentle AGC gain boost for very quiet / far-field voices without clipping loud audio
                        if (chunkRms in 18f..220f && maxAbs < 6000) {
                            val gain = (320f / chunkRms).coerceIn(1.0f, 3.0f)
                            if (gain > 1.15f) {
                                for (i in 0 until CHUNK_SAMPLES) {
                                    val boosted = (pcm[i].toFloat() * gain).toInt().coerceIn(-32767, 32767)
                                    pcm[i] = boosted.toShort()
                                }
                            }
                        }
                    }

                    val score = wakeEngine.processChunk(pcm)
                    WakeWordService.publishScore(score)
                    val threshold = sensitivityThreshold
                    val now = System.currentTimeMillis()
                    if (now - lastDiagLogMs > 25_000L) {
                        lastDiagLogMs = now
                        DevLogBuffer.add(
                            "INFO",
                            "WakeWord",
                            "Alive: rms=${chunkRms.toInt()} maxAbs=$maxAbs score=${"%.3f".format(score)} thr=${"%.2f".format(threshold)}",
                        )
                    }
                    if (score >= 0.08f && now - lastPeakLogMs > 1500L) {
                        lastPeakLogMs = now
                        DevLogBuffer.add("INFO", "WakeWord", "Score=${"%.2f".format(score)} (rms=${chunkRms.toInt()}, thr=${"%.2f".format(threshold)})")
                    }
                    if (score >= threshold && now - lastTriggerMs > 2400L) {
                        lastTriggerMs = now
                        wakeEngine.resetState()
                        DevLogBuffer.add("INFO", "WakeWord", "Detected 'Okay Cel' (score=${"%.2f".format(score)})")
                        releaseRecorder()
                        WakeWordService.setPaused(appContext, true)
                        onWakeDetected()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "WakeWord loop error", e)
            } finally {
                releaseRecorder()
                runCatching { wakeEngine.close() }
                if (engine === wakeEngine) engine = null
                WakeWordService.publishState(running = false, micActive = false, score = 0f)
            }
        }
    }
}

/**
 * Foreground openWakeWord ("Okay Cel") microphone service.
 * On Android 11-16, non-system apps MUST hold a foregroundServiceType="microphone" service
 * to receive live non-zero AudioRecord PCM in the background (otherwise Android silently feeds
 * all-zero PCM frames). Uses an IMPORTANCE_MIN silent deferred channel to keep UI unobtrusive.
 */
class WakeWordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var controller: WakeWordLoopController? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            DevLogBuffer.add("WARN", "WakeWord", "RECORD_AUDIO permission not granted; stopping WakeWordService.")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startForegroundCompat()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val runner = controller ?: WakeWordLoopController(
            appContext = applicationContext,
            scope = serviceScope,
            onWakeDetected = {
                if (!CelliumVoiceInteractionService.requestShowSession(fromEarpiece = false)) {
                    FloatingCelOverlayService.start(applicationContext, autoListen = true)
                }
            },
            onFatalStopped = { stopSelf() },
        ).also { controller = it }
        runner.start()
        return START_STICKY
    }

    private fun startForegroundCompat(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Voice Standby", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Silent standby for 'Okay Cel' hands-free wake word"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_cellium_brand)
            .setContentTitle("Cel Voice Standby")
            .setContentText("Listening silently for 'Okay Cel'")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOngoing(Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            .setSilent(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            true
        }.onFailure { err ->
            DevLogBuffer.add("WARN", "WakeWord", "Foreground start blocked: ${err.localizedMessage}")
        }.getOrDefault(false)
    }

    override fun onDestroy() {
        controller?.stop()
        controller = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "CelSuite.HenryJayz.Cellium.WAKE_STOP"

        @Volatile
        internal var isExternallyPaused: Boolean = false
            private set

        @Volatile
        private var pausedAtMs: Long = 0L

        @Volatile
        private var activeMicHolders: Int = 0

        fun markMicHolderActive(active: Boolean) {
            if (active) {
                activeMicHolders = (activeMicHolders + 1).coerceAtMost(8)
                isExternallyPaused = true
                pausedAtMs = System.currentTimeMillis()
            } else {
                activeMicHolders = (activeMicHolders - 1).coerceAtLeast(0)
                if (activeMicHolders == 0) {
                    isExternallyPaused = false
                    pausedAtMs = 0L
                }
            }
        }

        internal fun shouldAutoRecoverPause(): Boolean {
            if (!isExternallyPaused) return false
            if (activeMicHolders > 0) return false
            val elapsed = System.currentTimeMillis() - pausedAtMs
            return pausedAtMs > 0L && elapsed > 4_000L
        }

        private val _liveScore = MutableStateFlow(0f)
        val liveScore: StateFlow<Float> = _liveScore.asStateFlow()

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _micActive = MutableStateFlow(false)
        val micActive: StateFlow<Boolean> = _micActive.asStateFlow()

        internal fun publishState(running: Boolean, micActive: Boolean, score: Float) {
            _isRunning.value = running
            _micActive.value = micActive
            _liveScore.value = score
        }

        internal fun publishScore(score: Float) {
            _liveScore.value = score
        }

        fun start(context: Context) {
            isExternallyPaused = false
            pausedAtMs = 0L
            activeMicHolders = 0
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return
            }
            CelliumVoiceInteractionService.stopNativeWakeWord()
            runCatching {
                val intent = Intent(context, WakeWordService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                DevLogBuffer.add("WARN", "WakeWord", "Could not start WakeWordService: ${err.localizedMessage}")
            }
        }

        fun stop(context: Context) {
            isExternallyPaused = false
            pausedAtMs = 0L
            activeMicHolders = 0
            CelliumVoiceInteractionService.stopNativeWakeWord()
            runCatching { context.stopService(Intent(context, WakeWordService::class.java)) }
        }

        /**
         * Instant zero-IPC pause/resume shared across assistant components.
         * Never calls startService() in the background.
         */
        fun setPaused(@Suppress("UNUSED_PARAMETER") context: Context, paused: Boolean) {
            isExternallyPaused = paused
            if (paused) {
                pausedAtMs = System.currentTimeMillis()
            } else {
                pausedAtMs = 0L
                activeMicHolders = 0
            }
        }
    }
}
