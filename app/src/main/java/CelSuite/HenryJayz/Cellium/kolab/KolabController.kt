package CelSuite.HenryJayz.Cellium.kolab

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import CelSuite.HenryJayz.Cellium.core.SecureKaggleStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64

data class KolabUiState(
    val configured: Boolean = false,
    val username: String = "",
    val busy: Boolean = false,
    val stage: String = "",
    val error: String = "",
    val logs: List<String> = emptyList(),
    val quota: String = "",
    val kernelStatus: String = "",
    val kernelVersion: String = "",
    val notebookSlug: String = "",
    val accelerator: String = "NvidiaTeslaT4",
    val hours: Int = 9,
    val tunnel: String = "cloudflare",
    val bridgeUrl: String = "",
    val bridgeUser: String = "",
    val sessionId: Long = 0L,
    val providersReady: Boolean = false,
    val terminalOpen: Boolean = false,
    val watchNotify: Boolean = true,
    val sensorAlerts: Map<String, String> = emptyMap(),
    val mutedAlertKeys: Set<String> = emptySet(),
    val tailscaleKeySet: Boolean = false,
)

/**
 * Kolab's phone-side coordinator: Kaggle sign-in, quota, box launch/stop and
 * the bridge credentials. All secrets stay in [KolabStore].
 */
class KolabController private constructor(private val context: Context) {
    private val store = KolabStore(context)
    private val secureStore = SecureKaggleStore(context)
    private val client = KolabKaggleClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var state by mutableStateOf(KolabUiState())
        private set

    private val logLock = Any()
    private val logFile: java.io.File
        get() = java.io.File(context.filesDir, "kolab_logs.txt")

    private fun loadPersistedLogs(): List<String> = runCatching {
        if (!logFile.exists()) emptyList() else logFile.readLines().filter { it.isNotBlank() }.takeLast(MAX_LOG_LINES)
    }.getOrDefault(emptyList())

    private fun persistLogLine(text: String) {
        scope.launch(Dispatchers.IO) {
            synchronized(logLock) {
                runCatching {
                    context.filesDir.mkdirs()
                    logFile.appendText(text + "\n")
                    if (logFile.length() > 2_000_000L) {
                        val kept = logFile.readLines().filter { it.isNotBlank() }.takeLast(MAX_LOG_LINES)
                        logFile.writeText(kept.joinToString("\n") + "\n")
                    }
                }
            }
        }
    }

    init {
        val secrets = store.loadSecrets()
        val settings = store.loadSettings()
        val resolvedSlug = settings.notebookSlug.trim().ifBlank {
            if (secrets.username.isNotBlank()) "${secrets.username.trim()}/${KolabStore.DEFAULT_SLUG_SUFFIX}" else ""
        }
        state = state.copy(
            configured = secrets.refreshToken.isNotBlank(),
            username = secrets.username,
            logs = loadPersistedLogs(),
            notebookSlug = resolvedSlug,
            accelerator = settings.accelerator,
            hours = settings.hours,
            tunnel = settings.tunnel,
            bridgeUrl = settings.bridgeUrl,
            bridgeUser = settings.bridgeUser,
            sessionId = store.loadSessionId(),
            providersReady = secrets.opencodeAuth.isNotBlank() || secrets.opencodeConfig.isNotBlank(),
            watchNotify = settings.watchNotify,
            sensorAlerts = mergedSensorAlerts(store.loadSensorAlerts()),
            mutedAlertKeys = store.loadMutedAlertKeys(),
            tailscaleKeySet = secrets.tailscaleAuthKey.isNotBlank(),
        )
    }

    fun refresh() {
        if (!state.configured) return
        scope.launch {
            val token = token()
            runCatching {
                val kernel = withContext(Dispatchers.IO) { client.kernel(token, state.notebookSlug) }
                val session = withContext(Dispatchers.IO) { client.session(token, state.notebookSlug) }
                val version = if (kernel.version > 0) "v${kernel.version}" else ""
                state = state.copy(
                    kernelVersion = version,
                    kernelStatus = session.status,
                    error = "",
                )
                if (state.bridgeUrl.isBlank() && version.isNotBlank() && session.status in ACTIVE_STATES) {
                    val adopted = findReadyBridge(token, state.notebookSlug, version)
                    if (adopted != null) {
                        store.saveBridge(adopted.first, adopted.second, adopted.third)
                        state = state.copy(
                            bridgeUrl = adopted.first,
                            bridgeUser = adopted.second,
                            kernelStatus = "RUNNING",
                            terminalOpen = false,
                        )
                        appendLog("Attached to the existing running box (like PC KCT).")
                    }
                }
            }.onFailure { error ->
                state = state.copy(error = error.message ?: "Could not reach Kaggle.")
                appendLog("Refresh failed: ${error.message ?: "unknown error"}")
            }
            refreshQuota()
            if (state.watchNotify && state.bridgeUrl.isNotBlank()) startWatchService()
        }
    }

    fun importCredentials(raw: String, onDone: (Result<String>) -> Unit = {}) {
        val result = store.importCredentials(raw)
        result.onSuccess { username ->
            val importedRefresh = store.loadSecrets().refreshToken
            if (importedRefresh.isNotBlank()) secureStore.saveOAuth(username, importedRefresh, "", 0L)
            val oldSlug = state.notebookSlug.trim()
            val shouldAdoptAuto = oldSlug.isEmpty() || oldSlug.endsWith("/kcolab-box")
            val newSlug = if (shouldAdoptAuto && username.isNotBlank()) "$username/${KolabStore.DEFAULT_SLUG_SUFFIX}" else oldSlug
            if (newSlug != store.loadSettings().notebookSlug) {
                store.saveSettings(store.loadSettings().copy(notebookSlug = newSlug))
            }
            state = state.copy(
                configured = true,
                username = username,
                notebookSlug = newSlug,
                error = "",
            )
            appendLog("Kaggle account linked. Minting an access token…")
            refresh()
        }.onFailure { error ->
            state = state.copy(error = error.message ?: "Could not read credentials.")
        }
        onDone(result)
    }

    fun signInWithKaggle(context: Context, onDone: (Result<String>) -> Unit = {}) {
        if (state.busy) return
        scope.launch {
            state = state.copy(busy = true, stage = "signin", error = "")
            appendLog("Opening Kaggle sign-in in your browser…")
            val result = KaggleOAuthClient().authorize(context)
            result.onSuccess { tokens ->
                store.saveOAuth(tokens.username, tokens.refreshToken)
                val expiresAt = System.currentTimeMillis() + tokens.expiresInSeconds.coerceAtLeast(600L) * 1000L
                secureStore.saveOAuth(tokens.username, tokens.refreshToken, tokens.accessToken, expiresAt)
                state = state.copy(
                    configured = true,
                    username = tokens.username,
                    busy = false,
                    stage = "",
                    error = "",
                )
                appendLog("Signed in as @${tokens.username.ifBlank { "Kaggle" }}.")
                onDone(Result.success(tokens.username))
                refresh()
            }.onFailure { err ->
                state = state.copy(
                    busy = false,
                    stage = "",
                    error = err.message ?: "Kaggle sign-in failed.",
                )
                appendLog("Kaggle sign-in failed: ${err.message ?: "unknown error"}")
                onDone(Result.failure(err))
            }
        }
    }

    fun setTailscaleAuthKey(raw: String) {
        val clean = raw.trim()
        store.saveTailscaleAuthKey(clean)
        state = state.copy(tailscaleKeySet = clean.isNotBlank())
        appendLog(
            if (clean.isNotBlank()) "Tailscale auth key saved (box signs in automatically)."
            else "Tailscale auth key cleared."
        )
    }

    fun toggleAlertMute(signature: String) {
        val clean = signature.trim()
        if (clean.isBlank()) return
        val muted = clean in store.loadMutedAlertKeys()
        store.setAlertMuted(clean, !muted)
        state = state.copy(
            mutedAlertKeys = store.loadMutedAlertKeys(),
            sensorAlerts = mergedSensorAlerts(store.loadSensorAlerts()),
        )
        appendLog(if (!muted) "Muted alert sensor: $clean" else "Unmuted alert sensor: $clean")
    }

    private fun mergedSensorAlerts(saved: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out.putAll(KolabWatchService.defaultSensorLabels())
        out.putAll(saved)
        return out
    }

    fun setNotebookSlug(value: String) {
        val clean = value.trim()
        state = state.copy(notebookSlug = clean)
        store.saveSettings(store.loadSettings().copy(notebookSlug = clean))
    }

    fun setAccelerator(value: String) {
        state = state.copy(accelerator = value)
        store.saveSettings(store.loadSettings().copy(accelerator = value))
    }

    fun setHours(value: Int) {
        val safe = value.coerceIn(1, 12)
        state = state.copy(hours = safe)
        store.saveSettings(store.loadSettings().copy(hours = safe))
    }

    fun setTunnel(value: String) {
        val safe = if (value.trim().lowercase() == "tailscale") "tailscale" else "cloudflare"
        state = state.copy(tunnel = safe)
        store.saveSettings(store.loadSettings().copy(tunnel = safe))
    }

    fun setWatchNotify(enabled: Boolean) {
        state = state.copy(watchNotify = enabled)
        store.saveSettings(store.loadSettings().copy(watchNotify = enabled))
        if (enabled) {
            if (state.busy || state.bridgeUrl.isNotBlank()) startWatchService()
        } else {
            stopWatchService()
        }
        appendLog(
            if (enabled) "OpenCode done / question alerts enabled for this box."
            else "OpenCode alerts paused."
        )
    }

    fun saveProviderConfig(config: String, auth: String, cli: String) {
        store.saveProviderConfig(config, auth, cli)
        state = state.copy(
            providersReady = config.isNotBlank() || auth.isNotBlank(),
            error = "",
        )
        appendLog(
            if (state.providersReady) {
                "OpenCode provider config saved; the next box launch will seed it."
            } else {
                "Provider config cleared."
            },
        )
    }

    fun refreshQuota() {
        if (!state.configured || state.busy) return
        scope.launch {
            runCatching {
                val token = token()
                val quota = withContext(Dispatchers.IO) { client.quota(token) }
                state = state.copy(quota = describeQuota(quota), error = "")
            }.onFailure { error ->
                state = state.copy(error = error.message ?: "Could not read Kaggle quota.")
            }
        }
    }

    fun launch() {
        if (state.busy) return
        if (!state.configured) {
            state = state.copy(error = "Sign in with your Kaggle account first.")
            return
        }
        if (state.bridgeUrl.isNotBlank()) {
            state = state.copy(terminalOpen = true)
            if (state.watchNotify) startWatchService()
            return
        }
        scope.launch {
            state = state.copy(
                busy = true,
                error = "",
                stage = "saving",
            )
            lastTailscaleAuthOpened = ""
            appendLog("Minting a Kaggle access token…")
            if (state.watchNotify) startWatchService(version = "")
            try {
                val token = token()
                val loadedSettings = store.loadSettings()
                val autoSlug = loadedSettings.notebookSlug.trim().ifBlank {
                    val u = store.loadSecrets().username.trim()
                    if (u.isNotBlank()) "$u/${KolabStore.DEFAULT_SLUG_SUFFIX}" else ""
                }
                if (autoSlug.isBlank()) {
                    state = state.copy(
                        busy = false,
                        error = "Set Notebook slug as owner/notebook (for example yourname/kcolab-box).",
                    )
                    return@launch
                }
                val settings = if (autoSlug != loadedSettings.notebookSlug) {
                    store.saveSettings(loadedSettings.copy(notebookSlug = autoSlug))
                    state = state.copy(notebookSlug = autoSlug)
                    loadedSettings.copy(notebookSlug = autoSlug)
                } else loadedSettings
                val kernel = withContext(Dispatchers.IO) {
                    ensureKernel(token, settings.notebookSlug)
                }
                // PC KCT reattaches to a box that is already running instead of
                // pushing a new container. Do the same on mobile: inspect the
                // live session and harvest KOLAB_READY from its logs.
                if (state.bridgeUrl.isBlank() && kernel.version > 0) {
                    val version = "v${kernel.version}"
                    val existing = withContext(Dispatchers.IO) {
                        runCatching { client.session(token, settings.notebookSlug, version) }.getOrNull()
                    }
                    if (existing != null && existing.status in ACTIVE_STATES) {
                        appendLog("Found a running box (${existing.status}) - attaching instead of launching a new one…")
                        var adopted = findReadyBridge(token, settings.notebookSlug, version)
                        var tries = 0
                        while (adopted == null && tries < 5) {
                            tries++
                            if (tries > 0) appendLog("Waiting for the running box's bridge line ($tries/5)…")
                            delay(4_000)
                            adopted = findReadyBridge(token, settings.notebookSlug, version)
                        }
                        if (adopted != null) {
                            store.saveBridge(adopted.first, adopted.second, adopted.third)
                            state = state.copy(
                                busy = false,
                                stage = "ready",
                                kernelVersion = version,
                                kernelStatus = existing.status,
                                bridgeUrl = adopted.first,
                                bridgeUser = adopted.second,
                                terminalOpen = true,
                                error = "",
                            )
                            appendLog("Attached to existing box: ${adopted.first}")
                            if (state.watchNotify) startWatchService(version)
                            refreshQuota()
                            return@launch
                        }
                        state = state.copy(
                            busy = false,
                            stage = "attach",
                            error = "A box is already running, but its phone bridge address wasn't in the logs yet. Wait a few seconds and tap Refresh - Kolab will not create a new box.",
                        )
                        appendLog("Box is running; refusing to create a duplicate empty box.")
                        if (state.bridgeUrl.isBlank()) stopWatchService()
                        return@launch
                    }
                }
                val bridgeUser = "kolab"
                val bridgePass = randomToken(24)
                val holdSeconds = (settings.hours * 3600 - 120).coerceAtLeast(600)
                val source = withContext(Dispatchers.IO) {
                    val template = context.assets.open("kolab_bootstrap.py")
                        .bufferedReader()
                        .use { it.readText() }
                    val providerSecrets = store.loadSecrets()
                    val cfg = JSONObject()
                        .put("hold_seconds", holdSeconds)
                        .put("tunnel", settings.tunnel)
                        .put("bridge_user", bridgeUser)
                        .put("bridge_pass", bridgePass)
                        // Box-side Kaggle keepalive: the box pings its own kernel
                        // session every 5 min so the PC can be shut down.
                        .put("notebook_slug", settings.notebookSlug)
                        .put("kaggle_refresh_token", providerSecrets.refreshToken)
                        .put("kaggle_username", providerSecrets.username)
                        .put("tailscale_auth_key", providerSecrets.tailscaleAuthKey)
                    if (providerSecrets.opencodeConfig.isNotBlank()) {
                        cfg.put("opencode_config", providerSecrets.opencodeConfig)
                    }
                    if (providerSecrets.opencodeAuth.isNotBlank()) {
                        cfg.put("opencode_auth", providerSecrets.opencodeAuth)
                    }
                    if (providerSecrets.opencodeCli.isNotBlank()) {
                        cfg.put("opencode_cli", providerSecrets.opencodeCli)
                    }
                    template.replace("__KOLAB_CFG__", cfg.toString())
                }
                appendLog("Saving the box cell to ${settings.notebookSlug}…")
                val response = withContext(Dispatchers.IO) {
                    client.saveKernel(
                        token = token,
                        slug = settings.notebookSlug,
                        title = kernel.title,
                        source = source,
                        machineShape = settings.accelerator,
                        timeoutSeconds = holdSeconds,
                        kernelId = kernel.id,
                    )
                }
                var version = response.optString("versionLabel").ifBlank {
                    val issued = response.optInt("versionNumber")
                    if (issued > 0) "v$issued" else ""
                }
                if (version.isBlank()) {
                    val versionDeadline = System.currentTimeMillis() + 18_000
                    while (version.isBlank() && System.currentTimeMillis() < versionDeadline) {
                        delay(1_500)
                        val current = withContext(Dispatchers.IO) {
                            runCatching { client.currentVersion(token, settings.notebookSlug) }.getOrDefault(0)
                        }
                        if (current > kernel.version) version = "v$current"
                    }
                }
                state = state.copy(
                    stage = "queued",
                    kernelVersion = version.ifBlank { state.kernelVersion },
                )
                appendLog(
                    "Kaggle accepted the run" +
                        if (version.isBlank()) " (queued)." else " as $version.",
                )
                var ready = false
                var lastStatus = ""
                val deadline = System.currentTimeMillis() + 30 * 60 * 1000L
                while (!ready && System.currentTimeMillis() < deadline) {
                    val session = withContext(Dispatchers.IO) {
                        runCatching { client.session(token, settings.notebookSlug, version) }.getOrNull()
                    }
                    if (session != null) {
                        if (session.status != lastStatus) {
                            lastStatus = session.status
                            state = state.copy(
                                kernelStatus = session.status,
                                stage = session.status.lowercase(),
                            )
                        }
                        if (session.status in ENDED_STATES) {
                            state = state.copy(
                                busy = false,
                                error = session.failure.ifBlank {
                                    "Kaggle ended the run before the bridge was ready."
                                },
                            )
                            break
                        }
                    }
                    withContext(Dispatchers.IO) {
                        runCatching {
                            client.streamLogs(token, settings.notebookSlug, version, idleSeconds = 25) { line ->
                                appendLog(line)
                                stageFromLog(line)?.let { stage ->
                                    scope.launch { state = state.copy(stage = stage) }
                                }
                                parseSession(line)?.let { sid ->
                                    store.saveSessionId(sid)
                                    scope.launch { state = state.copy(sessionId = sid) }
                                }
                                parseTailscaleAuth(line)?.let { authUrl ->
                                    if (authUrl != lastTailscaleAuthOpened) {
                                        lastTailscaleAuthOpened = authUrl
                                        openTailscaleAuth(authUrl)
                                        appendLog("Tailscale sign-in needed - approve it in the browser; Kolab continues automatically.")
                                    }
                                    scope.launch { state = state.copy(stage = "tailscale") }
                                }
                                val parsed = parseReady(line)
                                if (parsed != null) {
                                    store.saveBridge(parsed.first, parsed.second, parsed.third)
                                    ready = true
                                    scope.launch {
                                        state = state.copy(
                                            stage = "ready",
                                            bridgeUrl = parsed.first,
                                            bridgeUser = parsed.second,
                                            kernelStatus = "RUNNING",
                                            busy = false,
                                            terminalOpen = true,
                                        )
                                    }
                                }
                                parsed != null
                            }
                        }.onFailure { error ->
                            appendLog("Log stream paused: ${error.message ?: "retrying…"}")
                        }
                    }
                    if (!ready) delay(3_000)
                }
                if (ready) {
                    state = state.copy(busy = false)
                    if (state.watchNotify) startWatchService()
                } else if (state.error.isBlank()) {
                    state = state.copy(
                        busy = false,
                        stage = "timeout",
                        error = "The box is still booting after 30 minutes. Check the run on Kaggle.",
                    )
                    if (state.bridgeUrl.isBlank()) stopWatchService()
                }
                if (!ready && state.bridgeUrl.isBlank()) stopWatchService()
                refreshQuota()
            } catch (error: Exception) {
                state = state.copy(
                    busy = false,
                    stage = "error",
                    error = error.message ?: "Kolab launch failed.",
                )
                if (state.bridgeUrl.isBlank()) stopWatchService()
                appendLog("Launch failed: ${error.message ?: "unknown error"}")
                appendLog("Logs kept - tap Copy logs to share them.")
            }
        }
    }

    fun stop() {
        if (state.busy) return
        if (!state.configured) return
        stopWatchService()
        scope.launch {
            state = state.copy(busy = true, error = "", stage = "stopping")
            try {
                val token = token()
                val session = withContext(Dispatchers.IO) {
                    client.session(token, state.notebookSlug)
                }
                var sessionId = state.sessionId
                if (sessionId <= 0L) sessionId = session.sessionId
                if (sessionId <= 0L) {
                    sessionId = withContext(Dispatchers.IO) {
                        client.findSessionId(token, state.notebookSlug, state.kernelVersion)
                    }
                }
                if (sessionId > 0L) {
                    withContext(Dispatchers.IO) {
                        client.cancelSession(token, sessionId)
                    }
                    appendLog("Asked Kaggle to stop session $sessionId.")
                } else {
                    appendLog("No live session id was available to cancel.")
                }
                store.clearBridge()
                store.clearSessionId()
                state = state.copy(
                    busy = false,
                    bridgeUrl = "",
                    bridgeUser = "",
                    sessionId = 0L,
                    kernelStatus = "STOPPED",
                    terminalOpen = false,
                    stage = "stopped",
                )
            } catch (error: Exception) {
                state = state.copy(
                    busy = false,
                    error = error.message ?: "Could not stop the box.",
                )
            }
        }
    }

    fun openTerminal() {
        if (state.bridgeUrl.isNotBlank()) {
            state = state.copy(terminalOpen = true)
        }
    }

    fun closeTerminal() {
        state = state.copy(terminalOpen = false)
    }

    fun signOut() {
        stopWatchService()
        store.clearAll()
        val keptLogs = state.logs
        state = KolabUiState(logs = keptLogs)
        appendLog("Signed out - logs preserved.")
    }

    /** Full log transcript for the Copy logs button (errors first, never cleared). */
    fun copyableLogs(): String = buildString {
        if (state.error.isNotBlank()) appendLine("ERROR: ${state.error}")
        state.logs.forEach { appendLine(it) }
    }

    private suspend fun ensureKernel(token: String, slug: String): KolabKernel {
        val existing = runCatching { client.kernel(token, slug) }.getOrNull()
        if (existing != null && existing.id > 0L) return existing
        appendLog("Notebook not found yet - creating $slug …")
        client.saveKernel(
            token = token,
            slug = slug,
            title = slug.substringAfterLast('/').ifBlank { "kcolab-box" },
            source = "# Kcolab box placeholder\n",
            machineShape = "",
            timeoutSeconds = 600,
            kernelId = 0L,
            run = false,
        )
        return client.kernel(token, slug)
    }

    fun bridgePassword(): String = store.loadSecrets().bridgePass

    private fun startWatchService(version: String = state.kernelVersion) {
        if (!state.watchNotify) return
        val intent = Intent(context.applicationContext, KolabWatchService::class.java).apply {
            putExtra(KolabWatchService.EXTRA_SLUG, state.notebookSlug)
            putExtra(KolabWatchService.EXTRA_VERSION, version)
        }
        runCatching {
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }
    }

    private fun stopWatchService() {
        runCatching {
            context.applicationContext.stopService(
                Intent(context.applicationContext, KolabWatchService::class.java)
            )
        }
    }

    private suspend fun findReadyBridge(token: String, slug: String, version: String): Triple<String, String, String>? {
        var found: Triple<String, String, String>? = null
        withContext(Dispatchers.IO) {
            runCatching {
                client.streamLogs(token, slug, version, idleSeconds = 8) { line ->
                    val parsed = parseReady(line)
                    if (parsed != null) {
                        found = parsed
                        true
                    } else false
                }
            }
        }
        return found
    }

    private suspend fun token(): String {
        val refresh = store.loadSecrets().refreshToken
        if (refresh.isBlank()) throw KolabException("Kaggle sign-in is missing.")
        return withContext(Dispatchers.IO) { client.mintAccessToken(refresh) }
    }

    private fun appendLog(line: String) {
        val text = line.trim()
        if (text.isBlank()) return
        persistLogLine(text)
        scope.launch {
            state = state.copy(logs = (state.logs + text).takeLast(MAX_LOG_LINES))
        }
    }

    private fun stageFromLog(line: String): String? {
        val match = Regex("""KOLAB_STAGE\s+(\w+)""").find(line) ?: return null
        return match.groupValues[1]
    }

    private fun parseReady(line: String): Triple<String, String, String>? {
        val match = Regex("""KOLAB_READY\s+url=(\S+)\s+user=(\S+)\s+pass=(\S+)""")
            .find(line) ?: return null
        Regex("""\bimg=(\S+)""").find(line)?.groupValues?.getOrNull(1)?.let { imgUrl ->
            store.saveImageUrl(imgUrl)
        }
        return Triple(match.groupValues[1], match.groupValues[2], match.groupValues[3])
    }

    private fun openTailscaleAuth(url: String) {
        Handler(Looper.getMainLooper()).post {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
    }

    private var lastTailscaleAuthOpened: String = ""

    private fun parseTailscaleAuth(line: String): String? {
        if (!line.contains("KOLAB_TAILSCALE_AUTH")) return null
        return Regex("""https://login\.tailscale\.com/a/[A-Za-z0-9_-]+""")
            .find(line)?.value
    }

    private fun parseSession(line: String): Long? {
        val match = Regex("""KOLAB_SESSION\s+id=(\d+)""").find(line) ?: return null
        return match.groupValues[1].toLongOrNull()
    }

    private fun describeQuota(quota: KolabQuota): String {
        val gpu = if (quota.gpuTotalHours != null) {
            val used = quota.gpuUsedHours ?: 0.0
            "GPU ${formatHours(used)} / ${formatHours(quota.gpuTotalHours)}"
        } else {
            "GPU quota unavailable"
        }
        val tpu = if (quota.tpuTotalHours != null) {
            val used = quota.tpuUsedHours ?: 0.0
            "TPU ${formatHours(used)} / ${formatHours(quota.tpuTotalHours)}"
        } else {
            ""
        }
        return listOf(gpu, tpu).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun formatHours(value: Double): String =
        if (value >= 10) "${value.toInt()}h" else String.format("%.1fh", value)

    private fun randomToken(bytes: Int): String {
        val data = ByteArray(bytes)
        SecureRandom().nextBytes(data)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    }

    companion object {
        private const val MAX_LOG_LINES = 4000
        private val ENDED_STATES = setOf("ERROR", "COMPLETE", "CANCEL_ACKNOWLEDGED", "CANCELLED")
        private val ACTIVE_STATES = setOf("QUEUED", "RUNNING", "STARTING", "PENDING", "NEW")

        @Volatile
        private var sharedInstance: KolabController? = null

        /** One controller per app process so in-flight launches survive browser sign-in. */
        fun shared(context: Context): KolabController =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: KolabController(context.applicationContext).also {
                    sharedInstance = it
                }
            }
    }
}
