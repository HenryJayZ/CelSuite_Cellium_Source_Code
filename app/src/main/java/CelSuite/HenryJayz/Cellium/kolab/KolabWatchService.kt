package CelSuite.HenryJayz.Cellium.kolab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import CelSuite.HenryJayz.Cellium.MainActivity
import CelSuite.HenryJayz.Cellium.R
import CelSuite.HenryJayz.Cellium.core.CelliumNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Meter-friendly Kolab watcher.
 *
 * The Kaggle box prints one tiny KOLAB_OPENCODE_ALERT line only when OpenCode
 * starts waiting for input, finishes, or stops. This foreground service keeps
 * one long-lived Kaggle log stream open (30s alive lines + reconnects only when
 * idle) and vibrates the phone when a new alert arrives. No PC and no polling
 * loop over the tunnel are needed.
 */
class KolabWatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchJob: Job? = null
    private var slug: String = ""
    private var versionHint: String = ""
    private var lastAlertTs: Long = 0L

    private val watchPrefs by lazy {
        applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lastAlertTs = watchPrefs.getLong(KEY_LAST_TS, 0L)
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val store = KolabStore(applicationContext)
        val settings = store.loadSettings()
        if (!settings.watchNotify || store.loadSecrets().refreshToken.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val extraSlug = intent?.getStringExtra(EXTRA_SLUG).orEmpty().trim()
        if (extraSlug.isNotBlank()) slug = extraSlug
        if (slug.isBlank()) slug = settings.notebookSlug
        if (intent != null && intent.hasExtra(EXTRA_VERSION)) {
            versionHint = intent.getStringExtra(EXTRA_VERSION).orEmpty().trim()
        }

        startForegroundCompat(buildWatcherNotification())
        if (watchJob == null || watchJob?.isActive != true) {
            watchJob = scope.launch { watchLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        watchJob?.cancel()
        scope.cancel()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_WATCH) == null) {
            val channel = NotificationChannel(
                CHANNEL_WATCH,
                "Kolab OpenCode watcher",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Quiet status while Kolab watches for OpenCode completion or questions."
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(CHANNEL_ALERTS) == null) {
            val alerts = NotificationChannel(
                CHANNEL_ALERTS,
                "Kolab OpenCode alerts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Vibrates when OpenCode finishes, asks a question or needs permission."
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 180L, 100L, 240L)
                setSound(null, null)
                enableLights(true)
            }
            manager.createNotificationChannel(alerts)
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                    startForeground(
                        NOTIF_FGS,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    startForeground(
                        NOTIF_FGS,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                    )
                }
                else -> startForeground(NOTIF_FGS, notification)
            }
        } catch (_: Exception) {
            runCatching { startForeground(NOTIF_FGS, notification) }
        }
    }

    private fun buildWatcherNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_KOLAB_TAB, true)
        }
        val pending = PendingIntent.getActivity(
            this,
            NOTIF_FGS,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val label = slug.substringAfterLast('/').ifBlank { "OpenCode" }
        return NotificationCompat.Builder(this, CHANNEL_WATCH)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Kolab is watching OpenCode")
            .setContentText("$label · will vibrate when done or needing input")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(pending)
            .build()
    }

    private suspend fun watchLoop() {
        val store = KolabStore(applicationContext)
        val client = KolabKaggleClient()
        var accessToken = ""
        var lastKeepAlive = 0L
        var backoffMs = 4_000L
        var bridgeWaitDeadline = 0L
        try {
            while (currentCoroutineContext().isActive) {
                val secrets = store.loadSecrets()
                val settings = store.loadSettings()
                if (!settings.watchNotify || secrets.refreshToken.isBlank()) break
                if (settings.bridgeUrl.isBlank()) {
                    if (bridgeWaitDeadline == 0L) {
                        bridgeWaitDeadline = SystemClock.elapsedRealtime() + 45L * 60L * 1000L
                    }
                    if (SystemClock.elapsedRealtime() > bridgeWaitDeadline) break
                    delay(2_000)
                    continue
                }
                if (slug.isBlank()) slug = settings.notebookSlug
                try {
                    if (accessToken.isBlank()) {
                        accessToken = withContext(Dispatchers.IO) {
                            client.mintAccessToken(secrets.refreshToken)
                        }
                    }
                    var version = versionHint
                    if (version.isBlank()) {
                        val kernel = withContext(Dispatchers.IO) {
                            client.kernel(accessToken, settings.notebookSlug)
                        }
                        version = if (kernel.version > 0) "v${kernel.version}" else ""
                        versionHint = version
                    }
                    backoffMs = 4_000L
                    // Phone-side keepalive: while this foreground service is up,
                    // touch the Kaggle kernel session every 5 minutes so shutting
                    // the PC does not immediately idle-stop the box.
                    val nowAlive = SystemClock.elapsedRealtime()
                    if (nowAlive - lastKeepAlive >= 5L * 60L * 1000L) {
                        lastKeepAlive = nowAlive
                        val session = runCatching {
                            withContext(Dispatchers.IO) {
                                client.session(accessToken, settings.notebookSlug, version)
                            }
                        }.getOrNull()
                        if (session != null && session.status in ENDED_STATES) {
                            showAlert(
                                kind = "stopped",
                                sessionTitle = "OpenCode",
                                detail = "The Kaggle box session ended.",
                                outcome = "ended",
                            )
                            break
                        }
                    }
                    val started = SystemClock.elapsedRealtime()
                    client.streamLogs(
                        token = accessToken,
                        slug = settings.notebookSlug,
                        version = version,
                        idleSeconds = 300,
                    ) { line ->
                        handleLogLine(line)
                        false
                    }
                    val elapsed = SystemClock.elapsedRealtime() - started
                    if (elapsed < 15_000L) {
                        val session = runCatching {
                            withContext(Dispatchers.IO) {
                                client.session(accessToken, settings.notebookSlug, version)
                            }
                        }.getOrNull()
                        if (session != null && session.status in ENDED_STATES) {
                            showAlert(
                                kind = "stopped",
                                sessionTitle = "OpenCode",
                                detail = "The Kaggle box session ended.",
                                outcome = "ended",
                            )
                            break
                        }
                        delay(4_000)
                    } else {
                        delay(1_200)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val message = error.message.orEmpty()
                    if (
                        message.contains("401") ||
                        message.contains("403") ||
                        message.contains("Unauthorized", ignoreCase = true) ||
                        message.contains("Forbidden", ignoreCase = true)
                    ) {
                        accessToken = ""
                    }
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2L).coerceAtMost(30_000L)
                }
            }
        } finally {
            stopSelf()
        }
    }

    private fun handleLogLine(line: String) {
        val marker = "KOLAB_OPENCODE_ALERT "
        val start = line.indexOf(marker)
        if (start < 0) return
        val raw = line.substring(start + marker.length).trim()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val ts = obj.optLong("ts", 0L)
        if (ts <= 0L || ts <= lastAlertTs) return
        lastAlertTs = ts
        watchPrefs.edit().putLong(KEY_LAST_TS, ts).apply()
        showAlert(
            kind = obj.optString("kind"),
            sessionTitle = obj.optString("title"),
            detail = obj.optString("detail"),
            outcome = obj.optString("outcome"),
        )
    }

    private fun showAlert(kind: String, sessionTitle: String, detail: String, outcome: String) {
        val cleanTitle = sessionTitle.trim().ifBlank { "OpenCode" }
        val cleanDetail = detail.trim()
        val signature = alertSignature(kind, cleanDetail)
        val title: String
        val text: String
        val pattern: LongArray
        when (kind) {
            "done" -> {
                title = "OpenCode finished"
                text = cleanDetail.ifBlank { "The task on $cleanTitle completed." }
                pattern = longArrayOf(0L, 140L, 90L, 140L)
            }
            "question" -> {
                title = "OpenCode needs your input"
                text = cleanDetail.ifBlank { "$cleanTitle asked a question." }
                pattern = longArrayOf(0L, 180L, 80L, 180L, 80L, 260L)
            }
            "permission" -> {
                title = "OpenCode needs permission"
                text = cleanDetail.ifBlank { "$cleanTitle is waiting for tool approval." }
                pattern = longArrayOf(0L, 220L, 100L, 220L)
            }
            "error" -> {
                title = "OpenCode stopped with an error"
                text = cleanDetail.ifBlank { "$cleanTitle failed on the Kaggle box." }
                pattern = longArrayOf(0L, 300L, 120L, 300L)
            }
            "stopped" -> {
                title = "OpenCode stopped"
                text = cleanDetail.ifBlank { "$cleanTitle was interrupted." }
                pattern = longArrayOf(0L, 160L, 80L, 160L)
            }
            else -> {
                title = "OpenCode update"
                text = cleanDetail.ifBlank { "Kolab has a new task update." }
                pattern = longArrayOf(0L, 150L, 80L, 150L)
            }
        }
        val store = KolabStore(this)
        store.recordSensorAlert(signature, "$title · ${text.take(90)}")
        if (store.loadMutedAlertKeys().contains(signature)) return
        vibrate(pattern)
        if (!CelliumNotificationManager.hasNotificationPermission(this)) return
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_KOLAB_TAB, true)
        }
        val pending = PendingIntent.getActivity(
            this,
            NOTIF_ALERT,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVibrate(pattern)
            .setContentIntent(pending)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(NOTIF_ALERT, notification)
        } catch (_: Exception) {
            // Permission can be revoked while the service is running.
        }
    }

    private fun vibrate(pattern: LongArray) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        runCatching {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }

    companion object {
        const val EXTRA_SLUG = "slug"
        const val EXTRA_VERSION = "version"
        private const val CHANNEL_WATCH = "kolab_watch_status"
        private const val CHANNEL_ALERTS = "kolab_opencode_alerts"
        private const val NOTIF_FGS = 7901
        private const val NOTIF_ALERT = 7902
        private const val PREFS = "cellium_kolab_watch"
        private const val KEY_LAST_TS = "last_alert_ts"
        private val ENDED_STATES = setOf("ERROR", "COMPLETE", "CANCEL_ACKNOWLEDGED", "CANCELLED")

        /** Stable notification signature: per-kind bell + normalized unique error sensor. */
        fun alertSignature(kind: String, detail: String): String {
            val cleanKind = kind.trim().lowercase().ifBlank { "update" }
            if (cleanKind != "error") return cleanKind
            val low = detail.lowercase()
            return when {
                low.contains("rate") || low.contains("limit") || low.contains("quota") -> "error:rate-limit"
                low.contains("overload") || low.contains("provider") -> "error:provider-error"
                low.contains("timeout") || low.contains("timed out") -> "error:timeout"
                low.contains("auth") || low.contains("401") || low.contains("api key") || low.contains("key") -> "error:auth"
                low.contains("connect") || low.contains("network") || low.contains("tunnel") -> "error:network"
                else -> {
                    val words = low.replace(Regex("[^a-z0-9]+"), " ").trim()
                        .split(" ").filter { it.isNotBlank() }.take(4).joinToString("-")
                    if (words.isBlank()) "error:generic" else "error:$words"
                }
            }
        }

        fun defaultSensorLabels(): Map<String, String> = linkedMapOf(
            "done" to "OpenCode finished",
            "question" to "OpenCode asked a question",
            "permission" to "OpenCode needs permission",
            "stopped" to "OpenCode stopped",
            "error:rate-limit" to "Provider rate limit / quota",
            "error:provider-error" to "Provider error / overload",
            "error:timeout" to "Request timeout",
            "error:auth" to "Authentication / API key",
            "error:network" to "Network / tunnel error",
            "error:generic" to "Other OpenCode error",
        )
    }
}
