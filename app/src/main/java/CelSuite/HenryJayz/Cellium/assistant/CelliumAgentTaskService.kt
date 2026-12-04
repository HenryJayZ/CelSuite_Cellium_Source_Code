package CelSuite.HenryJayz.Cellium.assistant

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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import CelSuite.HenryJayz.Cellium.MainActivity
import CelSuite.HenryJayz.Cellium.R
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class AgentTaskStep(
    val label: String,
    val done: Boolean = false,
    val active: Boolean = false,
)

data class AgentPlanBlock(
    val title: String,
    val steps: List<AgentTaskStep>,
)

data class AgentBackgroundTask(
    val id: String,
    val sessionId: String,
    val title: String,
    val status: String = "running", // "running", "waiting_user", "done", "failed"
    val startedAtMs: Long = System.currentTimeMillis(),
    val finishedAtMs: Long? = null,
    val currentAction: String = "Planning steps...",
    val steps: List<AgentTaskStep> = emptyList(),
    val logs: List<String> = emptyList(),
) {
    val elapsedSec: Long
        get() = (((finishedAtMs ?: System.currentTimeMillis()) - startedAtMs).coerceAtLeast(0L)) / 1000L
}

object AgentPlanParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val PLAN_REGEX = Regex(
        """(?:```[a-zA-Z]*\s*)?\[AGENT_PLAN]\s*([\s\S]*?)\s*\[/AGENT_PLAN](?:\s*```)?""",
        RegexOption.IGNORE_CASE,
    )

    fun extract(raw: String): Pair<AgentPlanBlock?, String> {
        val match = PLAN_REGEX.find(raw) ?: return null to raw
        val payload = match.groupValues[1].trim()
        val cleaned = raw.replace(PLAN_REGEX, "").trim()
        val parsed = runCatching {
            val obj = json.parseToJsonElement(payload).jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Agent Task" }
            val stepsArr = obj["steps"]?.jsonArray.orEmpty()
            var assignedActive = false
            val steps = stepsArr.mapNotNull { el ->
                val sObj = el as? JsonObject ?: return@mapNotNull null
                val label = sObj["label"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (label.isBlank()) return@mapNotNull null
                val done = sObj["done"]?.jsonPrimitive?.booleanOrNull == true
                val active = if (!done && !assignedActive) {
                    assignedActive = true
                    true
                } else false
                AgentTaskStep(label = label, done = done, active = active)
            }
            if (steps.isNotEmpty()) AgentPlanBlock(title = title, steps = steps) else null
        }.getOrNull()
        return parsed to cleaned
    }
}

/**
 * Antigravity-style background foreground service so long-running autonomous Agent Mode chains
 * continue reliably even when the user switches apps or turns off the screen.
 */
class CelliumAgentTaskService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action.orEmpty()
        if (action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Cel Agent working..." }
        val detail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty().ifBlank { "Running autonomous tasks in background" }
        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val notification = buildNotification(title, detail, sessionId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Cel Agent Background Tasks",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Keeps long-running autonomous Cel Agent tasks alive in the background."
                    setShowBadge(false)
                }
                mgr.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(title: String, detail: String, sessionId: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (sessionId.isNotBlank()) putExtra(MainActivity.EXTRA_OPEN_SESSION_ID, sessionId)
            putExtra(MainActivity.EXTRA_OPEN_CHAT_TAB, true)
        }
        val pi = PendingIntent.getActivity(
            this,
            9041,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "cellium_agent_tasks"
        private const val NOTIF_ID = 9041
        private const val ACTION_UPDATE = "CelSuite.HenryJayz.Cellium.AGENT_TASK_UPDATE"
        private const val ACTION_STOP = "CelSuite.HenryJayz.Cellium.AGENT_TASK_STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_DETAIL = "detail"
        private const val EXTRA_SESSION_ID = "session_id"

        private val _tasks = MutableStateFlow<List<AgentBackgroundTask>>(emptyList())
        val tasks: StateFlow<List<AgentBackgroundTask>> = _tasks.asStateFlow()

        fun startOrUpdateTask(
            context: Context,
            taskId: String,
            sessionId: String,
            title: String,
            currentAction: String,
            steps: List<AgentTaskStep>? = null,
            appendLog: String? = null,
            status: String = "running",
        ) {
            val current = _tasks.value.toMutableList()
            val idx = current.indexOfFirst { it.id == taskId }
            val existing = if (idx >= 0) current[idx] else null
            val updatedLogs = buildList {
                if (existing != null) addAll(existing.logs)
                if (!appendLog.isNullOrBlank()) add(appendLog.take(400))
            }.takeLast(40)
            val updated = AgentBackgroundTask(
                id = taskId,
                sessionId = sessionId,
                title = title.ifBlank { existing?.title ?: "Agent Task" },
                status = status,
                startedAtMs = existing?.startedAtMs ?: System.currentTimeMillis(),
                finishedAtMs = if (status == "done" || status == "failed") System.currentTimeMillis() else null,
                currentAction = currentAction,
                steps = steps ?: existing?.steps.orEmpty(),
                logs = updatedLogs,
            )
            if (idx >= 0) current[idx] = updated else current.add(0, updated)
            _tasks.value = current.take(12)

            val runningCount = _tasks.value.count { it.status == "running" }
            if (runningCount > 0) {
                val intent = Intent(context.applicationContext, CelliumAgentTaskService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_TITLE, if (runningCount == 1) updated.title else "$runningCount Cel Agent tasks running")
                    putExtra(EXTRA_DETAIL, currentAction)
                    putExtra(EXTRA_SESSION_ID, sessionId)
                }
                runCatching { ContextCompat.startForegroundService(context.applicationContext, intent) }
                    .onFailure { DevLogBuffer.add("WARN", "AgentService", "Foreground start deferred: ${it.localizedMessage}") }
            } else {
                stopServiceIfIdle(context)
            }
        }

        fun finishTask(context: Context, taskId: String, status: String = "done", finalNote: String = "Completed") {
            val current = _tasks.value.toMutableList()
            val idx = current.indexOfFirst { it.id == taskId }
            if (idx >= 0) {
                val ex = current[idx]
                val completedSteps = if (status == "done") {
                    ex.steps.map { it.copy(done = true, active = false) }
                } else {
                    ex.steps.map { it.copy(active = false) }
                }
                current[idx] = ex.copy(
                    status = status,
                    finishedAtMs = System.currentTimeMillis(),
                    currentAction = finalNote,
                    steps = completedSteps,
                )
                _tasks.value = current
            }
            if (_tasks.value.none { it.status == "running" }) {
                stopServiceIfIdle(context)
            }
        }

        fun clearCompletedTasks() {
            _tasks.value = _tasks.value.filter { it.status == "running" }
        }

        private fun stopServiceIfIdle(context: Context) {
            val intent = Intent(context.applicationContext, CelliumAgentTaskService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.applicationContext.startService(intent) }
        }
    }
}
