package CelSuite.HenryJayz.Cellium.ui.chat

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.security.MessageDigest
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import CelSuite.HenryJayz.Cellium.ai.ContextBudget
import CelSuite.HenryJayz.Cellium.ai.ContextUsage
import CelSuite.HenryJayz.Cellium.ai.CuratedLocalModel
import CelSuite.HenryJayz.Cellium.ai.KaggleImageEngine
import CelSuite.HenryJayz.Cellium.ai.LocalModelStatus
import CelSuite.HenryJayz.Cellium.ai.MultiImagineClient
import CelSuite.HenryJayz.Cellium.ai.OnDeviceLlmEngine
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalog
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalogEntry
import CelSuite.HenryJayz.Cellium.ai.ProviderPresets
import CelSuite.HenryJayz.Cellium.ai.UniversalLlmClient
import CelSuite.HenryJayz.Cellium.ai.WebToolsClient
import androidx.room.withTransaction
import CelSuite.HenryJayz.Cellium.assistant.AgentPlanParser
import CelSuite.HenryJayz.Cellium.assistant.AndroidDeviceActions
import CelSuite.HenryJayz.Cellium.assistant.CelliumAgentTaskService
import CelSuite.HenryJayz.Cellium.avatar.MoodDetector
import CelSuite.HenryJayz.Cellium.core.CelliumNotificationManager
import CelSuite.HenryJayz.Cellium.core.CelliumPreferences
import CelSuite.HenryJayz.Cellium.core.CelliumSoundEngine
import CelSuite.HenryJayz.Cellium.core.CelliumSttEngine
import CelSuite.HenryJayz.Cellium.core.CelliumTtsEngine
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.core.DocumentExtractor
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
import CelSuite.HenryJayz.Cellium.core.RegisteredLocalModel
import CelSuite.HenryJayz.Cellium.core.SecureKaggleStore
import CelSuite.HenryJayz.Cellium.core.StarredModelEntry
import CelSuite.HenryJayz.Cellium.core.VideoProcessor
import CelSuite.HenryJayz.Cellium.data.BuiltInPersonas
import CelSuite.HenryJayz.Cellium.data.CustomPersona
import CelSuite.HenryJayz.Cellium.data.PersonaSpec
import CelSuite.HenryJayz.Cellium.data.local.AppBackupManager
import CelSuite.HenryJayz.Cellium.data.local.ArtworkEntity
import CelSuite.HenryJayz.Cellium.data.local.CelliumDatabase
import CelSuite.HenryJayz.Cellium.data.local.CustomPersonaEntity
import CelSuite.HenryJayz.Cellium.data.local.MemoryEntity
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.PromptTemplateEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.data.local.SessionEntity
import CelSuite.HenryJayz.Cellium.data.sync.CloudStorageItem
import CelSuite.HenryJayz.Cellium.data.sync.CloudStorageSummary
import CelSuite.HenryJayz.Cellium.data.sync.CloudSyncManager
import CelSuite.HenryJayz.Cellium.data.sync.CloudSyncMode
import CelSuite.HenryJayz.Cellium.kolab.KaggleOAuthClient
import CelSuite.HenryJayz.Cellium.kolab.KolabStore
import CelSuite.HenryJayz.Cellium.shizuku.CommandAssessment
import CelSuite.HenryJayz.Cellium.shizuku.CommandGuard
import CelSuite.HenryJayz.Cellium.shizuku.CommandSafetyTier
import CelSuite.HenryJayz.Cellium.shizuku.MemoryGuardService
import CelSuite.HenryJayz.Cellium.shizuku.ShizukuBridge
import CelSuite.HenryJayz.Cellium.shizuku.needsPrivilegedShell
import CelSuite.HenryJayz.Cellium.shizuku.ShizukuStatus
import CelSuite.HenryJayz.Cellium.ui.arena.ArenaController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class PendingAgentGuard(
    val sessionId: String,
    val sourceMessageId: String,
    val assessment: CommandAssessment,
)

data class AttachedTextFile(
    val fileName: String,
    val content: String,
    val mimeType: String = "text/plain",
    val rawBase64: String = "",
    val supportsNativeInlineData: Boolean = false,
    val isArchive: Boolean = false,
    val localPath: String = "",
)

data class ImagineQueueRequest(
    val prompt: String,
    val negativePrompt: String = "",
    val aspectRatio: String = "1:1",
    val provider: String = "aihorde",
    val model: String = "Auto (Fastest)",
    val presetLabel: String = "",
    val sizeLabel: String = "",
    val steps: Int = 8,
    val guidance: Float = 2.0f,
    val batch: Int = 1,
    val seed: Long = -1L,
    val initImagePath: String? = null,
    val denoise: Float = 0.75f,
)

data class ImagineQueueItem(
    val id: String,
    val prompt: String,
    val provider: String,
    val detail: String = "Queued",
    val status: String = "queued", // queued | running | done | error
    val error: String? = null,
    val resultPaths: List<String> = emptyList(),
)

private class OfflineDropException(cause: Throwable) : Exception(cause.message ?: "Offline", cause)

data class CelliumUiState(
    val providers: List<ProviderProfileEntity> = emptyList(),
    val activeProvider: ProviderProfileEntity? = null,
    val sessions: List<SessionEntity> = emptyList(),
    val activeSessionId: String? = null,
    val activeMessages: List<MessageEntity> = emptyList(),
    val branchInfoById: Map<String, BranchSlotInfo> = emptyMap(),
    val customPersonas: List<CustomPersonaEntity> = emptyList(),
    val memories: List<MemoryEntity> = emptyList(),
    val promptTemplates: List<PromptTemplateEntity> = emptyList(),
    val artworks: List<ArtworkEntity> = emptyList(),
    val totalMessageCount: Int = 0,
    val activePersonaId: String = "default",
    val isStreaming: Boolean = false,
    val streamingContent: String = "",
    val streamingThought: String = "",
    val streamingToolPills: List<String> = emptyList(),
    val streamingPreToolContent: String = "",
    val streamingParentMessageId: String? = null,
    val retryStatusText: String = "",
    val currentMood: String = "idle",
    val pendingGuard: PendingAgentGuard? = null,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val shizukuAntiKill: Boolean = false,
    val shizukuReport: String = "Shizuku standby",
    val localModelStatus: LocalModelStatus = LocalModelStatus(),
    val installedLocalModels: List<File> = emptyList(),
    val registeredLocalModels: List<RegisteredLocalModel> = emptyList(),
    val isGeneratingImage: Boolean = false,
    val imagineStatusText: String = "",
    val imagineQueue: List<ImagineQueueItem> = emptyList(),
    val isSyncingCloud: Boolean = false,
    val pendingSyncConflict: Boolean = false,
    val cloudStorageSummary: CloudStorageSummary? = null,
    val cloudStorageLoading: Boolean = false,
    val cloudStorageError: String? = null,
    val cloudQuotaExceededChats: List<CloudStorageItem> = emptyList(),
    val kaggleCacheStatusMap: Map<String, KaggleImageEngine.CacheEntry> = emptyMap(),
    val kaggleCacheBusyPreset: String? = null,
    val kaggleCacheStatusText: String = "",
    val kaggleTestResult: String? = null,
    val lastGeneratedImagePath: String? = null,
    val isOnline: Boolean = true,
    val offlineQueuedSessions: Set<String> = emptySet(),
    val sendingSessions: Set<String> = emptySet(),
    val unreadReplySessions: Set<String> = emptySet(),
    val pendingActionSessions: Set<String> = emptySet(),
    val speakingMessageId: String? = null,
    val ttsLoadingMessageId: String? = null,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,
    val settingsFeedbackMessage: String? = null,
    val settingsFeedbackIsError: Boolean = false,
) {
    val activeSession: SessionEntity?
        get() = sessions.firstOrNull { it.id == activeSessionId }

    val allPersonaSpecs: List<PersonaSpec>
        get() = if (customPersonas.isNotEmpty()) {
            customPersonas.map {
                PersonaSpec(
                    id = it.id,
                    name = it.name,
                    iconKey = it.iconKey.ifBlank { "sparkle" },
                    tagline = it.tagline,
                    systemPrompt = it.systemPrompt,
                    accentHex = it.accentHex.ifBlank { "#A855F7" },
                    custom = true,
                )
            }
        } else {
            BuiltInPersonas.ALL
        }

    val resolvedPersona: PersonaSpec
        get() = BuiltInPersonas.resolve(
            activePersonaId,
            customPersonas.map {
                CustomPersona(
                    id = it.id,
                    name = it.name,
                    emoji = it.iconKey,
                    tagline = it.tagline,
                    systemPrompt = it.systemPrompt,
                    accentHex = it.accentHex,
                )
            },
        )
}

@OptIn(ExperimentalCoroutinesApi::class)
class CelliumViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val db = CelliumDatabase.getInstance(appContext)
    private val dao = db.dao()

    val prefsStore = PreferencesStore(appContext)
    val soundEngine = CelliumSoundEngine(appContext)
    val ttsEngine = CelliumTtsEngine(appContext, sharedSoundEngine = soundEngine)
    val sttEngine = CelliumSttEngine(appContext)
    val shizukuBridge = ShizukuBridge(appContext)
    val llmClient = UniversalLlmClient()
    val webTools = WebToolsClient()
    val onDeviceEngine = OnDeviceLlmEngine(appContext, shizukuBridge)
    val imagineClient = MultiImagineClient(appContext)
    val secureKaggleStore = SecureKaggleStore(appContext)
    val kaggleEngine = KaggleImageEngine(appContext, secureKaggleStore)
    val backupManager = AppBackupManager(dao)
    private val cloudSync = CloudSyncManager(appContext, dao, prefsStore)

    private val _preferencesLoaded = MutableStateFlow(false)
    val preferencesLoaded: StateFlow<Boolean> = _preferencesLoaded.asStateFlow()

    val preferences: StateFlow<CelliumPreferences> = prefsStore.preferencesFlow
        .onEach { _preferencesLoaded.value = true }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = prefsStore.readCachedInitialPreferences(),
        )

    private val _processRamMb = MutableStateFlow(0)
    val processRamMb: StateFlow<Int> = _processRamMb.asStateFlow()
    private val imagineQueueRequests = java.util.concurrent.ConcurrentHashMap<String, ImagineQueueRequest>()
    private var imagineQueueJob: Job? = null
    private val imagineQueuePrefs by lazy {
        appContext.getSharedPreferences("cellium_imagine_queue_v2", Context.MODE_PRIVATE)
    }
    private val imagineQueuePersistLock = Any()

    private val _chatDraftText = MutableStateFlow("")
    val chatDraftText: StateFlow<String> = _chatDraftText.asStateFlow()

    fun updateChatDraftText(text: String) {
        if (_chatDraftText.value != text) {
            _chatDraftText.value = text
        }
    }

    private val _activeSessionId = MutableStateFlow<String?>(null)
    private val _selectedLeafBySession = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _streamingParentId = MutableStateFlow<String?>(null)
    private val _uiState = MutableStateFlow(CelliumUiState())
    val uiState: StateFlow<CelliumUiState> = _uiState.asStateFlow()

    @Volatile private var appInForeground = true
    @Volatile private var currentVisibleTab = "chat"

    // Track active stream context so stopStreaming() can persist partial text cleanly
    @Volatile private var activeStreamSessionId: String? = null
    @Volatile private var activeStreamParentId: String? = null
    @Volatile private var activeStreamProviderName: String = ""
    @Volatile private var activeStreamModelName: String = ""
    @Volatile private var activeStreamSpeakerName: String = "Cel"

    val arenaController = ArenaController(
        appContext = appContext,
        scope = viewModelScope,
        dao = dao,
        prefsStore = prefsStore,
        preferencesProvider = { preferences.value },
        llmClient = llmClient,
        webTools = webTools,
        shizukuBridge = shizukuBridge,
        onDeviceEngine = onDeviceEngine,
        soundEngine = soundEngine,
        providersProvider = { _uiState.value.providers },
        customPersonasProvider = { _uiState.value.customPersonas },
        memoriesProvider = { _uiState.value.memories },
        maxAutoRetriesProvider = { preferences.value.maxAutoRetries },
        isKaggleConfiguredProvider = { kaggleEngine.isConfigured(preferences.value) },
        isShizukuConnectedProvider = {
            val st = _uiState.value.shizukuStatus
            st == ShizukuStatus.CONNECTED_SHELL || st == ShizukuStatus.CONNECTED_ROOT
        },
        saveAttachmentBitmap = { bmp -> saveAttachmentLocally(bmp) },
        webImagesDirProvider = { webImagesDir() },
        localWorkspaceDirProvider = { resolveLocalWorkspaceDir() },
        copyImageToWorkspace = { file -> copyImageToAgentWorkspace(file) },
        loadLocalImage = { rawPath ->
            val st = _uiState.value.shizukuStatus
            val shizukuConnected = st == ShizukuStatus.CONNECTED_SHELL || st == ShizukuStatus.CONNECTED_ROOT
            loadLocalOrShizukuBitmap(rawPath, shizukuConnected)
        },
        generateImageForTurn = { prompt, engine, size, editLast, batch, onStatus ->
            val prefs = preferences.value
            val rawEng = engine.trim().lowercase()
            val resolvedEngine = when {
                rawEng.contains("kaggle") || rawEng.contains("sdxl") -> "kaggle"
                rawEng.contains("horde") -> "aihorde"
                rawEng.contains("pollinations") -> "pollinations"
                rawEng.contains("hugging") || rawEng == "hf" -> "huggingface"
                rawEng.contains("openai") || rawEng.contains("dall") || rawEng.contains("gpt-image") -> "openai"
                rawEng.contains("custom") -> "custom"
                else -> prefs.imagineProvider
            }
            val initPath = if (editLast) {
                _uiState.value.lastGeneratedImagePath ?: _uiState.value.artworks.firstOrNull()?.localPath
            } else null
            val useKaggle = kaggleEngine.isConfigured(prefs) && (resolvedEngine == "kaggle" || editLast)
            val sizeRaw = size.trim().lowercase()
            if (useKaggle) {
                val sizeForCall = when {
                    sizeRaw.contains("x") -> KaggleImageEngine.SIZE_PRESETS.firstOrNull { it.startsWith(sizeRaw.substringBefore(" ")) } ?: prefs.kaggleSize
                    sizeRaw == "square" || sizeRaw == "1:1" -> "1024x1024 (1:1)"
                    sizeRaw == "landscape" || sizeRaw == "16:9" -> "1216x832 (16:9)"
                    sizeRaw == "portrait" || sizeRaw == "9:16" -> "832x1216 (9:16)"
                    else -> prefs.kaggleSize
                }
                generateKaggleBatch(
                    prompt = prompt,
                    stickyPrompt = prefs.kaggleStickyPrompt,
                    negativePrompt = prefs.kaggleNegativePrompt,
                    presetLabel = prefs.kagglePreset,
                    sizeLabel = sizeForCall,
                    steps = prefs.kaggleSteps,
                    guidance = prefs.kaggleGuidance,
                    batch = batch.coerceIn(1, 4),
                    seed = prefs.kaggleSeed,
                    initImagePath = initPath,
                    denoise = 0.75f,
                    onStatus = onStatus,
                ).map { it.first().localPath }
            } else {
                val ar = when {
                    sizeRaw == "landscape" || sizeRaw.contains("16:9") || sizeRaw.startsWith("1216x832") -> "16:9"
                    sizeRaw == "portrait" || sizeRaw.contains("9:16") || sizeRaw.startsWith("832x1216") -> "9:16"
                    else -> "1:1"
                }
                generateArtwork(
                    prompt = prompt,
                    negativePrompt = prefs.kaggleNegativePrompt,
                    aspectRatio = ar,
                    providerOverride = resolvedEngine,
                ).map { it.localPath }
            }
        },
        onArenaConfigChanged = { scheduleBackgroundCloudSync() },
        onNotifyIfBackground = { sid, title, speaker, text ->
            maybePostReplyNotification(sid, title, speaker, text, isArena = true)
        },
    )

    fun speakText(
        text: String,
        onStart: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null,
        onSynthCharProgress: ((Int) -> Unit)? = null,
    ) {
        val p = preferences.value
        ttsEngine.speak(
            rawText = text,
            engine = p.ttsEngine,
            voiceName = p.ttsVoiceName,
            pitch = p.ttsPitch,
            speechRate = p.ttsSpeechRate,
            onStart = onStart,
            onComplete = onComplete,
            onSynthCharProgress = onSynthCharProgress,
        )
    }

    /**
     * Immediate visual feedback Speaker toggle for chat message action bar (#13):
     * Tap once -> loading spinner while synthesizing -> glowing Stop icon while speaking -> tap to stop.
     */
    fun toggleSpeakMessage(messageId: String, text: String) {
        soundEngine.playClick()
        val cur = _uiState.value
        if (cur.speakingMessageId == messageId || cur.ttsLoadingMessageId == messageId) {
            ttsEngine.stop()
            _uiState.value = cur.copy(speakingMessageId = null, ttsLoadingMessageId = null)
            return
        }
        _uiState.value = cur.copy(ttsLoadingMessageId = messageId, speakingMessageId = null)
        speakText(
            text = text,
            onStart = {
                _uiState.value = _uiState.value.copy(
                    ttsLoadingMessageId = null,
                    speakingMessageId = messageId,
                )
            },
            onComplete = {
                if (_uiState.value.speakingMessageId == messageId || _uiState.value.ttsLoadingMessageId == messageId) {
                    _uiState.value = _uiState.value.copy(
                        ttsLoadingMessageId = null,
                        speakingMessageId = null,
                    )
                }
            },
        )
    }

    fun speakLiveText(
        text: String,
        onStart: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null,
        onSynthCharProgress: ((Int) -> Unit)? = null,
    ) {
        val p = preferences.value
        ttsEngine.speak(
            rawText = text,
            engine = p.liveTtsEngine,
            voiceName = p.liveTtsVoiceName,
            pitch = p.liveTtsPitch,
            speechRate = p.liveTtsSpeechRate,
            onStart = onStart,
            onComplete = onComplete,
            onSynthCharProgress = onSynthCharProgress,
        )
    }

    fun speakPreviewWithVoice(
        engine: String,
        voiceId: String,
        pitch: Float,
        rate: Float,
        text: String,
    ) {
        ttsEngine.speak(
            rawText = text,
            engine = engine,
            voiceName = voiceId,
            pitch = pitch,
            speechRate = rate,
            onFallback = { notice ->
                showSettingsFeedback(notice, isError = true)
            },
        )
    }

    fun notifyPrefsChangedForSync() {
        scheduleBackgroundCloudSync()
    }

    fun resolveSttApiKey(engineId: String = preferences.value.sttEngine): String {
        val explicit = preferences.value.sttApiKey.trim()
        if (explicit.isNotBlank()) return explicit
        val providers = _uiState.value.providers
        return when (engineId) {
            CelliumSttEngine.ENGINE_GROQ ->
                providers.firstOrNull { it.id == ProviderPresets.ID_GROQ || it.name.contains("groq", ignoreCase = true) }?.apiKey.orEmpty()
            CelliumSttEngine.ENGINE_OPENAI ->
                providers.firstOrNull { it.id == ProviderPresets.ID_OPENAI || it.name.equals("OpenAI", ignoreCase = true) }?.apiKey.orEmpty()
            CelliumSttEngine.ENGINE_HUGGINGFACE ->
                providers.firstOrNull { it.id == ProviderPresets.ID_HUGGINGFACE || it.name.contains("hugging", ignoreCase = true) }?.apiKey.orEmpty()
            else -> ""
        }
    }

    suspend fun discoverSttModels(
        engineId: String,
        explicitKeyOverride: String = "",
        forceRefresh: Boolean = true,
    ): Result<List<String>> {
        val key = explicitKeyOverride.trim().ifBlank { resolveSttApiKey(engineId) }
        return sttEngine.fetchAvailableSttModels(engineId, key, forceRefresh)
    }

    /** Background AI gate for voice input; returns true when safe to show/send. */
    suspend fun approveVoiceTranscript(rawTranscript: String): Boolean {
        val cleaned = CelliumSttEngine.sanitizeTranscript(rawTranscript).trim()
        if (cleaned.isBlank()) return false
        val prefs = preferences.value
        if (!prefs.voiceAiFilterEnabled) return true
        if (cleaned.none { it.isLetter() }) return false
        val prov = _uiState.value.activeProvider ?: ProviderPresets.defaultProfiles().first()
        if (prov.protocol == "on_device") return true
        val context = _uiState.value.activeMessages.takeLast(6).joinToString("\n") { msg ->
            "${msg.role}: ${msg.content.replace('\n', ' ').take(180)}"
        }.take(900)
        val verdict = withContext(Dispatchers.IO) {
            runCatching { llmClient.approveVoiceTranscript(prov, cleaned, context) }.getOrNull()
        }
        if (verdict == null) {
            DevLogBuffer.add("INFO", "VoiceGate", "AI gate unavailable; accepted transcript fail-open")
            return true
        }
        DevLogBuffer.add("INFO", "VoiceGate", "Transcript ${if (verdict) "accepted" else "rejected"}: ${cleaned.take(60)}")
        return verdict
    }

    fun persistAutoSelectedSttModel(engineId: String, model: String) {
        val trimmed = model.trim()
        if (trimmed.isBlank()) return
        val cur = preferences.value
        if (cur.sttEngine == engineId && cur.sttModel == trimmed) return
        viewModelScope.launch {
            prefsStore.updateSttSettings(
                engine = engineId,
                apiKey = cur.sttApiKey,
                model = trimmed,
            )
            notifyPrefsChangedForSync()
        }
    }

    private data class QueuedOfflineRequest(
        val sessionId: String,
        val parentMessageId: String,
        val historyBeforePrompt: List<MessageEntity>,
        val promptText: String,
        val attachmentBitmaps: List<Bitmap>,
        val attachedFile: AttachedTextFile?,
        val attachedVideo: VideoProcessor.AttachedVideo? = null,
        val saveAsCompactSummary: Boolean = false,
    )

    private data class PendingOfflineUrlRequest(
        val sessionId: String,
        val urls: List<String>,
        val remainingText: String,
    )

    private val offlineQueue = LinkedHashMap<String, QueuedOfflineRequest>()
    private val pendingUrlQueue = LinkedHashMap<String, PendingOfflineUrlRequest>()
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var activeAgentTaskId: String? = null

    private var streamJob: Job? = null
    private val agentAutoActiveSessions = mutableSetOf<String>()
    private val agentAutoStepCounts = mutableMapOf<String, Int>()
    private val MAX_AUTO_CONTINUE_STEPS = 40
    /** Sessions whose 90% auto-compact already fired (re-armed below 75%). */
    private val autoCompactArmed = mutableSetOf<String>()
    private var liveStreamJob: Job? = null
    private var autoSyncJob: Job? = null
    private var autoGuardTriggeredForPeak = false

    init {
        shizukuBridge.registerListeners()
        seedDefaultsIfNeeded()
        observeCoreFlows()
        observeDirectReplies()
        cleanupLegacyFloatingTitles()
        startRamWatchdog()
        registerConnectivityMonitor()
        restoreImagineQueue()
        viewModelScope.launch {
            if (_uiState.value.imagineQueue.any { it.status == "queued" } && isDeviceOnlineNow()) {
                processImagineQueue()
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { CelSuite.HenryJayz.Cellium.avatar.AvatarLibrary.load(appContext) }
            runCatching {
                DocumentExtractor.ensureNomedia(attachmentsDir())
                DocumentExtractor.ensureNomedia(webImagesDir())
                DocumentExtractor.ensureNomedia(VideoProcessor.videosDir(appContext))
                DocumentExtractor.ensureNomedia(imagineClient.galleryDir())
                val ws = resolveLocalWorkspaceDir()
                DocumentExtractor.ensureNomedia(ws)
                DocumentExtractor.ensureNomedia(File(ws, "images"))
                DocumentExtractor.ensureNomedia(File(ws, "videos"))
            }
        }
    }

    /**
     * Older Floating Cel builds saved many sessions titled "Floating: Hearts" /
     * "Floating · <persona>". Rename them once from their own first message so
     * the chat list becomes meaningful again instead of a wall of duplicates.
     */
    private fun cleanupLegacyFloatingTitles() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val allSessions = dao.getAllSessionsOnce()
                for (session in allSessions) {
                    val title = session.title.trim()
                    val legacy = title.startsWith("Floating:", ignoreCase = true) ||
                        title.startsWith("Floating ·", ignoreCase = true) ||
                        title.equals("Floating", ignoreCase = true)
                    if (!legacy) continue
                    val msgs = dao.getMessagesForSessionOnce(session.id)
                    val source = msgs.firstOrNull { it.role == "user" && it.content.isNotBlank() }?.content
                        ?: msgs.firstOrNull { it.role == "assistant" && it.content.isNotBlank() && !it.isCompactSummary }?.content
                        ?: session.lastMessagePreview
                    val candidate = buildSmartTitle(source.orEmpty())
                    val newTitle = if (candidate == "New Chat" || candidate.isBlank()) "Floating chat" else candidate
                    if (newTitle != session.title) {
                        dao.upsertSession(session.copy(title = newTitle))
                    }
                }
            }
        }
    }

    private fun isDeviceOnlineNow(): Boolean {
        val cm = connectivityManager ?: (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
        val active = cm?.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun registerConnectivityMonitor() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        _uiState.value = _uiState.value.copy(isOnline = isDeviceOnlineNow())
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                viewModelScope.launch {
                    _uiState.value = _uiState.value.copy(isOnline = true)
                    flushOfflineQueueIfOnline()
                    processImagineQueue()
                }
            }

            override fun onLost(network: Network) {
                viewModelScope.launch {
                    delay(400L)
                    val online = isDeviceOnlineNow()
                    _uiState.value = _uiState.value.copy(isOnline = online)
                }
            }
        }
        networkCallback = cb
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
        }
    }

    private fun currentOfflineQueuedSessionIds(): Set<String> {
        val chatQueued = synchronized(offlineQueue) { offlineQueue.keys.toSet() }
        val urlQueued = synchronized(pendingUrlQueue) { pendingUrlQueue.keys.toSet() }
        return chatQueued + urlQueued
    }

    private fun flushOfflineQueueIfOnline() {
        if (!isDeviceOnlineNow()) return
        val nextUrl = synchronized(pendingUrlQueue) {
            val firstKey = pendingUrlQueue.keys.firstOrNull() ?: return@synchronized null
            pendingUrlQueue.remove(firstKey)
        }
        if (nextUrl != null) {
            _uiState.value = _uiState.value.copy(
                offlineQueuedSessions = currentOfflineQueuedSessionIds(),
                retryStatusText = "Back online - reading queued URL(s)...",
            )
            processOnlineUrlFetch(
                sessionId = nextUrl.sessionId,
                urls = nextUrl.urls,
                remainingText = nextUrl.remainingText,
            )
            return
        }

        val next = synchronized(offlineQueue) {
            val firstKey = offlineQueue.keys.firstOrNull() ?: return@synchronized null
            offlineQueue.remove(firstKey)
        } ?: return
        _uiState.value = _uiState.value.copy(
            offlineQueuedSessions = currentOfflineQueuedSessionIds(),
            retryStatusText = "Back online - sending queued message...",
        )
        runAssistantGeneration(
            sessionId = next.sessionId,
            parentMessageId = next.parentMessageId,
            historyBeforePrompt = next.historyBeforePrompt,
            promptText = next.promptText,
            attachmentBitmaps = next.attachmentBitmaps,
            attachedFile = next.attachedFile,
            attachedVideo = next.attachedVideo,
            saveAsCompactSummary = next.saveAsCompactSummary,
        )
    }

    fun setAppInForeground(foreground: Boolean) {
        appInForeground = foreground
        if (foreground) {
            _activeSessionId.value?.let { sid ->
                CelliumNotificationManager.clearSessionNotification(appContext, sid)
                if (currentVisibleTab == "chat" && sid in _uiState.value.unreadReplySessions) {
                    _uiState.value = _uiState.value.copy(
                        unreadReplySessions = _uiState.value.unreadReplySessions - sid,
                    )
                }
            }
        }
    }

    fun setCurrentVisibleTab(tabKey: String) {
        currentVisibleTab = tabKey
        if (tabKey == "chat") {
            _activeSessionId.value?.let { sid ->
                CelliumNotificationManager.clearSessionNotification(appContext, sid)
                if (sid in _uiState.value.unreadReplySessions) {
                    _uiState.value = _uiState.value.copy(
                        unreadReplySessions = _uiState.value.unreadReplySessions - sid,
                    )
                }
            }
        }
    }

    private fun maybePostReplyNotification(
        sessionId: String,
        title: String,
        sender: String,
        text: String,
        isArena: Boolean = false,
    ) {
        if (!preferences.value.notificationsEnabled) return
        val viewingThisChat = appInForeground && (
            (!isArena && currentVisibleTab == "chat" && _activeSessionId.value == sessionId) ||
                (isArena && currentVisibleTab == "arena")
            )
        if (!viewingThisChat) {
            CelliumNotificationManager.notifyAssistantReply(
                context = appContext,
                sessionId = sessionId,
                sessionTitle = title,
                senderName = sender,
                messageText = text,
            )
        }
    }

    private fun observeDirectReplies() {
        viewModelScope.launch {
            CelliumNotificationManager.directReplies.collect { event ->
                val all = dao.getMessagesForSessionOnce(event.sessionId)
                val lastId = all.lastOrNull()?.id
                sendMessageInternal(
                    prompt = event.replyText,
                    attachmentBitmaps = emptyList(),
                    attachedFile = null,
                    explicitParentId = lastId,
                    sessionIdOverride = event.sessionId,
                )
            }
        }
    }

    private fun seedDefaultsIfNeeded() {
        viewModelScope.launch(Dispatchers.IO) {
            dao.insertProvidersIfMissing(ProviderPresets.defaultProfiles())
            // Migrate legacy Pollinations URL / stale model name if needed
            val polli = dao.getProvider(ProviderPresets.ID_POLLINATIONS_FREE)
            if (polli != null) {
                val needsUrl = polli.baseUrl.trimEnd('/') == "https://text.pollinations.ai"
                val needsModel = polli.selectedModel.isBlank() || polli.selectedModel == "openai" || polli.selectedModel == "mistral"
                if (needsUrl || needsModel) {
                    dao.upsertProvider(
                        polli.copy(
                            baseUrl = "https://text.pollinations.ai/openai",
                            selectedModel = if (needsModel) "openai-fast" else polli.selectedModel,
                        )
                    )
                }
            }
            // Always ensure built-in /compact and default templates exist
            dao.insertPromptTemplatesIfMissing(ProviderPresets.defaultPromptTemplates())

            // Seed built-in personas into Room once so ALL personas are editable & deletable
            val existingPersonas = dao.getAllPersonasOnce()
            if (!preferences.value.personasSeeded && existingPersonas.isEmpty()) {
                val seeded = BuiltInPersonas.ALL.mapIndexed { idx, p ->
                    CustomPersonaEntity(
                        id = p.id,
                        name = p.name,
                        iconKey = p.iconKey,
                        tagline = p.tagline,
                        systemPrompt = p.systemPrompt,
                        accentHex = p.accentHex,
                        createdAtMs = 1_700_000_000_000L + idx * 1000L,
                    )
                }
                dao.insertPersonasIfMissing(seeded)
                prefsStore.markPersonasSeeded()
            } else if (!preferences.value.personasSeeded && existingPersonas.isNotEmpty()) {
                // User upgraded from older version with custom personas: insert built-ins if missing
                val seeded = BuiltInPersonas.ALL.mapIndexed { idx, p ->
                    CustomPersonaEntity(
                        id = p.id,
                        name = p.name,
                        iconKey = p.iconKey,
                        tagline = p.tagline,
                        systemPrompt = p.systemPrompt,
                        accentHex = p.accentHex,
                        createdAtMs = 1_700_000_000_000L + idx * 1000L,
                    )
                }
                dao.insertPersonasIfMissing(seeded)
                prefsStore.markPersonasSeeded()
            }
            refreshLocalModelsList()
        }
    }

    private fun observeCoreFlows() {
        viewModelScope.launch {
            var lastRegisteredModelsJson: String? = null
            var lastActiveProviderId: String? = null
            var lastKaggleCacheJson: String? = null
            preferences.collectLatest { p ->
                soundEngine.enabled = p.soundsEnabled
                soundEngine.animaleseEnabled = p.animaleseEnabled
                soundEngine.hapticsEnabled = p.hapticsEnabled
                soundEngine.masterVolume = p.sfxVolume
                soundEngine.typingSoundStyle = p.typingSoundStyle
                soundEngine.typingSoundPitch = p.typingSoundPitch
                soundEngine.startupSoundId = p.startupSoundId
                soundEngine.startupSoundCustomPath = p.startupSoundCustomPath
                soundEngine.startupSoundShuffleEnabled = p.startupSoundShuffleEnabled
                soundEngine.startupSoundExcludedIds = p.startupSoundExcludedIds
                soundEngine.deletedStartupSoundIds = p.deletedStartupSoundIds

                if (p.kaggleCacheMapJson != lastKaggleCacheJson) {
                    lastKaggleCacheJson = p.kaggleCacheMapJson
                    val parsedCache = kaggleEngine.parseCacheMap(p.kaggleCacheMapJson)
                    if (parsedCache.isNotEmpty() || _uiState.value.kaggleCacheStatusMap.isEmpty()) {
                        _uiState.value = _uiState.value.copy(kaggleCacheStatusMap = parsedCache)
                    }
                }

                if (p.activeProviderId != lastActiveProviderId) {
                    lastActiveProviderId = p.activeProviderId
                    val currentProviders = _uiState.value.providers
                    val activeProv = currentProviders.firstOrNull { it.id == p.activeProviderId }
                        ?: currentProviders.firstOrNull()
                    if (activeProv != _uiState.value.activeProvider) {
                        _uiState.value = _uiState.value.copy(activeProvider = activeProv)
                    }
                }
                if (p.registeredLocalModelsJson != lastRegisteredModelsJson) {
                    lastRegisteredModelsJson = p.registeredLocalModelsJson
                    refreshLocalModelsList(p.registeredLocalModelsJson)
                }
            }
        }

        viewModelScope.launch {
            dao.observeProviders().collectLatest { providers ->
                val activeId = preferences.value.activeProviderId
                val active = providers.firstOrNull { it.id == activeId }
                    ?: providers.firstOrNull { it.id == ProviderPresets.ID_POLLINATIONS_FREE }
                    ?: providers.firstOrNull()
                _uiState.value = _uiState.value.copy(providers = providers, activeProvider = active)
            }
        }

        viewModelScope.launch {
            dao.observeSessions().collectLatest { sessions ->
                val regular = sessions.filter { !it.isArena }
                val currentId = _activeSessionId.value
                val nextId = if (currentId != null && sessions.any { it.id == currentId }) {
                    currentId
                } else {
                    regular.firstOrNull { !it.archived && !it.isLocked }?.id
                        ?: regular.firstOrNull { !it.isLocked }?.id
                }
                if (nextId != currentId) _activeSessionId.value = nextId
                val activeSess = sessions.firstOrNull { it.id == nextId }
                _uiState.value = _uiState.value.copy(
                    sessions = sessions,
                    activeSessionId = nextId,
                    activePersonaId = activeSess?.personaId ?: preferences.value.defaultPersonaId,
                )
            }
        }

        viewModelScope.launch {
            combine(
                _activeSessionId.flatMapLatest { sid ->
                    if (sid.isNullOrBlank()) flowOf(emptyList()) else dao.observeMessagesForSession(sid)
                },
                _activeSessionId,
                _selectedLeafBySession,
                _streamingParentId,
            ) { allMsgs, sid, leafMap, streamParent ->
                if (!streamParent.isNullOrBlank() && allMsgs.any { it.id == streamParent }) {
                    // While regenerating/streaming under streamParent, show strict ancestor chain up to streamParent
                    // so the old assistant bubble vanishes IMMEDIATELY without waiting for the new reply!
                    val truncated = ChatTreeHelper.buildAncestorPath(allMsgs, streamParent)
                    val childrenByParent = allMsgs.groupBy { it.parentId }
                    val branchInfo = mutableMapOf<String, BranchSlotInfo>()
                    for (msg in truncated) {
                        val siblings = childrenByParent[msg.parentId]?.sortedBy { it.createdAtMs }?.map { it.id }
                            ?: listOf(msg.id)
                        if (siblings.size > 1) {
                            branchInfo[msg.id] = BranchSlotInfo(siblings, siblings.indexOf(msg.id).coerceAtLeast(0))
                        }
                    }
                    ActiveBranchView(truncated, branchInfo, streamParent)
                } else {
                    val sessionLeaf = sid?.let {
                        leafMap[it] ?: _uiState.value.sessions.firstOrNull { s -> s.id == it }?.activeLeafId
                    }
                    ChatTreeHelper.buildActivePath(allMsgs, sessionLeaf)
                }
            }.collectLatest { branchView ->
                _uiState.value = _uiState.value.copy(
                    activeMessages = branchView.messages,
                    branchInfoById = branchView.branchInfoById,
                )
            }
        }

        viewModelScope.launch { dao.observePersonas().collectLatest { _uiState.value = _uiState.value.copy(customPersonas = it) } }
        viewModelScope.launch { dao.observeMemories().collectLatest { _uiState.value = _uiState.value.copy(memories = it) } }
        viewModelScope.launch { dao.observePromptTemplates().collectLatest { _uiState.value = _uiState.value.copy(promptTemplates = it) } }
        viewModelScope.launch { dao.observeArtworks().collectLatest { _uiState.value = _uiState.value.copy(artworks = it) } }
        viewModelScope.launch { dao.observeTotalMessageCount().collectLatest { _uiState.value = _uiState.value.copy(totalMessageCount = it) } }

        viewModelScope.launch {
            combine(
                shizukuBridge.status,
                shizukuBridge.antiKillApplied,
                shizukuBridge.lastReport,
                onDeviceEngine.status,
            ) { st, antiKill, report, localSt ->
                Quad(st, antiKill, report, localSt)
            }.collectLatest { (st, antiKill, report, localSt) ->
                _uiState.value = _uiState.value.copy(
                    shizukuStatus = st,
                    shizukuAntiKill = antiKill,
                    shizukuReport = report,
                    localModelStatus = localSt,
                )
            }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun startRamWatchdog() {
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val ramMb = MemoryGuardService.currentProcessRamMb()
                _processRamMb.value = ramMb
                val prefs = preferences.value
                if (prefs.shizukuAutoGuard && ramMb >= prefs.ramGuardThresholdMb && !autoGuardTriggeredForPeak) {
                    autoGuardTriggeredForPeak = true
                    MemoryGuardService.start(appContext, "RAM ${ramMb}MB >= ${prefs.ramGuardThresholdMb}MB - Anti-Kill Active")
                    shizukuBridge.applyAntiKillProtection(reason = "RAM ${ramMb}MB threshold")
                } else if (ramMb < (prefs.ramGuardThresholdMb * 0.75).toInt()) {
                    autoGuardTriggeredForPeak = false
                }
                delay(5000L)
            }
        }
    }

    // ── Session, Archive, Search & Branching ─────────────────────────────

    private fun rememberAppSelectedSessionForFloating(sessionId: String?) {
        val id = sessionId?.trim().orEmpty()
        if (id.isEmpty()) return
        runCatching {
            appContext.getSharedPreferences("floating_cel_state", Context.MODE_PRIVATE)
                .edit().putString("app_selected_session_id", id).apply()
        }
    }

    fun selectSession(sessionId: String) {
        soundEngine.playClick()
        _activeSessionId.value = sessionId
        rememberAppSelectedSessionForFloating(sessionId)
        CelliumNotificationManager.clearSessionNotification(appContext, sessionId)
        val sess = _uiState.value.sessions.firstOrNull { it.id == sessionId }
        val isQueued = synchronized(offlineQueue) { offlineQueue.containsKey(sessionId) } ||
            synchronized(pendingUrlQueue) { pendingUrlQueue.containsKey(sessionId) }
        _uiState.value = _uiState.value.copy(
            activeSessionId = sessionId,
            activePersonaId = sess?.personaId ?: preferences.value.defaultPersonaId,
            unreadReplySessions = _uiState.value.unreadReplySessions - sessionId,
            retryStatusText = if (isQueued) "Offline, sending later" else "",
            pendingGuard = null,
            errorMessage = null,
        )
    }

    /** Opens an exact session handed off from Assistant Pop-up or Floating Cel. */
    fun openSessionFromExternal(sessionId: String) {
        val cleanId = sessionId.trim()
        if (cleanId.isBlank()) return
        viewModelScope.launch {
            val sess = dao.getSession(cleanId)
            _activeSessionId.value = cleanId
            rememberAppSelectedSessionForFloating(cleanId)
            CelliumNotificationManager.clearSessionNotification(appContext, cleanId)
            if (sess != null && sess.activeLeafId.isNotBlank()) {
                _selectedLeafBySession.value = _selectedLeafBySession.value + (cleanId to sess.activeLeafId)
            }
            _uiState.value = _uiState.value.copy(
                activeSessionId = cleanId,
                activePersonaId = sess?.personaId ?: preferences.value.defaultPersonaId,
                unreadReplySessions = _uiState.value.unreadReplySessions - cleanId,
                pendingGuard = null,
                errorMessage = null,
            )
        }
    }

    fun startNewSession(title: String = "New Chat") {
        soundEngine.playOpen()
        viewModelScope.launch {
            val prov = _uiState.value.activeProvider
            val id = UUID.randomUUID().toString()
            val entity = SessionEntity(
                id = id,
                title = title,
                personaId = preferences.value.defaultPersonaId,
                providerId = prov?.id ?: ProviderPresets.ID_POLLINATIONS_FREE,
                modelName = prov?.selectedModel.orEmpty(),
            )
            dao.upsertSession(entity)
            _activeSessionId.value = id
            _uiState.value = _uiState.value.copy(
                activeSessionId = id,
                activePersonaId = entity.personaId,
                currentMood = "idle",
                pendingGuard = null,
                errorMessage = null,
            )
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            val existing = dao.getSession(sessionId) ?: return@launch
            dao.upsertSession(existing.copy(title = newTitle.trim().ifBlank { "Untitled" }.take(120), updatedAtMs = System.currentTimeMillis()))
        }
    }

    fun togglePinSession(session: SessionEntity) {
        soundEngine.playClick()
        viewModelScope.launch { dao.upsertSession(session.copy(pinned = !session.pinned)) }
    }

    fun toggleArchiveSession(session: SessionEntity) {
        soundEngine.playClick()
        viewModelScope.launch { dao.upsertSession(session.copy(archived = !session.archived)) }
    }

    // ── Locked Chats Vault (Variable-Length PIN, Zero Length Leak) ──────

    private fun hashVaultPin(digits: String): String {
        val salted = "cel_cellium_vault_pin_v1:$digits"
        val digest = MessageDigest.getInstance("SHA-256").digest(salted.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun setVaultPin(digits: String) {
        val clean = digits.filter { it.isDigit() }
        if (clean.isEmpty()) return
        soundEngine.playPop()
        viewModelScope.launch {
            prefsStore.updateVaultPinHash(hashVaultPin(clean))
            showBanner("Vault PIN updated.")
        }
    }

    fun verifyVaultPin(digits: String): Boolean {
        val stored = preferences.value.vaultPinHash
        if (stored.isBlank() || digits.isBlank()) return false
        return hashVaultPin(digits) == stored
    }

    fun toggleLockSession(session: SessionEntity) {
        soundEngine.playClick()
        val nextLocked = !session.isLocked
        viewModelScope.launch {
            dao.upsertSession(session.copy(isLocked = nextLocked, updatedAtMs = System.currentTimeMillis()))
            if (nextLocked && _activeSessionId.value == session.id) {
                val fallback = _uiState.value.sessions.firstOrNull {
                    it.id != session.id && !it.isArena && !it.isLocked && !it.archived
                } ?: _uiState.value.sessions.firstOrNull {
                    it.id != session.id && !it.isArena && !it.isLocked
                }
                _activeSessionId.value = fallback?.id
            }
            showBanner(if (nextLocked) "Chat moved to Locked Vault." else "Chat unlocked.")
        }
    }

    fun wipeLockedChatsAndResetPin() {
        soundEngine.playClick()
        viewModelScope.launch {
            val activeLocked = _uiState.value.activeSession?.isLocked == true
            dao.deleteMessagesForLockedSessions()
            dao.deleteLockedSessions()
            prefsStore.updateVaultPinHash("")
            if (activeLocked) {
                val fallback = _uiState.value.sessions.firstOrNull { !it.isArena && !it.isLocked && !it.archived }
                _activeSessionId.value = fallback?.id
            }
            showBanner("All locked chats erased and Vault PIN reset.")
        }
    }

    suspend fun searchSessionIdsByContent(query: String): Set<String> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) emptySet() else dao.searchSessionIdsByMessageContent(q).toSet()
    }

    fun deleteSession(sessionId: String) {
        soundEngine.playClick()
        viewModelScope.launch {
            dao.deleteMessagesForSession(sessionId)
            dao.deleteSession(sessionId)
            arenaController.clearSessionIfMatches(sessionId)
            if (_activeSessionId.value == sessionId) {
                _activeSessionId.value = _uiState.value.sessions.firstOrNull {
                    it.id != sessionId && !it.isArena && !it.isLocked
                }?.id
            }
        }
    }

    fun selectPersona(personaId: String) {
        soundEngine.playPop()
        _uiState.value = _uiState.value.copy(activePersonaId = personaId)
        viewModelScope.launch {
            prefsStore.updateDefaultPersona(personaId)
            val sid = _activeSessionId.value ?: return@launch
            val existing = dao.getSession(sid) ?: return@launch
            dao.upsertSession(existing.copy(personaId = personaId, updatedAtMs = System.currentTimeMillis()))
        }
    }

    fun selectProvider(providerId: String, modelOverride: String? = null) {
        soundEngine.playClick()
        viewModelScope.launch {
            var prov = dao.getProvider(providerId)
            if (prov == null) {
                val catEntry = ProviderCatalog.byId(providerId) ?: return@launch
                prov = catEntry.toEntity()
                dao.upsertProvider(prov)
            }
            val chosenModel = if (!modelOverride.isNullOrBlank()) modelOverride.trim() else prov.selectedModel
            val discoveredLevels = UniversalLlmClient
                .discoverThinkingLevels(prov.protocol, prov.baseUrl, chosenModel)
                .joinToString(",")
            val updatedProv = prov.copy(
                selectedModel = chosenModel,
                supportedThinkingLevels = discoveredLevels,
                selectedThinkingLevel = if (discoveredLevels.isBlank()) "" else prov.selectedThinkingLevel,
                updatedAtMs = System.currentTimeMillis(),
            ).also {
                dao.upsertProvider(it)
            }
            prefsStore.updateActiveProviderId(updatedProv.id)
            val sid = _activeSessionId.value ?: return@launch
            val existing = dao.getSession(sid) ?: return@launch
            dao.upsertSession(
                existing.copy(
                    providerId = updatedProv.id,
                    modelName = updatedProv.selectedModel,
                    updatedAtMs = System.currentTimeMillis(),
                )
            )
        }
    }

    fun updateActiveProviderThinkingLevel(level: String) {
        soundEngine.playClick()
        viewModelScope.launch {
            val prov = _uiState.value.activeProvider ?: return@launch
            val normalized = level.trim().lowercase().let { if (it == "auto") "" else it }
            dao.upsertProvider(
                prov.copy(
                    selectedThinkingLevel = normalized,
                    updatedAtMs = System.currentTimeMillis(),
                )
            )
            scheduleBackgroundCloudSync()
        }
    }

    fun activateCatalogProvider(entry: ProviderCatalogEntry) {
        soundEngine.playPop()
        viewModelScope.launch {
            val existing = dao.getProvider(entry.id)
            if (existing == null) {
                dao.upsertProvider(entry.toEntity())
            }
            selectProvider(entry.id)
            showBanner("Switched to ${entry.name}")
        }
    }

    fun ensureCatalogProviderSaved(entry: ProviderCatalogEntry) {
        soundEngine.playClick()
        viewModelScope.launch {
            val existing = dao.getProvider(entry.id)
            if (existing == null) {
                dao.upsertProvider(entry.toEntity())
            }
        }
    }

    fun toggleHideProvider(providerId: String) {
        soundEngine.playClick()
        viewModelScope.launch {
            val current = preferences.value.hiddenProviderIds
            val updated = if (providerId in current) current - providerId else current + providerId
            prefsStore.updateHiddenProviderIds(updated)
            scheduleBackgroundCloudSync()
        }
    }

    fun toggleStarModel(providerId: String, providerName: String, modelName: String) {
        if (modelName.isBlank()) return
        soundEngine.playPop()
        viewModelScope.launch {
            val current = prefsStore.decodeStarredModels(preferences.value.starredModelsJson).toMutableList()
            val existingIdx = current.indexOfFirst { it.providerId == providerId && it.modelName == modelName }
            if (existingIdx >= 0) {
                current.removeAt(existingIdx)
            } else {
                current.add(0, StarredModelEntry(providerId, providerName, modelName))
            }
            prefsStore.updateStarredModelsJson(prefsStore.encodeStarredModels(current))
            scheduleBackgroundCloudSync()
        }
    }

    fun switchBranch(targetMessageId: String) {
        val sid = _activeSessionId.value ?: return
        soundEngine.playClick()
        _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to targetMessageId)
        viewModelScope.launch {
            val s = dao.getSession(sid) ?: return@launch
            dao.upsertSession(s.copy(activeLeafId = targetMessageId))
        }
    }

    fun deleteMessage(message: MessageEntity) {
        deleteSingleMessage(message)
    }

    /**
     * Deletes ONLY this message while cleanly re-parenting any direct children to its parent,
     * running inside a Room transaction so branches are never broken or orphaned.
     */
    fun deleteSingleMessage(message: MessageEntity) {
        soundEngine.playClick()
        viewModelScope.launch {
            val sid = message.sessionId
            val nextLeaf = db.withTransaction {
                val allMsgs = dao.getMessagesForSessionOnce(sid)
                val directChildren = allMsgs.filter { it.parentId == message.id }
                directChildren.forEach { child ->
                    dao.upsertMessage(child.copy(parentId = message.parentId))
                }
                dao.deleteMessage(message.id)

                val remaining = dao.getMessagesForSessionOnce(sid)
                val remainingIds = remaining.map { it.id }.toSet()
                val curLeaf = _selectedLeafBySession.value[sid] ?: dao.getSession(sid)?.activeLeafId
                if (curLeaf != null && curLeaf != message.id && curLeaf in remainingIds) {
                    curLeaf
                } else {
                    directChildren.firstOrNull()?.id?.takeIf { it in remainingIds }
                        ?: remaining.firstOrNull { it.parentId == message.parentId }?.id
                        ?: message.parentId?.takeIf { it in remainingIds }
                        ?: remaining.lastOrNull()?.id
                        ?: ""
                }
            }
            if (nextLeaf.isNotBlank()) {
                _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to nextLeaf)
            } else {
                _selectedLeafBySession.value = _selectedLeafBySession.value - sid
            }
            refreshSessionStats(sid)
        }
    }

    /**
     * Deletes this message AND every descendant branch below it in one atomic transaction.
     */
    fun deleteMessageAndBelow(message: MessageEntity) {
        soundEngine.playClick()
        viewModelScope.launch {
            val sid = message.sessionId
            val nextLeaf = db.withTransaction {
                val allMsgs = dao.getMessagesForSessionOnce(sid)
                val childrenByParent = allMsgs.groupBy { it.parentId }
                val toDelete = LinkedHashSet<String>()
                val queue = ArrayDeque<String>()
                queue.add(message.id)
                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    if (toDelete.add(cur)) {
                        childrenByParent[cur].orEmpty().forEach { child ->
                            queue.add(child.id)
                        }
                    }
                }
                toDelete.forEach { id -> dao.deleteMessage(id) }
                val remaining = dao.getMessagesForSessionOnce(sid)
                val remainingIds = remaining.map { it.id }.toSet()
                message.parentId?.takeIf { it in remainingIds }
                    ?: remaining.lastOrNull()?.id
                    ?: ""
            }
            if (nextLeaf.isNotBlank()) {
                _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to nextLeaf)
            } else {
                _selectedLeafBySession.value = _selectedLeafBySession.value - sid
            }
            refreshSessionStats(sid)
        }
    }

    fun forkSessionFromMessage(message: MessageEntity) {
        soundEngine.playPop()
        viewModelScope.launch {
            val path = _uiState.value.activeMessages
            val cutIdx = path.indexOfFirst { it.id == message.id }
            if (cutIdx < 0) return@launch
            val slice = path.subList(0, cutIdx + 1)
            val origSession = dao.getSession(message.sessionId)
            val newSessionId = UUID.randomUUID().toString()
            var prevNewId: String? = null
            slice.forEach { old ->
                val newId = UUID.randomUUID().toString()
                dao.upsertMessage(old.copy(id = newId, sessionId = newSessionId, parentId = prevNewId))
                prevNewId = newId
            }
            dao.upsertSession(
                SessionEntity(
                    id = newSessionId,
                    title = "${origSession?.title ?: "Chat"} (Branch)",
                    personaId = origSession?.personaId ?: _uiState.value.activePersonaId,
                    providerId = origSession?.providerId ?: preferences.value.activeProviderId,
                    modelName = origSession?.modelName.orEmpty(),
                    activeLeafId = prevNewId.orEmpty(),
                    messageCount = slice.size,
                    tokenCount = slice.sumOf { it.tokenEstimate },
                    lastMessagePreview = slice.lastOrNull()?.content?.take(140).orEmpty(),
                )
            )
            _activeSessionId.value = newSessionId
            showBanner("Branched into new chat session.")
        }
    }

    /**
     * Edit ANY message (User OR Cel Assistant) in-place without creating a new branch.
     * Supports editing Thought Process text and adding/removing attachments cleanly.
     */
    fun editMessageInPlace(
        original: MessageEntity,
        editedText: String,
        regenerateIfUser: Boolean = false,
        editedThought: String = original.thought,
        updatedAttachmentPath: String = original.attachmentPath,
        keepFile: Boolean = true,
    ) {
        val clean = editedText.trim()
        val cleanThought = editedThought.trim()
        val cleanAttachPaths = updatedAttachmentPath.trim()
        val keepFileName = if (keepFile) original.attachmentFileName else ""
        val keepFileContent = if (keepFile) original.attachmentFileContent else ""
        if (clean.isEmpty() && cleanThought.isEmpty() && cleanAttachPaths.isEmpty() && keepFileName.isEmpty()) return

        soundEngine.playClick()
        val shouldRegenerate = original.role == "user" && regenerateIfUser && !_uiState.value.isStreaming
        if (shouldRegenerate) {
            _streamingParentId.value = original.id
        }
        viewModelScope.launch {
            dao.upsertMessage(
                original.copy(
                    content = clean,
                    thought = cleanThought,
                    attachmentPath = cleanAttachPaths,
                    attachmentFileName = keepFileName,
                    attachmentFileContent = keepFileContent,
                    tokenEstimate = ProviderPresets.estimateTokens(clean + cleanThought),
                    isError = false,
                )
            )
            refreshSessionStats(original.sessionId)
            if (shouldRegenerate) {
                val all = dao.getMessagesForSessionOnce(original.sessionId)
                val historyBefore = ChatTreeHelper.buildAncestorPath(all, original.parentId)
                val file = if (keepFileName.isNotBlank()) {
                    AttachedTextFile(keepFileName, keepFileContent)
                } else null
                val reloadedBitmaps = withContext(Dispatchers.IO) {
                    loadBitmapsFromAttachmentPaths(cleanAttachPaths)
                }
                runAssistantGeneration(
                    sessionId = original.sessionId,
                    parentMessageId = original.id,
                    historyBeforePrompt = historyBefore,
                    promptText = clean,
                    attachmentBitmaps = reloadedBitmaps,
                    attachedFile = file,
                )
            }
        }
    }

    fun editMessageAsBranch(
        original: MessageEntity,
        editedText: String,
        regenerateIfUser: Boolean = true,
        editedThought: String = original.thought,
        updatedAttachmentPath: String = original.attachmentPath,
        keepFile: Boolean = true,
    ) {
        val clean = editedText.trim()
        val cleanThought = editedThought.trim()
        val cleanAttachPaths = updatedAttachmentPath.trim()
        val keepFileName = if (keepFile) original.attachmentFileName else ""
        val keepFileContent = if (keepFile) original.attachmentFileContent else ""
        if (clean.isEmpty() && cleanThought.isEmpty() && cleanAttachPaths.isEmpty() && keepFileName.isEmpty()) return

        soundEngine.playPop()
        if (original.role == "user") {
            if (regenerateIfUser && !_uiState.value.isStreaming) {
                viewModelScope.launch {
                    val file = if (keepFileName.isNotBlank()) {
                        AttachedTextFile(keepFileName, keepFileContent)
                    } else null
                    val reloadedBitmaps = withContext(Dispatchers.IO) {
                        loadBitmapsFromAttachmentPaths(cleanAttachPaths)
                    }
                    sendMessageInternal(
                        prompt = clean,
                        attachmentBitmaps = reloadedBitmaps,
                        attachedFile = file,
                        explicitParentId = original.parentId,
                        sessionIdOverride = original.sessionId,
                    )
                }
            } else {
                viewModelScope.launch {
                    val newId = UUID.randomUUID().toString()
                    dao.upsertMessage(
                        original.copy(
                            id = newId,
                            content = clean,
                            thought = cleanThought,
                            attachmentPath = cleanAttachPaths,
                            attachmentFileName = keepFileName,
                            attachmentFileContent = keepFileContent,
                            tokenEstimate = ProviderPresets.estimateTokens(clean + cleanThought),
                            createdAtMs = System.currentTimeMillis(),
                        )
                    )
                    _selectedLeafBySession.value = _selectedLeafBySession.value + (original.sessionId to newId)
                    refreshSessionStats(original.sessionId)
                }
            }
        } else {
            viewModelScope.launch {
                val newId = UUID.randomUUID().toString()
                dao.upsertMessage(
                    original.copy(
                        id = newId,
                        content = clean,
                        thought = cleanThought,
                        attachmentPath = cleanAttachPaths,
                        attachmentFileName = keepFileName,
                        attachmentFileContent = keepFileContent,
                        tokenEstimate = ProviderPresets.estimateTokens(clean + cleanThought),
                        isError = false,
                        createdAtMs = System.currentTimeMillis(),
                    )
                )
                _selectedLeafBySession.value = _selectedLeafBySession.value + (original.sessionId to newId)
                refreshSessionStats(original.sessionId)
                showBanner("Created new response branch.")
            }
        }
    }

    fun regenerateAssistantMessage(assistantMsg: MessageEntity) {
        if (_uiState.value.isStreaming) return
        soundEngine.playClick()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(errorMessage = null)
            // If retrying a failed error bubble, delete the error bubble FIRST so it NEVER creates a 1/2 branch!
            if (assistantMsg.isError) {
                dao.deleteMessage(assistantMsg.id)
            }
            val all = dao.getMessagesForSessionOnce(assistantMsg.sessionId)
            val parentUser = all.firstOrNull { it.id == assistantMsg.parentId } ?: return@launch
            val branchBeforeUser = ChatTreeHelper.buildAncestorPath(all, parentUser.parentId)
            val file = if (parentUser.attachmentFileName.isNotBlank()) {
                AttachedTextFile(parentUser.attachmentFileName, parentUser.attachmentFileContent)
            } else null
            val reloadedBitmaps = withContext(Dispatchers.IO) {
                loadBitmapsFromAttachmentPaths(parentUser.attachmentPath)
            }
            runAssistantGeneration(
                sessionId = assistantMsg.sessionId,
                parentMessageId = parentUser.id,
                historyBeforePrompt = branchBeforeUser,
                promptText = parentUser.content,
                attachmentBitmaps = reloadedBitmaps,
                attachedFile = file,
            )
        }
    }

    fun retryLastUserTurn() {
        val lastUser = _uiState.value.activeMessages.lastOrNull { it.role == "user" } ?: return
        if (_uiState.value.isStreaming) return
        soundEngine.playClick()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(errorMessage = null)
            // Delete any failed error reply right under lastUser so retrying an error NEVER branches!
            val existingMsgs = dao.getMessagesForSessionOnce(lastUser.sessionId)
            existingMsgs.filter { it.parentId == lastUser.id && it.isError }.forEach { errChild ->
                dao.deleteMessage(errChild.id)
            }
            val all = dao.getMessagesForSessionOnce(lastUser.sessionId)
            val before = ChatTreeHelper.buildAncestorPath(all, lastUser.parentId)
            val file = if (lastUser.attachmentFileName.isNotBlank()) {
                AttachedTextFile(lastUser.attachmentFileName, lastUser.attachmentFileContent)
            } else null
            val reloadedBitmaps = withContext(Dispatchers.IO) {
                loadBitmapsFromAttachmentPaths(lastUser.attachmentPath)
            }
            runAssistantGeneration(
                sessionId = lastUser.sessionId,
                parentMessageId = lastUser.id,
                historyBeforePrompt = before,
                promptText = lastUser.content,
                attachmentBitmaps = reloadedBitmaps,
                attachedFile = file,
            )
        }
    }

    // ── Chat Sending, Slash Commands, /compact, /illume, Web Tools & Streaming ──

    fun sendMessage(
        prompt: String,
        attachmentBitmap: Bitmap? = null,
        attachedFile: AttachedTextFile? = null,
    ) {
        sendMessage(
            prompt = prompt,
            attachmentBitmaps = if (attachmentBitmap != null) listOf(attachmentBitmap) else emptyList(),
            attachedFile = attachedFile,
            seeOnceFlags = emptyList(),
            attachedVideo = null,
        )
    }

    fun sendMessage(
        prompt: String,
        attachmentBitmaps: List<Bitmap>,
        attachedFile: AttachedTextFile? = null,
        seeOnceFlags: List<Boolean> = emptyList(),
        attachedVideo: VideoProcessor.AttachedVideo? = null,
    ) {
        val trimmed = prompt.trim()
        if ((trimmed.isEmpty() && attachmentBitmaps.isEmpty() && attachedFile == null && attachedVideo == null) || _uiState.value.isStreaming) return

        // /clear
        if (trimmed.equals("/clear", ignoreCase = true)) {
            startNewSession()
            return
        }

        // /compact - summarizes conversation history and sets a fresh compact boundary
        if (trimmed.equals("/compact", ignoreCase = true) || trimmed.startsWith("/compact ", ignoreCase = true)) {
            val extraFocus = trimmed.removePrefix("/compact").trim()
            runCompactCommand(extraFocus)
            return
        }

        // /web <query>
        if (trimmed.startsWith("/web ", ignoreCase = true)) {
            val query = trimmed.removePrefix("/web ").trim()
            if (query.isNotEmpty()) {
                runWebSearchInChat(query)
                return
            }
        }

        // /url <link(s)> [optional follow-up prompt]
        if (trimmed.equals("/url", ignoreCase = true) || trimmed.startsWith("/url ", ignoreCase = true)) {
            val raw = trimmed.drop(4).trim()
            if (raw.isNotEmpty()) {
                runUrlReaderInChat(raw)
                return
            } else {
                showBanner("Enter one or more URLs after /url (e.g. /url https://example.com)")
                return
            }
        }

        // /illume <prompt> OR /imagine <prompt>
        if (trimmed.startsWith("/illume ", ignoreCase = true) || trimmed.startsWith("/imagine ", ignoreCase = true)) {
            val rawImgPrompt = trimmed
                .removePrefix("/illume ").removePrefix("/ILLUME ")
                .removePrefix("/imagine ").removePrefix("/IMAGINE ")
                .trim()
            if (rawImgPrompt.isNotEmpty()) {
                viewModelScope.launch {
                    val prefs = preferences.value
                    val useKaggle = prefs.imagineProvider == "kaggle" ||
                        (trimmed.startsWith("/imagine ", ignoreCase = true) && kaggleEngine.isConfigured(prefs))
                    if (useKaggle) {
                        val batchRes = generateKaggleBatch(
                            prompt = rawImgPrompt,
                            stickyPrompt = prefs.kaggleStickyPrompt,
                            negativePrompt = prefs.kaggleNegativePrompt,
                            presetLabel = prefs.kagglePreset,
                            sizeLabel = prefs.kaggleSize,
                            steps = prefs.kaggleSteps,
                            guidance = prefs.kaggleGuidance,
                            batch = 1,
                            seed = prefs.kaggleSeed,
                        )
                        batchRes.onSuccess { arts ->
                            arts.firstOrNull()?.let { sendArtworkToChat(it) }
                        }.onFailure { err ->
                            _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
                        }
                    } else {
                        val res = generateArtwork(rawImgPrompt)
                        res.onSuccess { art -> sendArtworkToChat(art) }
                            .onFailure { err -> _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage) }
                    }
                }
                return
            }
        }

        // /agent <command>
        if (trimmed.startsWith("/agent ", ignoreCase = true)) {
            val cmd = trimmed.removePrefix("/agent ").trim()
            if (cmd.isNotEmpty()) {
                viewModelScope.launch {
                    val sid = ensureActiveSession(trimmed)
                    val parentId = _uiState.value.activeMessages.lastOrNull()?.id
                    val userId = UUID.randomUUID().toString()
                    dao.upsertMessage(
                        MessageEntity(
                            id = userId,
                            sessionId = sid,
                            parentId = parentId,
                            role = "user",
                            content = trimmed,
                            tokenEstimate = ProviderPresets.estimateTokens(trimmed),
                        )
                    )
                    _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to userId)
                    val assessment = CommandGuard.assess(cmd)
                    if (preferences.value.agentAutoApproveSafe && assessment.tier != CommandSafetyTier.BLOCKED) {
                        executeAgentCommand(sid, userId, assessment.command)
                    } else {
                        _uiState.value = _uiState.value.copy(pendingGuard = PendingAgentGuard(sid, userId, assessment))
                    }
                }
                return
            }
        }

        val lastId = _uiState.value.activeMessages.lastOrNull()?.id
        sendMessageInternal(
            prompt = trimmed,
            attachmentBitmaps = attachmentBitmaps,
            attachedFile = attachedFile,
            explicitParentId = lastId,
            sessionIdOverride = null,
            seeOnceFlags = seeOnceFlags,
            attachedVideo = attachedVideo,
        )
    }

    private fun runCompactCommand(extraFocus: String, keepRecent: Int = 0, auto: Boolean = false) {
        val currentMsgs = _uiState.value.activeMessages
        val sid = _activeSessionId.value
        if (sid.isNullOrBlank() || currentMsgs.size < 2) {
            if (!auto) showBanner("Need at least 2 messages in this chat before compacting.")
            return
        }
        // Smart compaction: summarize the older turns but keep the newest
        // messages verbatim by re-splicing them after the summary.
        val keepCount = if (keepRecent > 0 && currentMsgs.size - keepRecent >= 2) keepRecent else 0
        val keepTail = if (keepCount > 0) currentMsgs.takeLast(keepCount) else emptyList()
        val parentId = if (keepCount > 0) currentMsgs[currentMsgs.size - keepCount - 1].id else currentMsgs.last().id
        soundEngine.playSend()
        viewModelScope.launch {
            val compactTpl = _uiState.value.promptTemplates.firstOrNull {
                it.id == ProviderPresets.ID_COMPACT_TEMPLATE || it.slashKey.equals("/compact", ignoreCase = true)
            }
            val basePrompt = compactTpl?.promptBody?.ifBlank { null }
                ?: "Summarize our entire conversation above into a dense, accurate context brief preserving key facts, decisions, code, preferences, and open tasks so we can continue seamlessly."
            val focusPart = if (extraFocus.isNotBlank()) "\n\nFocus especially on: $extraFocus" else ""
            val keepPart = if (keepCount > 0) {
                "\n\nThe last $keepCount messages are preserved verbatim after your summary - do not repeat them, summarize only what came before them."
            } else ""
            runAssistantGeneration(
                sessionId = sid,
                parentMessageId = parentId,
                historyBeforePrompt = currentMsgs,
                promptText = basePrompt + focusPart + keepPart,
                attachmentBitmaps = emptyList(),
                attachedFile = null,
                saveAsCompactSummary = true,
                compactKeepTail = keepTail,
            )
        }
    }

    private fun hasIncompleteAgentPlan(text: String): Boolean {
        val match = Regex("""\[AGENT_PLAN]([\s\S]*?)\[/AGENT_PLAN]""", RegexOption.IGNORE_CASE).find(text) ?: return false
        return runCatching {
            val steps = org.json.JSONObject(match.groupValues[1].trim()).optJSONArray("steps") ?: return@runCatching false
            (0 until steps.length()).any { idx ->
                val step = steps.optJSONObject(idx)
                step != null && !step.optBoolean("done", false)
            }
        }.getOrDefault(false)
    }

    private fun scheduleAgentAutoContinue(
        sessionId: String,
        parentAssistantId: String,
        previousReply: String,
        reason: String,
    ) {
        val step = (agentAutoStepCounts[sessionId] ?: 0) + 1
        if (step > MAX_AUTO_CONTINUE_STEPS) {
            showBanner("Auto-Run paused after $MAX_AUTO_CONTINUE_STEPS steps - reply Continue to keep going.")
            return
        }
        agentAutoStepCounts[sessionId] = step
        viewModelScope.launch {
            delay(800L)
            if (_uiState.value.isStreaming || _activeSessionId.value != sessionId) return@launch
            if (!(preferences.value.agentModeEnabled && preferences.value.agentAutoContinue)) return@launch
            val all = dao.getMessagesForSessionOnce(sessionId)
            val path = ChatTreeHelper.buildAncestorPath(all, parentAssistantId)
            if (path.isEmpty()) return@launch
            val nudge = buildString {
                append("AUTO-RUN CONTINUE (step $step/$MAX_AUTO_CONTINUE_STEPS). ")
                if (reason.isNotBlank()) append(reason).append(" ")
                append("You said: \"${previousReply.replace(Regex("\\s+"), " ").take(400)}\". ")
                append("Now ACTUALLY perform the next concrete action: emit the real [SHIZUKU_RUN] or [DEVICE_ACTION] block immediately (or complete the next todo). ")
                append("Do not just say what you are going to do. ")
                append("If every todo is 100% complete and verified, reply with [Cel_Agent_End]. ")
                append("If something is truly impossible without the user, ask them a clear question and stop.")
            }
            runAssistantGeneration(
                sessionId = sessionId,
                parentMessageId = parentAssistantId,
                historyBeforePrompt = path,
                promptText = nudge,
                attachmentBitmaps = emptyList(),
                attachedFile = null,
            )
        }
    }

    /** "Compact now" from the context meter - same smart path as auto-compact. */
    fun compactFromMeter() {
        runCompactCommand(extraFocus = "", keepRecent = ContextUsage.KEEP_RECENT_MESSAGES)
    }

    private fun maybeAutoCompact(sessionId: String) {
        val prefs = preferences.value
        if (!prefs.autoCompactEnabled || sessionId != _activeSessionId.value) return
        val state = _uiState.value
        val usage = ContextBudget.snapshot(
            provider = state.activeProvider,
            model = state.activeProvider?.selectedModel.orEmpty(),
            messages = state.activeMessages,
            prefs = prefs,
        )
        if (usage.fraction < ContextUsage.REARM_FRACTION) {
            autoCompactArmed.remove(sessionId)
            return
        }
        if (!usage.isWarning || !autoCompactArmed.add(sessionId)) return
        // Never compact from inside the streaming coroutine: wait for it to
        // finish so post-processing (notifications, agent follow-ups) is not
        // cancelled by the next generation's streamJob.cancel().
        val finishingJob = streamJob
        viewModelScope.launch {
            finishingJob?.join()
            runCompactCommand(extraFocus = "", keepRecent = ContextUsage.KEEP_RECENT_MESSAGES, auto = true)
        }
    }

    private fun runWebSearchInChat(query: String) {
        soundEngine.playSend()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isStreaming = true, streamingContent = "Searching web for \"$query\"...", errorMessage = null)
            val res = webTools.searchWeb(query)
            _uiState.value = _uiState.value.copy(isStreaming = false, streamingContent = "")
            val contextBlock = res.fold(
                onSuccess = { items ->
                    if (items.isEmpty()) "No web search results found for \"$query\"."
                    else buildString {
                        append("[Web Search Results for \"$query\"]\n")
                        items.forEachIndexed { idx, r ->
                            append("${idx + 1}. ${r.title}\nURL: ${r.url}\nSnippet: ${r.snippet}\n\n")
                        }
                    }
                },
                onFailure = { "Web search error: ${it.localizedMessage}" },
            )
            val lastId = _uiState.value.activeMessages.lastOrNull()?.id
            sendMessageInternal(
                prompt = "Using the web search results attached below, answer thoroughly and cite sources: $query",
                attachmentBitmaps = emptyList(),
                attachedFile = AttachedTextFile("web_search_${query.take(24)}.txt", contextBlock),
                explicitParentId = lastId,
                sessionIdOverride = null,
            )
        }
    }

    private fun runUrlReaderInChat(rawInput: String) {
        soundEngine.playSend()
        val urlRegex = Regex("""https?://[^\s<>"{}|\\^`\[\]]+""", RegexOption.IGNORE_CASE)
        val matched = urlRegex.findAll(rawInput).map { it.value.trimEnd('.', ',', ';', ')') }.distinct().toList()
        val urls: List<String>
        val remainingText: String
        if (matched.isNotEmpty()) {
            urls = matched
            remainingText = urlRegex.replace(rawInput, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        } else {
            val tokens = rawInput.split(Regex("""\s+"""), limit = 2)
            val first = tokens.firstOrNull().orEmpty().trim()
            if (first.isBlank()) {
                showBanner("Enter one or more URLs after /url.")
                return
            }
            urls = listOf(if (first.startsWith("http", ignoreCase = true)) first else "https://$first")
            remainingText = tokens.getOrNull(1)?.trim().orEmpty()
        }

        viewModelScope.launch {
            val sid = ensureActiveSession(urls.firstOrNull() ?: "Webpage Extract")
            if (!isDeviceOnlineNow()) {
                synchronized(pendingUrlQueue) {
                    pendingUrlQueue[sid] = PendingOfflineUrlRequest(sid, urls, remainingText)
                }
                _uiState.value = _uiState.value.copy(
                    isOnline = false,
                    isStreaming = false,
                    streamingContent = "",
                    streamingThought = "",
                    offlineQueuedSessions = currentOfflineQueuedSessionIds(),
                    retryStatusText = "Offline, reading webpage when back online...",
                    errorMessage = null,
                )
                return@launch
            }
            processOnlineUrlFetch(sid, urls, remainingText)
        }
    }

    private fun processOnlineUrlFetch(sessionId: String, urls: List<String>, remainingText: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isStreaming = true,
                streamingContent = "Reading ${urls.size} webpage(s)...",
                retryStatusText = "Reading ${urls.size} webpage(s)...",
                errorMessage = null,
            )
            val combinedBody = StringBuilder()
            var abortedOffline = false
            for ((idx, url) in urls.withIndex()) {
                _uiState.value = _uiState.value.copy(
                    retryStatusText = "Reading ${idx + 1}/${urls.size}: $url",
                )
                val res = webTools.readUrl(url)
                if (res.isFailure && !isDeviceOnlineNow()) {
                    abortedOffline = true
                    break
                }
                val text = res.getOrElse { "Failed reading $url: ${it.localizedMessage}" }
                combinedBody.append("=== Webpage ${idx + 1}: $url ===\n")
                combinedBody.append(text.trim()).append("\n\n")
            }

            if (abortedOffline) {
                synchronized(pendingUrlQueue) {
                    pendingUrlQueue[sessionId] = PendingOfflineUrlRequest(sessionId, urls, remainingText)
                }
                _uiState.value = _uiState.value.copy(
                    isOnline = false,
                    isStreaming = false,
                    streamingContent = "",
                    offlineQueuedSessions = currentOfflineQueuedSessionIds(),
                    retryStatusText = "Offline, reading webpage when back online...",
                )
                return@launch
            }

            _uiState.value = _uiState.value.copy(isStreaming = false, streamingContent = "", retryStatusText = "")
            val webFile = AttachedTextFile(
                fileName = if (urls.size == 1) "webpage_extract.txt" else "webpages_${urls.size}.txt",
                content = combinedBody.toString().trim(),
            )
            val linksDisplay = urls.joinToString("\n")
            val allBefore = dao.getMessagesForSessionOnce(sessionId)
            val baseParentId = allBefore.lastOrNull()?.id

            val linksMsgId = UUID.randomUUID().toString()
            val linksMsg = MessageEntity(
                id = linksMsgId,
                sessionId = sessionId,
                parentId = baseParentId,
                role = "user",
                content = linksDisplay,
                attachmentFileName = webFile.fileName,
                attachmentFileContent = webFile.content,
                tokenEstimate = ProviderPresets.estimateTokens(linksDisplay + webFile.content.take(4000)),
            )
            dao.upsertMessage(linksMsg)

            val promptParentId: String
            val promptTextForAi: String
            val historyForAi: List<MessageEntity>
            if (remainingText.isNotBlank()) {
                val followMsgId = UUID.randomUUID().toString()
                val followMsg = MessageEntity(
                    id = followMsgId,
                    sessionId = sessionId,
                    parentId = linksMsgId,
                    role = "user",
                    content = remainingText,
                    tokenEstimate = ProviderPresets.estimateTokens(remainingText),
                )
                dao.upsertMessage(followMsg)
                _selectedLeafBySession.value = _selectedLeafBySession.value + (sessionId to followMsgId)
                refreshSessionStats(sessionId, firstPromptHint = remainingText)
                promptParentId = followMsgId
                promptTextForAi = remainingText
                historyForAi = ChatTreeHelper.buildAncestorPath(dao.getMessagesForSessionOnce(sessionId), linksMsgId)
            } else {
                _selectedLeafBySession.value = _selectedLeafBySession.value + (sessionId to linksMsgId)
                refreshSessionStats(sessionId, firstPromptHint = urls.firstOrNull())
                promptParentId = linksMsgId
                promptTextForAi = "Summarize ${if (urls.size == 1) "this webpage" else "these ${urls.size} webpages"} clearly with key takeaways:\n$linksDisplay"
                historyForAi = ChatTreeHelper.buildAncestorPath(allBefore, baseParentId)
            }

            runAssistantGeneration(
                sessionId = sessionId,
                parentMessageId = promptParentId,
                historyBeforePrompt = historyForAi,
                promptText = promptTextForAi,
                attachmentBitmaps = emptyList(),
                attachedFile = webFile,
            )
        }
    }

    private fun sendMessageInternal(
        prompt: String,
        attachmentBitmaps: List<Bitmap>,
        attachedFile: AttachedTextFile?,
        explicitParentId: String?,
        sessionIdOverride: String?,
        seeOnceFlags: List<Boolean> = emptyList(),
        attachedVideo: VideoProcessor.AttachedVideo? = null,
    ) {
        soundEngine.playSend()
        viewModelScope.launch {
            val fallbackTitle = attachedVideo?.fileName
                ?: attachedFile?.fileName
                ?: if (attachmentBitmaps.size > 1) "${attachmentBitmaps.size} Images" else "Image Analysis"
            val sid = sessionIdOverride ?: ensureActiveSession(prompt.ifBlank { fallbackTitle })

            val savedPaths = mutableListOf<String>()
            val nonSeeOnceSavedPaths = mutableListOf<String>()
            attachmentBitmaps.forEachIndexed { idx, bmp ->
                if (seeOnceFlags.getOrNull(idx) == true) {
                    savedPaths.add("SEE_ONCE_VIEWED")
                } else {
                    val p = saveAttachmentLocally(bmp)
                    if (p.isNotBlank()) {
                        savedPaths.add(p)
                        nonSeeOnceSavedPaths.add(p)
                    }
                }
            }
            val attachPaths = savedPaths.joinToString("\n")
            val agentCopiedPaths = if (preferences.value.agentModeEnabled && nonSeeOnceSavedPaths.isNotEmpty()) {
                nonSeeOnceSavedPaths.mapNotNull { copyImageToAgentWorkspace(File(it)) }
            } else emptyList()

            val userMsgId = UUID.randomUUID().toString()
            val allBefore = dao.getMessagesForSessionOnce(sid)
            val historyBefore = ChatTreeHelper.buildAncestorPath(allBefore, explicitParentId)

            val displayContent = prompt.ifBlank {
                when {
                    attachedVideo != null -> "Analyze attached video: ${attachedVideo.fileName} (${attachedVideo.formattedDuration()})"
                    attachedFile != null -> "Analyze attached file: ${attachedFile.fileName}"
                    attachmentBitmaps.size > 1 -> "[Attached ${attachmentBitmaps.size} Images]"
                    else -> "[Attached Image]"
                }
            }

            val videoContextText = attachedVideo?.let { v ->
                buildString {
                    appendLine("[Video Attached: ${v.fileName} | Duration: ${v.formattedDuration()} | Resolution: ${v.width}x${v.height} | Path: ${v.localPath}]")
                    if (v.transcript.isNotBlank()) {
                        appendLine("Audio Transcript:")
                        appendLine(v.transcript)
                    } else if (v.transcriptNote.isNotBlank()) {
                        appendLine("Audio Note: ${v.transcriptNote}")
                    }
                }.trim()
            }.orEmpty()

            val mergedFileForModel = when {
                attachedFile != null && videoContextText.isNotBlank() -> attachedFile.copy(
                    content = "$videoContextText\n\n${attachedFile.content}".trim(),
                )
                attachedFile != null -> attachedFile
                attachedVideo != null -> AttachedTextFile(
                    fileName = "video_${attachedVideo.fileName}.txt",
                    content = videoContextText,
                )
                else -> null
            }

            val userMsg = MessageEntity(
                id = userMsgId,
                sessionId = sid,
                parentId = explicitParentId,
                role = "user",
                content = displayContent,
                attachmentPath = attachPaths,
                attachmentFileName = attachedFile?.fileName ?: attachedVideo?.let { "Video: ${it.fileName} (${it.formattedDuration()})" }.orEmpty(),
                attachmentFileContent = attachedFile?.content ?: videoContextText,
                tokenEstimate = ProviderPresets.estimateTokens(displayContent),
            )
            dao.upsertMessage(userMsg)
            _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to userMsgId)
            refreshSessionStats(sid, firstPromptHint = displayContent)

            val bitmapsForModel = buildList {
                if (attachedVideo != null) addAll(attachedVideo.overviewFrames)
                addAll(attachmentBitmaps)
            }

            val promptForModel = buildString {
                append(displayContent)
                if (agentCopiedPaths.isNotEmpty()) {
                    append("\n\n[Agent Mode Note: The attached image(s) have been copied to your project workspace for inspection anytime: ${agentCopiedPaths.joinToString(", ")}]")
                }
                if (seeOnceFlags.any { it }) {
                    append("\n\n[Privacy Note: One or more attached photos are See-Once ephemeral images visible only on this turn.]")
                }
            }

            runAssistantGeneration(
                sessionId = sid,
                parentMessageId = userMsgId,
                historyBeforePrompt = historyBefore,
                promptText = promptForModel,
                attachmentBitmaps = bitmapsForModel,
                attachedFile = mergedFileForModel,
                attachedVideo = attachedVideo,
            )
        }
    }

    private fun sliceHistoryFromLatestCompact(history: List<MessageEntity>): List<MessageEntity> {
        val lastCompactIdx = history.indexOfLast { it.isCompactSummary }
        return if (lastCompactIdx >= 0) history.subList(lastCompactIdx, history.size) else history
    }

    private fun runAssistantGeneration(
        sessionId: String,
        parentMessageId: String,
        historyBeforePrompt: List<MessageEntity>,
        promptText: String,
        attachmentBitmaps: List<Bitmap>,
        attachedFile: AttachedTextFile?,
        attachedVideo: VideoProcessor.AttachedVideo? = null,
        saveAsCompactSummary: Boolean = false,
        compactKeepTail: List<MessageEntity> = emptyList(),
    ) {
        val prov = _uiState.value.activeProvider ?: ProviderPresets.defaultProfiles().first()
        val prefs = preferences.value
        val persona = _uiState.value.resolvedPersona
        val shizukuConnected = _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_SHELL ||
            _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_ROOT
        val ctxCfg = prefs.contextModify
        val effectiveHistory = sliceHistoryFromLatestCompact(historyBeforePrompt)

        // Clear any Purple pending-action dot on this session once user responds
        if (sessionId in _uiState.value.pendingActionSessions) {
            _uiState.value = _uiState.value.copy(
                pendingActionSessions = _uiState.value.pendingActionSessions - sessionId,
            )
        }

        // Smart Offline Queue (#6): if device is offline and provider is cloud (not local LLM / localhost),
        // queue message cleanly with "Offline, sending later" and active Stop button until network returns!
        val isLocalEndpoint = prov.protocol == "on_device" ||
            prov.baseUrl.contains("127.0.0.1") ||
            prov.baseUrl.contains("localhost")
        if (!isLocalEndpoint && !isDeviceOnlineNow()) {
            synchronized(offlineQueue) {
                offlineQueue[sessionId] = QueuedOfflineRequest(
                    sessionId = sessionId,
                    parentMessageId = parentMessageId,
                    historyBeforePrompt = historyBeforePrompt,
                    promptText = promptText,
                    attachmentBitmaps = attachmentBitmaps,
                    attachedFile = attachedFile,
                    attachedVideo = attachedVideo,
                    saveAsCompactSummary = saveAsCompactSummary,
                )
            }
            _streamingParentId.value = null
            _uiState.value = _uiState.value.copy(
                isOnline = false,
                isStreaming = false,
                streamingContent = "",
                streamingThought = "",
                streamingParentMessageId = null,
                offlineQueuedSessions = currentOfflineQueuedSessionIds(),
                retryStatusText = "Offline, sending later",
                errorMessage = null,
            )
            return
        }

        val wantsInlineChatName = effectiveHistory.isEmpty() &&
            prov.protocol != "on_device" &&
            !saveAsCompactSummary

        val systemPrompt = llmClient.buildSystemPrompt(
            persona = persona,
            memories = _uiState.value.memories,
            agentModeEnabled = prefs.agentModeEnabled && !saveAsCompactSummary,
            shizukuConnected = shizukuConnected,
            agentWorkspacePath = prefs.agentWorkspacePath,
            moodMethod = if (saveAsCompactSummary) "none" else prefs.moodMethod,
            contextConfig = ctxCfg,
            includeDeviceActions = !saveAsCompactSummary,
            imageGenEnabled = prefs.imageGenEnabled && !saveAsCompactSummary,
            kaggleConfigured = kaggleEngine.isConfigured(prefs),
            includeChatNameTag = wantsInlineChatName,
            imagineAskEngineInChat = prefs.imagineAskEngineInChat && !saveAsCompactSummary,
            defaultImagineProvider = prefs.imagineProvider,
            hasVideoAttached = attachedVideo != null && !saveAsCompactSummary,
            agentAutoContinue = prefs.agentModeEnabled && prefs.agentAutoContinue && !saveAsCompactSummary,
        )

        activeStreamSessionId = sessionId
        activeStreamParentId = parentMessageId
        activeStreamProviderName = prov.name
        activeStreamModelName = if (prov.protocol == "on_device") {
            onDeviceEngine.status.value.modelName.ifBlank { prov.selectedModel }
        } else prov.selectedModel
        activeStreamSpeakerName = persona.name

        val isAgentRun = prefs.agentModeEnabled && !saveAsCompactSummary
        val currentAgentTaskId = if (isAgentRun) {
            activeAgentTaskId ?: ("agent_${sessionId.take(8)}_${System.currentTimeMillis()}").also {
                activeAgentTaskId = it
            }
        } else null
        if (currentAgentTaskId != null) {
            CelliumAgentTaskService.startOrUpdateTask(
                context = appContext,
                taskId = currentAgentTaskId,
                sessionId = sessionId,
                title = promptText.lines().firstOrNull()?.take(42).orEmpty().ifBlank { "Cel Agent Task" },
                currentAction = "Analyzing & planning...",
                status = "running",
            )
        }

        streamJob?.cancel()
        _streamingParentId.value = parentMessageId
        streamJob = viewModelScope.launch {
            dao.incrementProviderUsage(prov.id)
            _uiState.value = _uiState.value.copy(
                isStreaming = true,
                sendingSessions = _uiState.value.sendingSessions + sessionId,
                streamingContent = "",
                streamingThought = "",
                streamingParentMessageId = parentMessageId,
                retryStatusText = "",
                currentMood = "thinking",
                errorMessage = null,
            )
            val startMs = System.currentTimeMillis()
            val rawContent = StringBuilder()
            val rawThought = StringBuilder()
            var autoMemoryFacts: List<String> = emptyList()
            var chirpCounter = 0
            var lastUiFlushMs = 0L

            // Decoupled typewriter reveal pacing with Word-by-Word (default) or Letter-by-Letter cadence
            val typingSpeed = prefs.typingSpeed
            val typingCadence = prefs.typingSoundCadence
            val isWordCadence = typingCadence != "letter"
            val isInstantTyping = typingSpeed == "instant"
            val charsPerTick = when (typingSpeed) {
                "super_slow" -> 1
                "slow" -> 1
                "medium" -> 2
                "fast" -> 4
                "very_fast" -> 9
                else -> Int.MAX_VALUE
            }
            val tickDelayMs = when (typingSpeed) {
                "super_slow" -> 52L
                "slow" -> 30L
                "medium" -> 30L
                "fast" -> 26L
                "very_fast" -> 22L
                else -> 0L
            }

            val targetBodyText = java.util.concurrent.atomic.AtomicReference("")
            val targetThoughtText = java.util.concurrent.atomic.AtomicReference("")
            val targetMood = java.util.concurrent.atomic.AtomicReference("thinking")
            val networkDone = java.util.concurrent.atomic.AtomicBoolean(false)
            var displayedLength = 0

            var revealJob: Job? = null
            if (!isInstantTyping) {
                revealJob = viewModelScope.launch {
                    var inWord = false
                    while (!networkDone.get() || displayedLength < targetBodyText.get().length) {
                        val full = targetBodyText.get()
                        val thoughtSnap = targetThoughtText.get()
                        val moodSnap = targetMood.get()
                        if (displayedLength < full.length) {
                            val nextLen = (displayedLength + charsPerTick).coerceAtMost(full.length)
                            val newlyRevealed = full.substring(displayedLength, nextLen)
                            displayedLength = nextLen
                            var chirpSeed: Int? = null
                            for (ch in newlyRevealed) {
                                val isWordChar = ch.isLetterOrDigit()
                                if (isWordCadence) {
                                    if (isWordChar && !inWord && chirpSeed == null) {
                                        chirpSeed = ch.code
                                    }
                                    inWord = isWordChar
                                } else {
                                    if (isWordChar && chirpSeed == null) {
                                        chirpSeed = ch.code
                                    }
                                }
                            }
                            if (chirpSeed != null) {
                                soundEngine.playAnimaleseChirp(
                                    chirpSeed,
                                    isQuestion = full.endsWith("?"),
                                )
                            }
                            _uiState.value = _uiState.value.copy(
                                streamingContent = full.substring(0, displayedLength),
                                streamingThought = thoughtSnap,
                                retryStatusText = "",
                                currentMood = moodSnap,
                            )
                        } else if (thoughtSnap.isNotEmpty() && _uiState.value.streamingThought != thoughtSnap) {
                            _uiState.value = _uiState.value.copy(
                                streamingThought = thoughtSnap,
                                currentMood = moodSnap,
                            )
                        }
                        delay(tickDelayMs)
                    }
                }
            }

            val videoNativePair: Pair<String, String>? = if (attachedVideo != null && prov.protocol != "on_device") {
                withContext(Dispatchers.IO) { VideoProcessor.readNativeVideoBase64IfSmall(attachedVideo.localPath) }
            } else null

            suspend fun streamSinglePass(
                passHistory: List<MessageEntity>,
                passPrompt: String,
                passBitmaps: List<Bitmap>,
                passFile: AttachedTextFile?,
                resetDisplay: Boolean,
                passVideoNative: Pair<String, String>? = videoNativePair,
            ) {
                val isUnlimitedRetries = prov.protocol != "on_device" && prefs.maxAutoRetries < 0
                val maxRetries = if (prov.protocol == "on_device") 0 else if (isUnlimitedRetries) Int.MAX_VALUE else prefs.maxAutoRetries.coerceIn(0, 999)
                val retryMaxLabel = if (isUnlimitedRetries) "unlimited" else maxRetries.toString()
                var attempt = 0
                var lastErr: Exception? = null

                while (isUnlimitedRetries || attempt <= maxRetries) {
                    rawContent.clear()
                    rawThought.clear()
                    if (resetDisplay) {
                        targetBodyText.set("")
                        targetThoughtText.set("")
                        displayedLength = 0
                    }
                    lastUiFlushMs = 0L
                    try {
                        val flow = if (prov.protocol == "on_device") {
                            onDeviceEngine.streamReply(
                                systemPrompt = systemPrompt,
                                history = passHistory,
                                userPrompt = passPrompt,
                                historyLimit = ctxCfg.historyLimit,
                            )
                        } else {
                            llmClient.streamChat(
                                provider = prov,
                                systemPrompt = systemPrompt,
                                history = passHistory,
                                userPrompt = passPrompt,
                                imageBitmaps = passBitmaps,
                                attachedFileName = passFile?.fileName.orEmpty(),
                                attachedFileContent = passFile?.content.orEmpty(),
                                attachedFileMimeType = passFile?.mimeType.orEmpty(),
                                attachedFileRawBase64 = passFile?.rawBase64.orEmpty(),
                                attachedFileSupportsNativeInlineData = passFile?.supportsNativeInlineData == true,
                                attachedVideoMimeType = passVideoNative?.first.orEmpty(),
                                attachedVideoNativeBase64 = passVideoNative?.second.orEmpty(),
                                historyLimit = ctxCfg.historyLimit,
                                onRouteStatus = { routeNote ->
                                    _uiState.value = _uiState.value.copy(retryStatusText = routeNote)
                                },
                            )
                        }
                        flow.collect { chunk ->
                            if (chunk.thoughtDelta.isNotEmpty()) rawThought.append(chunk.thoughtDelta)
                            if (chunk.contentDelta.isNotEmpty()) {
                                rawContent.append(chunk.contentDelta)
                                if (isInstantTyping) {
                                    chirpCounter++
                                    val stride = if (isWordCadence) 6 else 3
                                    if (chirpCounter % stride == 0) {
                                        val seed = chunk.contentDelta.firstOrNull { it.isLetterOrDigit() }?.code ?: chirpCounter
                                        soundEngine.playAnimaleseChirp(seed)
                                    }
                                }
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastUiFlushMs >= 32L) {
                                lastUiFlushMs = now
                                val (inlineThought, cleanBody) = ProviderPresets.parseThoughts(rawContent.toString())
                                val (chatName1, afterName1) = UniversalLlmClient.extractChatNameHeader(cleanBody)
                                val (inlineMood, bodyNoMood) = MoodDetector.extractInlineMoodTag(afterName1)
                                val (_, bodyNoHeaders) = UniversalLlmClient.extractChatNameHeader(bodyNoMood)
                                val (planSnap, _) = AgentPlanParser.extract(bodyNoHeaders)
                                if (currentAgentTaskId != null && planSnap != null) {
                                    CelliumAgentTaskService.startOrUpdateTask(
                                        context = appContext,
                                        taskId = currentAgentTaskId,
                                        sessionId = sessionId,
                                        title = planSnap.title,
                                        currentAction = planSnap.steps.firstOrNull { !it.done }?.label ?: "Working...",
                                        steps = planSnap.steps,
                                        status = "running",
                                    )
                                }
                                val mergedThought = listOf(rawThought.toString().trim(), inlineThought)
                                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                                val liveMood = inlineMood
                                    ?: if (bodyNoHeaders.isNotBlank()) MoodDetector.detectMood(bodyNoHeaders) else "thinking"
                                val (_, visibleNoMemory) = UniversalLlmClient.extractSaveMemoryBlocks(bodyNoHeaders)
                                targetBodyText.set(visibleNoMemory)
                                targetThoughtText.set(mergedThought)
                                targetMood.set(liveMood)
                                if (isInstantTyping) {
                                    _uiState.value = _uiState.value.copy(
                                        streamingContent = bodyNoHeaders,
                                        streamingThought = mergedThought,
                                        retryStatusText = "",
                                        currentMood = liveMood,
                                    )
                                }
                            }
                        }
                        lastErr = null
                        break
                    } catch (e: CancellationException) {
                        revealJob?.cancel()
                        throw e
                    } catch (e: Exception) {
                        lastErr = e
                        if (!isLocalEndpoint && !isDeviceOnlineNow()) {
                            revealJob?.cancel()
                            throw OfflineDropException(e)
                        }
                        val retryable = prov.protocol != "on_device" && UniversalLlmClient.isRetryableError(e)
                        if (!retryable || (!isUnlimitedRetries && attempt >= maxRetries)) {
                            revealJob?.cancel()
                            throw e
                        }
                        attempt++
                        val backoffMs = (1200L * attempt).coerceAtMost(6000L)
                        _uiState.value = _uiState.value.copy(
                            streamingContent = "",
                            streamingThought = "",
                            retryStatusText = "Rate limited / busy - retrying ($attempt/$retryMaxLabel)...",
                        )
                        var slept = 0L
                        while (slept < backoffMs) {
                            val step = minOf(200L, backoffMs - slept)
                            delay(step)
                            slept += step
                            if (!isLocalEndpoint && !isDeviceOnlineNow()) {
                                revealJob?.cancel()
                                throw OfflineDropException(e)
                            }
                        }
                    }
                }
                if (lastErr != null) {
                    revealJob?.cancel()
                    throw lastErr
                }
            }

            try {
                streamSinglePass(
                    passHistory = effectiveHistory,
                    passPrompt = promptText,
                    passBitmaps = attachmentBitmaps,
                    passFile = attachedFile,
                    resetDisplay = true,
                )

                var parsedThoughtAndBody = ProviderPresets.parseThoughts(rawContent.toString())
                val (chatNamePre, bodyAfterPreName) = UniversalLlmClient.extractChatNameHeader(parsedThoughtAndBody.second)
                var parsedMoodAndBody = MoodDetector.extractInlineMoodTag(bodyAfterPreName)
                val (chatNamePost, bodyAfterPostName) = UniversalLlmClient.extractChatNameHeader(parsedMoodAndBody.second)
                val inlineChatName = chatNamePre ?: chatNamePost
                if (!inlineChatName.isNullOrBlank()) {
                    dao.getSession(sessionId)?.let { existingSess ->
                        dao.upsertSession(existingSess.copy(title = inlineChatName, updatedAtMs = System.currentTimeMillis()))
                    }
                }
                var mergedThought = listOf(rawThought.toString().trim(), parsedThoughtAndBody.first)
                    .filter { it.isNotEmpty() }.joinToString("\n\n")
                var inlineMood = parsedMoodAndBody.first
                var finalBody = bodyAfterPostName.ifBlank { parsedThoughtAndBody.second.ifBlank { rawContent.toString().trim() } }

                val preToolParts = mutableListOf<String>()
                val toolPillLabels = mutableListOf<String>()
                fun publishLiveToolMeta() {
                    _uiState.value = _uiState.value.copy(
                        streamingToolPills = toolPillLabels.toList(),
                        streamingPreToolContent = preToolParts.joinToString("\n\n"),
                    )
                }

                // Autonomous keyless agentic [WEB_SEARCH] loop (up to 2 rounds)
                if (!saveAsCompactSummary) {
                    var webRound = 0
                    val accumulatedWebBlocks = StringBuilder()
                    while (webRound < 2) {
                        val (searchQuery, proseBeforeWeb) = UniversalLlmClient.extractWebSearchQuery(finalBody)
                        if (searchQuery.isNullOrBlank()) break
                        webRound++
                        if (proseBeforeWeb.isNotBlank()) {
                            preToolParts.add(proseBeforeWeb.trim())
                        }
                        val pillIdx = toolPillLabels.size
                        toolPillLabels.add("Searching the web for \"$searchQuery\"")
                        publishLiveToolMeta()
                        _uiState.value = _uiState.value.copy(
                            retryStatusText = "Searching web for \"$searchQuery\"...",
                        )
                        if (currentAgentTaskId != null) {
                            CelliumAgentTaskService.startOrUpdateTask(
                                context = appContext,
                                taskId = currentAgentTaskId,
                                sessionId = sessionId,
                                title = "",
                                currentAction = "Searching web: $searchQuery",
                                appendLog = "Searched web: $searchQuery",
                            )
                        }
                        val searchRes = webTools.searchWeb(searchQuery, maxResults = 8)
                        // Switch pill to past tense the instant search completes (#1)
                        if (pillIdx < toolPillLabels.size) {
                            toolPillLabels[pillIdx] = "Searched the web for \"$searchQuery\""
                            publishLiveToolMeta()
                        }
                        val searchBlock = searchRes.fold(
                            onSuccess = { items ->
                                if (items.isEmpty()) "No web search results found for \"$searchQuery\"."
                                else buildString {
                                    append("[Live Web Search Results for \"$searchQuery\"]\n")
                                    items.forEachIndexed { idx, r ->
                                        append("${idx + 1}. ${r.title}\nURL: ${r.url}\nSnippet: ${r.snippet}\n\n")
                                    }
                                }
                            },
                            onFailure = { "Web search failed for \"$searchQuery\": ${it.localizedMessage}" },
                        )
                        accumulatedWebBlocks.append(searchBlock).append("\n")
                        val groundedPrompt = buildString {
                            append(promptText)
                            append("\n\n")
                            append(accumulatedWebBlocks.toString())
                            append("Use the live web search results above to answer thoroughly, naturally, and accurately. Do NOT emit another [WEB_SEARCH] tag unless a completely different follow-up query is strictly needed.")
                        }
                        streamSinglePass(
                            passHistory = effectiveHistory,
                            passPrompt = groundedPrompt,
                            passBitmaps = emptyList(), // Never re-send image bytes on follow-up web search turn
                            passFile = attachedFile,
                            resetDisplay = true,
                        )
                        parsedThoughtAndBody = ProviderPresets.parseThoughts(rawContent.toString())
                        val (_, noNameAfterWeb) = UniversalLlmClient.extractChatNameHeader(parsedThoughtAndBody.second)
                        parsedMoodAndBody = MoodDetector.extractInlineMoodTag(noNameAfterWeb)
                        val (_, cleanAfterWeb) = UniversalLlmClient.extractChatNameHeader(parsedMoodAndBody.second)
                        mergedThought = listOf(rawThought.toString().trim(), parsedThoughtAndBody.first)
                            .filter { it.isNotEmpty() }.joinToString("\n\n")
                        inlineMood = parsedMoodAndBody.first
                        finalBody = cleanAfterWeb.ifBlank { parsedThoughtAndBody.second.ifBlank { rawContent.toString().trim() } }
                    }
                    // Strip any leftover [WEB_SEARCH] tag if the model still emitted one after max rounds
                    finalBody = UniversalLlmClient.extractWebSearchQuery(finalBody).second

                    // Autonomous multi-image local inspection loop ([VIEW_IMAGE], up to 2 rounds, 5 images per round)
                    var viewRound = 0
                    while (viewRound < 2 && prov.protocol != "on_device") {
                        val (imgPaths, bodyWithoutViewTags) = UniversalLlmClient.extractViewImagePaths(finalBody, maxCount = 5)
                        if (imgPaths.isEmpty()) break
                        viewRound++
                        if (bodyWithoutViewTags.isNotBlank()) {
                            preToolParts.add(bodyWithoutViewTags.trim())
                        }
                        val viewPillIdx = toolPillLabels.size
                        toolPillLabels.add("Inspecting ${imgPaths.size} local image(s)")
                        publishLiveToolMeta()
                        _uiState.value = _uiState.value.copy(
                            retryStatusText = "Inspecting ${imgPaths.size} local image(s)...",
                        )
                        val loaded = mutableListOf<Pair<String, Bitmap>>()
                        val missing = mutableListOf<String>()
                        for (rawPath in imgPaths) {
                            val bmp = withContext(Dispatchers.IO) {
                                loadLocalOrShizukuBitmap(rawPath, shizukuConnected)
                            }
                            if (bmp != null) loaded.add(rawPath to bmp) else missing.add(rawPath)
                        }
                        if (loaded.isEmpty()) {
                            finalBody = bodyWithoutViewTags
                            break
                        }
                        if (viewPillIdx < toolPillLabels.size) {
                            toolPillLabels[viewPillIdx] = "Inspected ${loaded.size} local image(s)"
                            publishLiveToolMeta()
                        }
                        val inspectPrompt = buildString {
                            append(promptText)
                            append("\n\n[Visual Image Inspection Loaded]\n")
                            append("Attached are ${loaded.size} requested image(s) in exact order:\n")
                            loaded.forEachIndexed { idx, (p, _) ->
                                append("${idx + 1}. $p\n")
                            }
                            if (missing.isNotEmpty()) {
                                append("Unreadable/missing paths: ${missing.joinToString(", ")}\n")
                            }
                            append("Directly inspect the attached image pixels and answer the user naturally and thoroughly. Do NOT emit another [VIEW_IMAGE] tag for these already-loaded images.")
                        }
                        streamSinglePass(
                            passHistory = effectiveHistory,
                            passPrompt = inspectPrompt,
                            passBitmaps = loaded.map { it.second },
                            passFile = attachedFile,
                            resetDisplay = true,
                        )
                        parsedThoughtAndBody = ProviderPresets.parseThoughts(rawContent.toString())
                        parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
                        mergedThought = listOf(rawThought.toString().trim(), parsedThoughtAndBody.first)
                            .filter { it.isNotEmpty() }.joinToString("\n\n")
                        inlineMood = parsedMoodAndBody.first
                        finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { rawContent.toString().trim() } }
                    }
                    finalBody = UniversalLlmClient.extractViewImagePaths(finalBody, maxCount = 5).second

                    // Autonomous video frame chopping loop ([CHOP_VIDEO_FRAMES], up to 2 rounds)
                    var chopRound = 0
                    while (chopRound < 2 && prov.protocol != "on_device") {
                        val (chopCall, bodyWithoutChop) = UniversalLlmClient.extractChopVideoFramesCall(finalBody)
                        if (chopCall == null) break
                        chopRound++
                        if (bodyWithoutChop.isNotBlank()) {
                            preToolParts.add(bodyWithoutChop.trim())
                        }
                        val resolvedVideoPath = chopCall.videoPath.ifBlank { attachedVideo?.localPath.orEmpty() }
                        val chopPillIdx = toolPillLabels.size
                        toolPillLabels.add("Chopping video frames (${chopCall.startSec.toInt()}s-${chopCall.endSec.toInt()}s)")
                        publishLiveToolMeta()
                        _uiState.value = _uiState.value.copy(
                            retryStatusText = "Extracting video frames (${chopCall.startSec.toInt()}s - ${chopCall.endSec.toInt()}s)...",
                        )
                        val choppedFrames = VideoProcessor.extractFramesInRange(
                            videoPath = resolvedVideoPath,
                            startSec = chopCall.startSec,
                            endSec = chopCall.endSec,
                            count = chopCall.count,
                        )
                        if (choppedFrames.isEmpty()) {
                            finalBody = bodyWithoutChop
                            break
                        }
                        if (chopPillIdx < toolPillLabels.size) {
                            toolPillLabels[chopPillIdx] = "Chopped ${choppedFrames.size} video frames"
                            publishLiveToolMeta()
                        }
                        val chopPrompt = buildString {
                            append(promptText)
                            append("\n\n[Video Frame Inspection Result]\n")
                            append("Attached are ${choppedFrames.size} sequential frames from ${chopCall.startSec}s to ${chopCall.endSec}s of $resolvedVideoPath.\n")
                            append("Inspect these detailed frames and answer the user accurately. Do NOT emit [CHOP_VIDEO_FRAMES] again for this exact range.")
                        }
                        streamSinglePass(
                            passHistory = effectiveHistory,
                            passPrompt = chopPrompt,
                            passBitmaps = choppedFrames,
                            passFile = attachedFile,
                            resetDisplay = true,
                            passVideoNative = null,
                        )
                        parsedThoughtAndBody = ProviderPresets.parseThoughts(rawContent.toString())
                        parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
                        mergedThought = listOf(rawThought.toString().trim(), parsedThoughtAndBody.first)
                            .filter { it.isNotEmpty() }.joinToString("\n\n")
                        inlineMood = parsedMoodAndBody.first
                        finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { rawContent.toString().trim() } }
                    }
                    finalBody = UniversalLlmClient.extractChopVideoFramesCall(finalBody).second

                    // Native Android SDK [DEVICE_ACTION] execution loop (up to 3 rounds, no Shizuku required)
                    var actionRound = 0
                    val accumulatedActionBlocks = StringBuilder()
                    while (actionRound < 3) {
                        val actionPayloads = AndroidDeviceActions.extractActionPayloads(finalBody)
                        if (actionPayloads.isEmpty()) break
                        actionRound++
                        val proseBeforeAction = AndroidDeviceActions.stripActionTags(finalBody).trim()
                        if (proseBeforeAction.isNotBlank()) {
                            preToolParts.add(proseBeforeAction)
                        }
                        val actPillIdx = toolPillLabels.size
                        toolPillLabels.add("Running Android action")
                        publishLiveToolMeta()
                        _uiState.value = _uiState.value.copy(
                            retryStatusText = "Running Android action...",
                        )
                        val actionSummaryNames = mutableListOf<String>()
                        for (payload in actionPayloads.take(3)) {
                            val res = AndroidDeviceActions.executePayload(appContext, payload, webTools, shizukuBridge)
                            actionSummaryNames.add(res.action)
                            accumulatedActionBlocks.append("[Device Action Result (${res.action}): ${if (res.success) "OK" else "FAILED"}] ${res.output}\n")
                        }
                        if (actPillIdx < toolPillLabels.size) {
                            toolPillLabels[actPillIdx] = "Ran ${actionSummaryNames.joinToString(", ").ifBlank { "Android action" }}"
                            publishLiveToolMeta()
                        }
                        val groundedPrompt = buildString {
                            append(promptText)
                            append("\n\n")
                            append(accumulatedActionBlocks.toString())
                            append("Use the real device action results above to reply naturally and concisely. Do NOT emit another [DEVICE_ACTION] tag unless another distinct action is needed.")
                        }
                        streamSinglePass(
                            passHistory = effectiveHistory,
                            passPrompt = groundedPrompt,
                            passBitmaps = emptyList(),
                            passFile = attachedFile,
                            resetDisplay = true,
                        )
                        parsedThoughtAndBody = ProviderPresets.parseThoughts(rawContent.toString())
                        parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
                        mergedThought = listOf(rawThought.toString().trim(), parsedThoughtAndBody.first)
                            .filter { it.isNotEmpty() }.joinToString("\n\n")
                        inlineMood = parsedMoodAndBody.first
                        finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { rawContent.toString().trim() } }
                    }
                    finalBody = AndroidDeviceActions.stripActionTags(finalBody)
                }

                if (!saveAsCompactSummary) {
                    val (facts, cleanedBody) = UniversalLlmClient.extractSaveMemoryBlocks(finalBody)
                    autoMemoryFacts = facts
                    finalBody = cleanedBody
                }

                // Let typewriter finish revealing the remaining buffered text cleanly before finalizing
                targetBodyText.set(finalBody)
                targetThoughtText.set(mergedThought)
                targetMood.set(inlineMood ?: MoodDetector.detectMood(finalBody))
                networkDone.set(true)
                revealJob?.join()

                // Inline Multi-Image Illume (up to 5), [GENERATE_IMAGE] JSON tool (supports img2img edit_last), & Keyless Web/Stock Images
                if (!saveAsCompactSummary) {
                    val (genImgCall, bodyAfterGenTag) = UniversalLlmClient.extractGenerateImageCall(finalBody)
                    if (genImgCall != null && prefs.imageGenEnabled) {
                        val marker = "[[CELLIUM_IMG_LOADING:Generating: ${genImgCall.prompt.take(44)}]]"
                        finalBody = if (bodyAfterGenTag.isNotBlank()) "$bodyAfterGenTag\n\n$marker" else marker
                        _uiState.value = _uiState.value.copy(
                            streamingContent = finalBody,
                            retryStatusText = if (genImgCall.editLast) "Editing previous image on GPU..." else "Generating image...",
                        )
                        val initPath = if (genImgCall.editLast) {
                            _uiState.value.lastGeneratedImagePath
                                ?: _uiState.value.artworks.firstOrNull()?.localPath
                        } else null
                        val rawEng = genImgCall.engine.trim().lowercase()
                        val resolvedEngine = when {
                            rawEng.contains("kaggle") || rawEng.contains("sdxl") -> "kaggle"
                            rawEng.contains("horde") -> "aihorde"
                            rawEng.contains("pollinations") -> "pollinations"
                            rawEng.contains("hugging") || rawEng == "hf" -> "huggingface"
                            rawEng.contains("openai") || rawEng.contains("dall") || rawEng.contains("gpt-image") -> "openai"
                            rawEng.contains("custom") -> "custom"
                            else -> prefs.imagineProvider
                        }
                        val useKaggleTool = kaggleEngine.isConfigured(prefs) &&
                            (resolvedEngine == "kaggle" || genImgCall.editLast)
                        val sizeRaw = genImgCall.size.trim().lowercase()
                        val toolResult = if (useKaggleTool) {
                            val sizeForCall = when {
                                sizeRaw.contains("x") -> KaggleImageEngine.SIZE_PRESETS.firstOrNull { it.startsWith(sizeRaw.substringBefore(" ")) } ?: prefs.kaggleSize
                                sizeRaw == "square" || sizeRaw == "1:1" -> "1024x1024 (1:1)"
                                sizeRaw == "landscape" || sizeRaw == "16:9" -> "1216x832 (16:9)"
                                sizeRaw == "portrait" || sizeRaw == "9:16" -> "832x1216 (9:16)"
                                else -> prefs.kaggleSize
                            }
                            generateKaggleBatch(
                                prompt = genImgCall.prompt,
                                stickyPrompt = prefs.kaggleStickyPrompt,
                                negativePrompt = prefs.kaggleNegativePrompt,
                                presetLabel = prefs.kagglePreset,
                                sizeLabel = sizeForCall,
                                steps = prefs.kaggleSteps,
                                guidance = prefs.kaggleGuidance,
                                batch = genImgCall.batch.coerceIn(1, 4),
                                seed = prefs.kaggleSeed,
                                initImagePath = initPath,
                                denoise = 0.75f,
                                onStatus = { st: String -> _uiState.value = _uiState.value.copy(retryStatusText = st) },
                            ).map { it.first() }
                        } else {
                            val ar = when {
                                sizeRaw == "landscape" || sizeRaw.contains("16:9") || sizeRaw.startsWith("1216x832") -> "16:9"
                                sizeRaw == "portrait" || sizeRaw.contains("9:16") || sizeRaw.startsWith("832x1216") -> "9:16"
                                else -> "1:1"
                            }
                            generateArtwork(
                                prompt = genImgCall.prompt,
                                negativePrompt = prefs.kaggleNegativePrompt,
                                aspectRatio = ar,
                                providerOverride = resolvedEngine,
                            )
                        }
                        toolResult.onSuccess { art ->
                            if (prefs.agentModeEnabled) copyImageToAgentWorkspace(File(art.localPath))
                            finalBody = finalBody.replace(marker, "[[CELLIUM_IMG:${art.localPath}]]")
                        }.onFailure { err ->
                            finalBody = finalBody.replace(marker, "*(Image generation failed: ${err.localizedMessage})*")
                        }
                        _uiState.value = _uiState.value.copy(streamingContent = finalBody)
                    }

                    val (illumePrompts, bodyWithIllumeSlots) = UniversalLlmClient.extractAllIllumeBlocks(finalBody, maxCount = 5)
                    val (webImgQueries, bodyWithAllSlots) = UniversalLlmClient.extractAllWebImageBlocks(bodyWithIllumeSlots, maxCount = 5)

                    if (illumePrompts.isNotEmpty() || webImgQueries.isNotEmpty()) {
                        var workingBody = bodyWithAllSlots
                        illumePrompts.forEachIndexed { idx, p ->
                            workingBody = workingBody.replace(
                                "[[CELLIUM_IMG_SLOT:$idx]]",
                                "[[CELLIUM_IMG_LOADING:Illume #${idx + 1}: ${p.take(44)}]]",
                            )
                        }
                        webImgQueries.forEachIndexed { idx, q ->
                            workingBody = workingBody.replace(
                                "[[CELLIUM_WEBIMG_SLOT:$idx]]",
                                "[[CELLIUM_IMG_LOADING:Web Photo #${idx + 1}: ${q.take(44)}]]",
                            )
                        }
                        finalBody = workingBody
                        _uiState.value = _uiState.value.copy(
                            streamingContent = finalBody,
                            retryStatusText = if (illumePrompts.isNotEmpty()) {
                                "Rendering ${illumePrompts.size} artwork(s) via Illume..."
                            } else {
                                "Fetching ${webImgQueries.size} web photo(s)..."
                            },
                        )

                        illumePrompts.forEachIndexed { idx, imgPrompt ->
                            val loadingMarker = "[[CELLIUM_IMG_LOADING:Illume #${idx + 1}: ${imgPrompt.take(44)}]]"
                            _uiState.value = _uiState.value.copy(
                                retryStatusText = "Rendering artwork ${idx + 1}/${illumePrompts.size} via Illume...",
                            )
                            val artRes = generateArtwork(imgPrompt)
                            artRes.onSuccess { art ->
                                if (prefs.agentModeEnabled) {
                                    copyImageToAgentWorkspace(File(art.localPath))
                                }
                                finalBody = finalBody.replace(loadingMarker, "[[CELLIUM_IMG:${art.localPath}]]")
                            }.onFailure { err ->
                                finalBody = finalBody.replace(
                                    loadingMarker,
                                    "*(Illume #${idx + 1} failed: ${err.localizedMessage})*",
                                )
                            }
                            _uiState.value = _uiState.value.copy(streamingContent = finalBody)
                        }

                        val webDir = webImagesDir()
                        webImgQueries.forEachIndexed { idx, q ->
                            val loadingMarker = "[[CELLIUM_IMG_LOADING:Web Photo #${idx + 1}: ${q.take(44)}]]"
                            _uiState.value = _uiState.value.copy(
                                retryStatusText = "Searching stock photo ${idx + 1}/${webImgQueries.size}: $q...",
                            )
                            val imgSearch = webTools.searchWebImages(q, maxResults = 3)
                            var downloadedPath: String? = null
                            val hits = imgSearch.getOrNull().orEmpty()
                            for (hit in hits) {
                                val dl = webTools.downloadImageToFile(hit.imageUrl, webDir, filePrefix = "web_photo")
                                val file = dl.getOrNull()
                                if (file != null && file.exists()) {
                                    downloadedPath = file.absolutePath
                                    if (prefs.agentModeEnabled) {
                                        copyImageToAgentWorkspace(file)
                                    }
                                    break
                                }
                            }
                            finalBody = if (!downloadedPath.isNullOrBlank()) {
                                finalBody.replace(loadingMarker, "[[CELLIUM_IMG:$downloadedPath]]")
                            } else {
                                finalBody.replace(loadingMarker, "*(No stock photo found for \"$q\")*")
                            }
                            _uiState.value = _uiState.value.copy(streamingContent = finalBody)
                        }
                    }
                }

                val extractedAgentCmd = if (prefs.agentModeEnabled && !saveAsCompactSummary) {
                    CommandGuard.extractAgentCommand(finalBody)
                } else null
                if (!extractedAgentCmd.isNullOrBlank()) {
                    toolPillLabels.add("Ran ${extractedAgentCmd.take(48)}")
                    finalBody = finalBody
                        .replace(Regex("""\[SHIZUKU_RUN\][\s\S]*?\[/SHIZUKU_RUN\]""", RegexOption.IGNORE_CASE), "")
                        .trim()
                }
                val rawAgentReply = finalBody
                val hadAgentStartTag = rawAgentReply.contains("[Cel_Agent_Start]", ignoreCase = true)
                val hadAgentEndTag = rawAgentReply.contains("[Cel_Agent_End]", ignoreCase = true)
                finalBody = UniversalLlmClient.sanitizeVisibleReply(
                    rawAgentReply.replace(Regex("""(?i)\[Cel_Agent_(?:Start|End)]"""), "").trim()
                )
                val encodedPillsJson = if (toolPillLabels.isNotEmpty()) {
                    org.json.JSONArray(toolPillLabels).toString()
                } else ""
                val mergedPreTool = preToolParts.joinToString("\n\n").trim()

                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val detectedMood = inlineMood ?: MoodDetector.detectMood(finalBody)
                val estTokens = ProviderPresets.estimateTokens(finalBody + mergedThought + mergedPreTool)
                val tps = (estTokens.toFloat() / (latency.toFloat() / 1000f)).coerceAtMost(999f)
                val modelUsed = if (prov.protocol == "on_device") {
                    onDeviceEngine.status.value.modelName.ifBlank { prov.selectedModel }
                } else prov.selectedModel
                val estCost = ProviderPresets.estimateCostUsd(modelUsed, estTokens, prov.requiresKey, prov.protocol)

                val assistantId = UUID.randomUUID().toString()
                val assistantEntity = MessageEntity(
                    id = assistantId,
                    sessionId = sessionId,
                    parentId = parentMessageId,
                    role = "assistant",
                    speakerLabel = if (saveAsCompactSummary) "Context Compact" else persona.name,
                    content = finalBody.ifBlank { if (!extractedAgentCmd.isNullOrBlank()) "Executing agent command..." else "(Empty response)" },
                    thought = mergedThought,
                    preToolContent = mergedPreTool,
                    toolPillsJson = encodedPillsJson,
                    mood = detectedMood,
                    providerName = prov.name,
                    modelName = modelUsed,
                    attachmentPath = "",
                    tokenEstimate = estTokens,
                    latencyMs = latency,
                    tokensPerSec = tps,
                    estimatedCostUsd = estCost,
                    isCompactSummary = saveAsCompactSummary,
                )
                _streamingParentId.value = null
                dao.upsertMessage(assistantEntity)
                if (saveAsCompactSummary && compactKeepTail.isNotEmpty()) {
                    // Splice the preserved tail after the summary: the active
                    // path becomes summary + the last N messages verbatim.
                    dao.upsertMessage(compactKeepTail.first().copy(parentId = assistantId))
                    _selectedLeafBySession.value = _selectedLeafBySession.value + (sessionId to compactKeepTail.last().id)
                } else {
                    _selectedLeafBySession.value = _selectedLeafBySession.value + (sessionId to assistantId)
                }
                refreshSessionStats(sessionId)

                if (autoMemoryFacts.isNotEmpty() && !saveAsCompactSummary) {
                    val existingMemories = runCatching { dao.getAllMemoriesOnce() }.getOrDefault(emptyList())
                    var savedCount = 0
                    var firstSavedFact = ""
                    for (rawFact in autoMemoryFacts.take(3)) {
                        val fact = rawFact.replace(Regex("\\s+"), " ").trim().take(160)
                        if (fact.length < 3) continue
                        val lower = fact.lowercase()
                        if (lower.contains("password") || lower.contains("api key") || lower.contains("secret") || lower.contains("token")) continue
                        val duplicate = existingMemories.any { mem ->
                            val c = mem.content.trim().lowercase()
                            c == lower || c.contains(lower) || lower.contains(c) || (fact.length >= 24 && c.contains(fact.take(24).lowercase()))
                        } || savedCount > 0 && firstSavedFact.lowercase() == lower
                        if (!duplicate) {
                            val title = fact.split(Regex("\\s+")).filter { it.isNotBlank() }.take(4).joinToString(" ").take(44).ifBlank { "Memory" }
                            dao.upsertMemory(MemoryEntity(UUID.randomUUID().toString(), title, fact))
                            if (firstSavedFact.isBlank()) firstSavedFact = fact
                            savedCount++
                        }
                    }
                    if (savedCount > 0) {
                        scheduleBackgroundCloudSync()
                        showBanner("Memory saved: ${firstSavedFact.take(64)}")
                    }
                }

                val hasCelQuestion = CelSuite.HenryJayz.Cellium.ui.components.CelQuestionParser.containsQuestionBlock(assistantEntity.content)
                val isUserAwayFromSession = !appInForeground || currentVisibleTab != "chat" || _activeSessionId.value != sessionId
                val updatedUnread = if (isUserAwayFromSession && extractedAgentCmd.isNullOrBlank()) {
                    _uiState.value.unreadReplySessions + sessionId
                } else _uiState.value.unreadReplySessions
                val updatedPendingAction = if (hasCelQuestion) {
                    _uiState.value.pendingActionSessions + sessionId
                } else _uiState.value.pendingActionSessions

                // In Agent Mode, hold final notification & finish sound until all chained commands complete!
                if (extractedAgentCmd.isNullOrBlank()) {
                    soundEngine.playRecv()
                    if (prefs.autoReadReplies && !saveAsCompactSummary && appInForeground) {
                        speakText(assistantEntity.content)
                    }
                    val sessTitle = dao.getSession(sessionId)?.title ?: "Cel.Cellium"
                    maybePostReplyNotification(sessionId, sessTitle, persona.name, assistantEntity.content)
                    if (currentAgentTaskId != null) {
                        CelliumAgentTaskService.finishTask(
                            context = appContext,
                            taskId = currentAgentTaskId,
                            status = if (hasCelQuestion) "waiting_user" else "done",
                            finalNote = if (hasCelQuestion) "Waiting for your answer" else "All tasks finished",
                        )
                        activeAgentTaskId = null
                    }
                }

                _uiState.value = _uiState.value.copy(
                    isStreaming = false,
                    sendingSessions = _uiState.value.sendingSessions - sessionId,
                    unreadReplySessions = updatedUnread,
                    pendingActionSessions = updatedPendingAction,
                    streamingContent = "",
                    streamingThought = "",
                    streamingToolPills = emptyList(),
                    streamingPreToolContent = "",
                    streamingParentMessageId = null,
                    retryStatusText = "",
                    currentMood = detectedMood,
                )

                if (!saveAsCompactSummary) maybeAutoCompact(sessionId)

                // Mood Engine Method 2: fast background AI mood classification when selected
                val isKeylessPollinations = prov.id == ProviderPresets.ID_POLLINATIONS_FREE && prov.apiKey.isBlank()
                if (!saveAsCompactSummary && prefs.moodMethod == "background_ai" && prov.protocol != "on_device" && !isKeylessPollinations) {
                    viewModelScope.launch {
                        val refined = llmClient.classifyMoodFast(prov, finalBody)
                        if (!refined.isNullOrBlank()) {
                            _uiState.value = _uiState.value.copy(currentMood = refined)
                            dao.upsertMessage(assistantEntity.copy(mood = refined))
                        }
                    }
                }

                if (saveAsCompactSummary) {
                    showBanner("Conversation compacted! Future messages use this summary as fresh context.")
                }

                if (!extractedAgentCmd.isNullOrBlank()) {
                    val assessment = CommandGuard.assess(extractedAgentCmd)
                    if (prefs.agentAutoApproveSafe && assessment.tier != CommandSafetyTier.BLOCKED) {
                        if (currentAgentTaskId != null) {
                            CelliumAgentTaskService.startOrUpdateTask(
                                context = appContext,
                                taskId = currentAgentTaskId,
                                sessionId = sessionId,
                                title = "",
                                currentAction = "Running: ${assessment.command.take(44)}",
                                appendLog = "$ ${assessment.command}",
                            )
                        }
                        executeAgentCommand(sessionId, assistantId, assessment.command)
                    } else {
                        if (currentAgentTaskId != null) {
                            CelliumAgentTaskService.startOrUpdateTask(
                                context = appContext,
                                taskId = currentAgentTaskId,
                                sessionId = sessionId,
                                title = "",
                                currentAction = "Waiting for command approval",
                                status = "waiting_user",
                            )
                        }
                        _uiState.value = _uiState.value.copy(
                            pendingGuard = PendingAgentGuard(sessionId, assistantId, assessment),
                            pendingActionSessions = _uiState.value.pendingActionSessions + sessionId,
                        )
                    }
                }

                // ── Auto-Run: Cel pings herself after every reply until [Cel_Agent_End] ──
                val autoRunEnabled = prefs.agentModeEnabled && prefs.agentAutoContinue && !saveAsCompactSummary
                if (autoRunEnabled) {
                    if (hadAgentStartTag) {
                        agentAutoActiveSessions.add(sessionId)
                        agentAutoStepCounts[sessionId] = 0
                        showBanner("Auto-Run started - Cel keeps working until [Cel_Agent_End].")
                    }
                    val planIncomplete = hasIncompleteAgentPlan(rawAgentReply)
                    val waitingForUser = hasCelQuestion
                    val shouldEnd = hadAgentEndTag && !planIncomplete
                    if (shouldEnd) {
                        agentAutoActiveSessions.remove(sessionId)
                        agentAutoStepCounts.remove(sessionId)
                        showBanner("Auto-Run finished - Cel marked the task complete.")
                    } else if (hadAgentEndTag && planIncomplete && !waitingForUser) {
                        showBanner("Todo list is not 100% done yet - Auto-Run continues.")
                    }
                    val canContinue = sessionId in agentAutoActiveSessions &&
                        extractedAgentCmd.isNullOrBlank() &&
                        _uiState.value.pendingGuard == null &&
                        !waitingForUser &&
                        !shouldEnd &&
                        !assistantEntity.isError
                    if (canContinue) {
                        val reason = if (planIncomplete) {
                            "Your [AGENT_PLAN] still has steps marked done:false - finish every single todo before ending."
                        } else {
                            ""
                        }
                        scheduleAgentAutoContinue(sessionId, assistantId, assistantEntity.content, reason)
                    }
                }
            } catch (e: CancellationException) {
                _streamingParentId.value = null
                if (currentAgentTaskId != null) {
                    CelliumAgentTaskService.finishTask(appContext, currentAgentTaskId, status = "failed", finalNote = "Stopped by user")
                    activeAgentTaskId = null
                }
                _uiState.value = _uiState.value.copy(
                    isStreaming = false,
                    sendingSessions = _uiState.value.sendingSessions - sessionId,
                    streamingContent = "",
                    streamingThought = "",
                    streamingToolPills = emptyList(),
                    streamingPreToolContent = "",
                    streamingParentMessageId = null,
                    retryStatusText = "",
                )
                throw e
            } catch (e: Exception) {
                // If connection dropped mid-flight or mid-retry, hold seamlessly in offline queue instead of failing!
                if (e is OfflineDropException || (!isLocalEndpoint && !isDeviceOnlineNow())) {
                    synchronized(offlineQueue) {
                        offlineQueue[sessionId] = QueuedOfflineRequest(
                            sessionId = sessionId,
                            parentMessageId = parentMessageId,
                            historyBeforePrompt = historyBeforePrompt,
                            promptText = promptText,
                            attachmentBitmaps = attachmentBitmaps,
                            attachedFile = attachedFile,
                            attachedVideo = attachedVideo,
                            saveAsCompactSummary = saveAsCompactSummary,
                        )
                    }
                    _streamingParentId.value = null
                    _uiState.value = _uiState.value.copy(
                        isOnline = false,
                        isStreaming = false,
                        streamingContent = "",
                        streamingThought = "",
                        streamingParentMessageId = null,
                        sendingSessions = _uiState.value.sendingSessions - sessionId,
                        offlineQueuedSessions = currentOfflineQueuedSessionIds(),
                        retryStatusText = "Offline, sending later",
                        errorMessage = null,
                    )
                    return@launch
                }
                _streamingParentId.value = null
                if (currentAgentTaskId != null) {
                    CelliumAgentTaskService.finishTask(appContext, currentAgentTaskId, status = "failed", finalNote = e.localizedMessage ?: "Error")
                    activeAgentTaskId = null
                }
                val errMsg = e.localizedMessage ?: "Failed to get response from ${prov.name}."
                DevLogBuffer.add("ERROR", "Chat", errMsg)
                val errId = UUID.randomUUID().toString()
                dao.upsertMessage(
                    MessageEntity(
                        id = errId,
                        sessionId = sessionId,
                        parentId = parentMessageId,
                        role = "assistant",
                        speakerLabel = persona.name,
                        content = "Request failed: $errMsg",
                        mood = "error",
                        providerName = prov.name,
                        modelName = prov.selectedModel,
                        isError = true,
                    )
                )
                _selectedLeafBySession.value = _selectedLeafBySession.value + (sessionId to errId)
                _uiState.value = _uiState.value.copy(
                    isStreaming = false,
                    sendingSessions = _uiState.value.sendingSessions - sessionId,
                    streamingContent = "",
                    streamingThought = "",
                    streamingParentMessageId = null,
                    retryStatusText = "",
                    currentMood = "error",
                    errorMessage = errMsg,
                )
            } finally {
                activeStreamSessionId = null
                activeStreamParentId = null
                if ((offlineQueue.isNotEmpty() || pendingUrlQueue.isNotEmpty()) && isDeviceOnlineNow()) {
                    flushOfflineQueueIfOnline()
                }
            }
        }
    }

    /**
     * Instant, lag-free Stop button:
     * 1. Cancels any offline queued pending send for the active session.
     * 2. Snapshots any partial streamed text/thought and persists it cleanly to Room so it is NEVER lost.
     * 3. Immediately cancels active OkHttp network requests and coroutine job.
     * 4. Cancels GGUF generation off the main thread so the UI never freezes.
     */
    fun stopStreaming() {
        soundEngine.playClick()
        activeStreamSessionId?.let { agentAutoActiveSessions.remove(it) }
        val snapContent = _uiState.value.streamingContent.trim()
        val snapThought = _uiState.value.streamingThought.trim()
        val sid = activeStreamSessionId ?: _activeSessionId.value
        val pid = activeStreamParentId
        val provName = activeStreamProviderName
        val modelName = activeStreamModelName
        val speaker = activeStreamSpeakerName

        if (!sid.isNullOrBlank()) {
            synchronized(offlineQueue) { offlineQueue.remove(sid) }
            synchronized(pendingUrlQueue) { pendingUrlQueue.remove(sid) }
        }
        activeAgentTaskId?.let { tid ->
            CelliumAgentTaskService.finishTask(appContext, tid, status = "failed", finalNote = "Stopped by user")
            activeAgentTaskId = null
        }

        streamJob?.cancel()
        streamJob = null
        _streamingParentId.value = null
        llmClient.cancelActiveRequests()

        _uiState.value = _uiState.value.copy(
            isStreaming = false,
            sendingSessions = if (!sid.isNullOrBlank()) _uiState.value.sendingSessions - sid else emptySet(),
            offlineQueuedSessions = currentOfflineQueuedSessionIds(),
            streamingContent = "",
            streamingThought = "",
            streamingParentMessageId = null,
            retryStatusText = "",
        )

        viewModelScope.launch(Dispatchers.IO) {
            onDeviceEngine.cancelGgufGeneration()
            if (!sid.isNullOrBlank() && (snapContent.isNotEmpty() || snapThought.isNotEmpty())) {
                val partialId = UUID.randomUUID().toString()
                val text = snapContent.ifBlank { "(Stopped during thinking)" }
                dao.upsertMessage(
                    MessageEntity(
                        id = partialId,
                        sessionId = sid,
                        parentId = pid,
                        role = "assistant",
                        speakerLabel = speaker,
                        content = text,
                        thought = snapThought,
                        mood = MoodDetector.detectMood(text),
                        providerName = provName,
                        modelName = modelName,
                        tokenEstimate = ProviderPresets.estimateTokens(text + snapThought),
                    )
                )
                _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to partialId)
                refreshSessionStats(sid)
            }
        }
    }

    // ── Agent Mode Shizuku Execution ─────────────────────────────────────

    fun approvePendingAgentCommand(editedCommand: String) {
        val pending = _uiState.value.pendingGuard ?: return
        val reassessment = CommandGuard.assess(editedCommand)
        if (reassessment.tier == CommandSafetyTier.BLOCKED) {
            _uiState.value = _uiState.value.copy(
                pendingGuard = pending.copy(assessment = reassessment),
                errorMessage = reassessment.reason,
            )
            return
        }
        _uiState.value = _uiState.value.copy(pendingGuard = null)
        soundEngine.playPop()
        viewModelScope.launch {
            executeAgentCommand(pending.sessionId, pending.sourceMessageId, reassessment.command)
        }
    }

    fun denyPendingAgentCommand() {
        val pending = _uiState.value.pendingGuard ?: return
        _uiState.value = _uiState.value.copy(pendingGuard = null)
        soundEngine.playClick()
        viewModelScope.launch {
            val status = if (pending.assessment.tier == CommandSafetyTier.BLOCKED) "blocked" else "denied"
            val toolMsgId = UUID.randomUUID().toString()
            dao.upsertMessage(
                MessageEntity(
                    id = toolMsgId,
                    sessionId = pending.sessionId,
                    parentId = pending.sourceMessageId,
                    role = "tool",
                    content = if (status == "blocked") "Command blocked by Command Guard." else "Command denied by user.",
                    toolCommand = pending.assessment.command,
                    toolOutput = pending.assessment.reason,
                    toolStatus = status,
                )
            )
            _selectedLeafBySession.value = _selectedLeafBySession.value + (pending.sessionId to toolMsgId)
        }
    }

    private suspend fun executeAgentCommand(sessionId: String, parentId: String, command: String) {
        val shizukuConnected = _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_SHELL ||
            _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_ROOT ||
            shizukuBridge.isConnected()
        val privileged = needsPrivilegedShell(command)
        val useShizuku = shizukuConnected || privileged
        val runnerName = if (useShizuku) "Shizuku" else "Local Shell"
        val res = if (useShizuku) {
            if (!shizukuConnected) {
                Result.failure(IllegalStateException("This command needs Shizuku. Connect it in Settings → Shizuku."))
            } else {
                shizukuBridge.runCommand(command, timeoutSec = 20)
            }
        } else {
            shizukuBridge.runLocalShellCommand(command, resolveLocalWorkspaceDir(), timeoutSec = 20)
        }
        val output = res.getOrElse { "Error: ${it.localizedMessage}" }
        val toolMsgId = UUID.randomUUID().toString()
        val toolEntity = MessageEntity(
            id = toolMsgId,
            sessionId = sessionId,
            parentId = parentId,
            role = "tool",
            content = "$runnerName executed `$command`.",
            toolCommand = command,
            toolOutput = output.take(8000),
            toolStatus = "approved",
            providerName = runnerName,
        )
        dao.upsertMessage(toolEntity)
        _selectedLeafBySession.value = _selectedLeafBySession.value + (sessionId to toolMsgId)
        refreshSessionStats(sessionId)

        val all = dao.getMessagesForSessionOnce(sessionId)
        val path = ChatTreeHelper.buildAncestorPath(all, toolMsgId)
        val recentToolChainCount = path.takeLastWhile { it.role == "tool" || it.role == "assistant" }.count { it.role == "tool" }
        val continuationPrompt = if (recentToolChainCount < 16) {
            "Continue your autonomous Antigravity agent execution loop using the $runnerName output above. Update your [AGENT_PLAN] progress if present, and if another verification, read, edit, app action, or build step is needed, emit the next [SHIZUKU_RUN] or [DEVICE_ACTION] block immediately. Do NOT give a final summary until all tasks are fully complete and verified."
        } else {
            "Summarize all $runnerName steps and outputs above clearly and concisely for the user."
        }
        runAssistantGeneration(
            sessionId = sessionId,
            parentMessageId = toolMsgId,
            historyBeforePrompt = path,
            promptText = continuationPrompt,
            attachmentBitmaps = emptyList(),
            attachedFile = null,
        )
    }

    // ── Live Voice Mode & Floating Assistant Reply ───────────────────────

    fun cancelLiveStream() {
        liveStreamJob?.cancel()
        liveStreamJob = null
        llmClient.cancelActiveRequests()
    }

    private fun detectUserEndCallIntent(transcript: String): Boolean {
        val lower = transcript.lowercase()
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (lower.isBlank()) return false
        val exactPhrases = listOf(
            "end the call",
            "end call",
            "end this call",
            "hang up",
            "hang up the call",
            "close live mode",
            "exit live mode",
            "stop live mode",
            "leave live mode",
            "quit live mode",
            "turn off live mode",
            "shut down live mode",
            "end live mode",
            "end live call",
            "close the call",
            "disconnect the call",
            "disconnect call",
            "bye hang up",
            "goodbye hang up",
            "goodbye end the call",
            "bye end the call",
        )
        return exactPhrases.any { lower == it || lower.contains(it) }
    }

    private fun sanitizeLiveVoiceReply(raw: String): String {
        var cleaned = raw
            .replace(Regex("\\[END_CALL]", RegexOption.IGNORE_CASE), "")
            .replace("\r\n", "\n")
        // Replace markdown links [label](url) with readable text
        cleaned = cleaned.replace(Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)")) { m ->
            val label = m.groupValues[1].trim()
            val url = m.groupValues[2].trim()
            if (label.startsWith("http", ignoreCase = true) || label.isBlank()) {
                url.removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore("/")
            } else {
                label
            }
        }
        // Strip fenced code blocks markers & inline backticks
        cleaned = cleaned.replace(Regex("```[a-zA-Z0-9_-]*\\n?"), "")
        cleaned = cleaned.replace("`", "")
        // Strip bold / italic / strikethrough markdown markers
        cleaned = cleaned.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
        cleaned = cleaned.replace(Regex("__(.+?)__"), "$1")
        cleaned = cleaned.replace(Regex("~~(.+?)~~"), "$1")
        cleaned = cleaned.replace(Regex("(?<!\\w)\\*([^*\n]+?)\\*(?!\\w)"), "$1")
        cleaned = cleaned.replace(Regex("(?<!\\w)_([^_\n]+?)_(?!\\w)"), "$1")
        // Strip headings, bullets, numbered list markers, and collapse paragraph walls into smooth spoken lines
        val rawLines = cleaned.split('\n').mapNotNull { line ->
            val stripped = line.trim()
                .replace(Regex("^#{1,6}\\s+"), "")
                .replace(Regex("^[-*•+]\\s+"), "")
                .replace(Regex("^\\d+[.)]\\s+"), "")
                .replace(Regex("^>\\s*"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            stripped.takeIf { it.isNotEmpty() }
        }
        // Cap strictly at 50 lines max so Live Mode never overflows past the screen
        val cappedLines = rawLines.take(50)
        val joined = cappedLines.joinToString(" ")
        return if (joined.length > 2400) {
            joined.take(2397).substringBeforeLast(' ', joined.take(2397)) + "..."
        } else {
            joined
        }
    }

    fun streamLiveReply(
        transcript: String,
        screenBitmap: Bitmap? = null,
        isRetry: Boolean = false,
        onStageChanged: (String) -> Unit = {},
        onDelta: (String) -> Unit,
        onMoodChanged: (String) -> Unit = {},
        onEndCallRequested: () -> Unit = {},
        onSwitchToFloating: () -> Unit = {},
        onComplete: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val cleanTranscript = transcript.trim()
        if (cleanTranscript.isEmpty()) return
        val prov = _uiState.value.activeProvider ?: ProviderPresets.defaultProfiles().first()
        val prefs = preferences.value
        val persona = _uiState.value.resolvedPersona
        val ctxCfg = prefs.contextModify
        val shizukuReady = shizukuBridge.isConnected()
        val systemPrompt = llmClient.buildSystemPrompt(
            persona = persona,
            memories = _uiState.value.memories,
            agentModeEnabled = false,
            shizukuConnected = shizukuReady,
            moodMethod = prefs.moodMethod,
            contextConfig = ContextModifyConfig(
                includePersona = true,
                includeMemories = true,
                includeIllumeInstructions = false,
                includeAgentInstructions = false,
                includeMoodInstructions = prefs.moodMethod == "inline_tag",
            ),
            includeDeviceActions = true,
            extraInstruction = "[Live Voice Mode] Output PURE SPOKEN PLAIN TEXT ONLY. NEVER format text with markdown: zero **bold**, zero *italics*, zero backticks, zero # headings, zero bullet points, zero numbered lists, and zero paragraph breaks. Keep responses as short and conversational as possible (1 to 3 quick spoken sentences by default) unless the user specifically asks for a longer explanation, and NEVER exceed 50 lines. Remember the conversation history and active persona. If the user asks you to look at another app, interact with their screen, or float over other apps, say a brief friendly handoff line and append [ACTION:SWITCH_TO_FLOATING] at the very end. If the user asks to end the call, hang up, stop, or close Live Mode, say a brief friendly goodbye and append [END_CALL] at the very end.",
        )

        // Cancel any previous in-flight live request so Pollinations Classic API never throws HTTP 429 overlap
        liveStreamJob?.cancel()
        liveStreamJob = viewModelScope.launch {
            val sb = StringBuilder()
            val startMs = System.currentTimeMillis()
            try {
                onStageChanged("Thinking...")
                val sid = ensureActiveSession("Live · ${persona.name}")
                val allBefore = dao.getMessagesForSessionOnce(sid)
                val currentLeafId = _selectedLeafBySession.value[sid]
                    ?: dao.getSession(sid)?.activeLeafId?.takeIf { it.isNotBlank() }
                    ?: allBefore.lastOrNull()?.id

                val existingLeafMsg = allBefore.firstOrNull { it.id == currentLeafId }
                val reuseExistingUserMsg = isRetry &&
                    existingLeafMsg != null &&
                    existingLeafMsg.role == "user" &&
                    existingLeafMsg.content == cleanTranscript

                val ancestorHistory: List<MessageEntity>
                val userMsgId: String
                if (reuseExistingUserMsg && existingLeafMsg != null) {
                    userMsgId = existingLeafMsg.id
                    ancestorHistory = sliceHistoryFromLatestCompact(
                        ChatTreeHelper.buildAncestorPath(allBefore, existingLeafMsg.parentId)
                    )
                } else {
                    ancestorHistory = sliceHistoryFromLatestCompact(
                        ChatTreeHelper.buildAncestorPath(allBefore, currentLeafId)
                    )
                    val savedAttachmentPath = if (screenBitmap != null) {
                        withContext(Dispatchers.IO) { saveAttachmentLocally(screenBitmap) }
                    } else ""
                    userMsgId = UUID.randomUUID().toString()
                    dao.upsertMessage(
                        MessageEntity(
                            id = userMsgId,
                            sessionId = sid,
                            parentId = currentLeafId,
                            role = "user",
                            content = cleanTranscript,
                            attachmentPath = savedAttachmentPath,
                            tokenEstimate = ProviderPresets.estimateTokens(cleanTranscript),
                        )
                    )
                    _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to userMsgId)
                    refreshSessionStats(sid)
                }

                dao.incrementProviderUsage(prov.id)
                val isUnlimitedLiveRetries = prov.protocol != "on_device" && prefs.maxAutoRetries < 0
                val maxRetries = if (prov.protocol == "on_device") 0 else if (isUnlimitedLiveRetries) Int.MAX_VALUE else prefs.maxAutoRetries.coerceIn(0, 999)
                val liveRetryMaxLabel = if (isUnlimitedLiveRetries) "unlimited" else maxRetries.toString()

                suspend fun runLivePass(passPrompt: String, passBmp: Bitmap?): String {
                    var attempt = 0
                    while (true) {
                        sb.clear()
                        try {
                            val flow = if (prov.protocol == "on_device") {
                                onDeviceEngine.streamReply(
                                    systemPrompt = systemPrompt,
                                    history = ancestorHistory,
                                    userPrompt = passPrompt,
                                    historyLimit = ctxCfg.historyLimit,
                                )
                            } else {
                                llmClient.streamChat(
                                    provider = prov,
                                    systemPrompt = systemPrompt,
                                    history = ancestorHistory,
                                    userPrompt = passPrompt,
                                    imageBitmap = passBmp,
                                    historyLimit = ctxCfg.historyLimit,
                                )
                            }
                            flow.collect { chunk ->
                                if (chunk.contentDelta.isNotEmpty()) {
                                    sb.append(chunk.contentDelta)
                                    val (_, clean) = ProviderPresets.parseThoughts(sb.toString())
                                    val (tagMood, bodyNoMood) = MoodDetector.extractInlineMoodTag(clean)
                                    if (tagMood != null) onMoodChanged(tagMood)
                                    onDelta(sanitizeLiveVoiceReply(bodyNoMood))
                                }
                            }
                            return sb.toString()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val retryable = prov.protocol != "on_device" && UniversalLlmClient.isRetryableError(e)
                            if (!retryable || (!isUnlimitedLiveRetries && attempt >= maxRetries)) throw e
                            attempt++
                            onStageChanged("Busy - retrying ($attempt/$liveRetryMaxLabel)...")
                            delay((1300L * attempt).coerceAtMost(5000L))
                        }
                    }
                }

                var rawOut = runLivePass(cleanTranscript, screenBitmap)
                var (_, finalClean) = ProviderPresets.parseThoughts(rawOut)
                var (tagMood, finalBody) = MoodDetector.extractInlineMoodTag(finalClean)
                var out = finalBody.ifBlank { finalClean.ifBlank { rawOut.trim() } }

                // Quiet autonomous [DEVICE_ACTION] / [WEB_SEARCH] loop before speaking
                val toolResults = StringBuilder()
                var round = 0
                while (round < 2) {
                    val actionPayloads = AndroidDeviceActions.extractActionPayloads(out)
                    val (webQuery, _) = UniversalLlmClient.extractWebSearchQuery(out)
                    if (actionPayloads.isEmpty() && webQuery.isNullOrBlank()) break
                    round++
                    if (actionPayloads.isNotEmpty()) {
                        onStageChanged("Running action...")
                        for (payload in actionPayloads.take(3)) {
                            val res = AndroidDeviceActions.executePayload(
                                context = appContext,
                                rawPayload = payload,
                                webTools = webTools,
                                shizukuBridge = shizukuBridge,
                            )
                            toolResults.append("[Device Action (${res.action}): ${if (res.success) "OK" else "FAILED"}] ${res.output}\n")
                        }
                    }
                    if (!webQuery.isNullOrBlank()) {
                        onStageChanged("Searching web...")
                        val searchRes = webTools.searchWeb(webQuery, maxResults = 4)
                        val block = searchRes.fold(
                            onSuccess = { items ->
                                if (items.isEmpty()) "No web results for $webQuery."
                                else items.joinToString("\n") { "${it.title}: ${it.snippet}" }
                            },
                            onFailure = { "Web search error: ${it.localizedMessage}" },
                        )
                        toolResults.append("[Web Search \"$webQuery\"]\n$block\n")
                    }
                    onStageChanged("Thinking...")
                    val followPrompt = buildString {
                        append(cleanTranscript)
                        append("\n\n")
                        append(toolResults.toString())
                        append("Reply in 1 to 3 natural spoken sentences using the live results above. Do NOT emit another [DEVICE_ACTION] or [WEB_SEARCH] tag.")
                    }
                    rawOut = runLivePass(followPrompt, null)
                    val parsed = ProviderPresets.parseThoughts(rawOut)
                    finalClean = parsed.second
                    val moodSplit = MoodDetector.extractInlineMoodTag(finalClean)
                    tagMood = moodSplit.first
                    finalBody = moodSplit.second
                    out = finalBody.ifBlank { finalClean.ifBlank { rawOut.trim() } }
                }

                val switchToFloatingTagged = out.contains("[ACTION:SWITCH_TO_FLOATING]", ignoreCase = true) ||
                    rawOut.contains("[ACTION:SWITCH_TO_FLOATING]", ignoreCase = true)
                val endCallTagged = !switchToFloatingTagged && (
                    out.contains("[END_CALL]", ignoreCase = true) ||
                        rawOut.contains("[END_CALL]", ignoreCase = true) ||
                        detectUserEndCallIntent(cleanTranscript)
                    )

                out = sanitizeLiveVoiceReply(
                    UniversalLlmClient.sanitizeVisibleReply(
                        out.replace(Regex("""\[ACTION:SWITCH_TO_FLOATING]""", RegexOption.IGNORE_CASE), "")
                    )
                ).ifBlank {
                    when {
                        switchToFloatingTagged -> "Switching to Floating Cel so I can help right on your screen!"
                        endCallTagged -> "Alright, talk to you soon!"
                        else -> "Done!"
                    }
                }

                val mood = tagMood ?: MoodDetector.detectMood(out)
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val estTokens = ProviderPresets.estimateTokens(out)

                val assistantMsgId = UUID.randomUUID().toString()
                val assistantEntity = MessageEntity(
                    id = assistantMsgId,
                    sessionId = sid,
                    parentId = userMsgId,
                    role = "assistant",
                    speakerLabel = persona.name,
                    content = out,
                    mood = mood,
                    providerName = prov.name,
                    modelName = prov.selectedModel,
                    tokenEstimate = estTokens,
                    latencyMs = latency,
                )
                dao.upsertMessage(assistantEntity)
                _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to assistantMsgId)
                refreshSessionStats(sid)

                onMoodChanged(mood)
                if (switchToFloatingTagged) {
                    onSwitchToFloating()
                } else if (endCallTagged) {
                    onEndCallRequested()
                }
                onComplete(out)

                val isKeylessPollinations = prov.id == ProviderPresets.ID_POLLINATIONS_FREE && prov.apiKey.isBlank()
                if (prefs.moodMethod == "background_ai" && prov.protocol != "on_device" && !isKeylessPollinations) {
                    viewModelScope.launch {
                        val refined = llmClient.classifyMoodFast(prov, out)
                        if (!refined.isNullOrBlank()) {
                            onMoodChanged(refined)
                            dao.upsertMessage(assistantEntity.copy(mood = refined))
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Live Mode error with ${prov.name}")
            }
        }
    }

    // ── Providers, Personas, Memories, Templates, Local Models & Illume ──

    suspend fun saveProviderProfile(profile: ProviderProfileEntity) {
        dao.upsertProvider(profile.copy(updatedAtMs = System.currentTimeMillis()))
        scheduleBackgroundCloudSync()
    }

    suspend fun fetchLiveModels(profile: ProviderProfileEntity): Result<List<String>> {
        val res = llmClient.fetchModels(profile)
        res.onSuccess { rawList ->
            var list = rawList.distinct()
            if (list.isNotEmpty()) {
                val selected = profile.selectedModel.trim()
                var working: List<String> = emptyList()
                val isLocal = profile.baseUrl.contains("127.0.0.1") || profile.baseUrl.contains("localhost")
                val canProbe = profile.protocol != "on_device" && profile.protocol != "anthropic" && !isLocal
                if (canProbe) {
                    val hinted = buildList {
                        if (selected.isNotBlank() && selected in list) add(selected)
                        val hints = listOf("fast", "flash", "mini", "lite", "turbo", "free", "chat", "instruct", "70b", "8b")
                        list.filter { m -> hints.any { m.lowercase().contains(it) } }.forEach { add(it) }
                        list.forEach { add(it) }
                    }.distinct()
                    val probePool = if (profile.id == ProviderPresets.ID_POLLINATIONS_FREE) list else hinted.take(24)
                    working = llmClient.probeWorkingModels(profile, probePool).getOrElse { emptyList() }
                    if (working.isNotEmpty()) list = (working + list).distinct()
                }
                val chosenModel = when {
                    selected.isNotBlank() && selected in list && (working.isEmpty() || selected in working) -> selected
                    working.isNotEmpty() -> working.first()
                    selected.isNotBlank() && selected in list -> selected
                    !profile.requiresKey -> list.first()
                    // When auto-probing failed to find a working candidate, still let the user pick manually.
                    else -> ""
                }
                val discoveredLevels = UniversalLlmClient
                    .discoverThinkingLevels(profile.protocol, profile.baseUrl, chosenModel)
                    .joinToString(",")
                dao.upsertProvider(
                    profile.copy(
                        cachedModelsJson = ProviderPresets.encodeModels(list),
                        selectedModel = chosenModel,
                        supportedThinkingLevels = discoveredLevels,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                )
                scheduleBackgroundCloudSync()
                if (working.isNotEmpty()) {
                    showBanner("Live ping OK: ${working.size} working model(s) · picked ${chosenModel.ifBlank { working.first() }}")
                }
            }
        }
        return res
    }

    fun addCustomProvider(name: String, baseUrl: String, apiKey: String, model: String, protocol: String) {
        soundEngine.playPop()
        viewModelScope.launch {
            val id = "custom_${System.currentTimeMillis()}"
            dao.upsertProvider(
                ProviderProfileEntity(
                    id = id,
                    name = name.trim().ifBlank { "Custom Provider" },
                    badge = "router",
                    protocol = protocol,
                    baseUrl = baseUrl.trim(),
                    apiKey = apiKey.trim(),
                    selectedModel = model.trim(),
                    cachedModelsJson = if (model.isNotBlank()) ProviderPresets.encodeModels(listOf(model.trim())) else "[]",
                    requiresKey = apiKey.isNotBlank(),
                    isCustom = true,
                )
            )
            prefsStore.updateActiveProviderId(id)
            scheduleBackgroundCloudSync()
            showBanner("Added provider: $name")
        }
    }

    fun deleteCustomProvider(id: String) {
        viewModelScope.launch {
            dao.deleteProvider(id)
            if (preferences.value.activeProviderId == id) {
                prefsStore.updateActiveProviderId(ProviderPresets.ID_POLLINATIONS_FREE)
            }
        }
    }

    fun savePersona(
        existingId: String? = null,
        name: String,
        iconKey: String,
        tagline: String,
        systemPrompt: String,
        accentHex: String = "#A855F7",
    ) {
        soundEngine.playPop()
        viewModelScope.launch {
            val id = existingId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            dao.upsertPersona(
                CustomPersonaEntity(
                    id = id,
                    name = name.trim().ifBlank { "Persona" },
                    iconKey = iconKey.trim().ifBlank { "sparkle" },
                    tagline = tagline.trim(),
                    systemPrompt = systemPrompt.trim(),
                    accentHex = accentHex.ifBlank { "#A855F7" },
                )
            )
            scheduleBackgroundCloudSync()
            showBanner(if (existingId != null) "Updated persona: $name" else "Saved persona: $name")
        }
    }

    fun addCustomPersona(name: String, iconKey: String, tagline: String, systemPrompt: String, accentHex: String = "#A855F7") {
        savePersona(null, name, iconKey, tagline, systemPrompt, accentHex)
    }

    fun deleteCustomPersona(id: String) {
        soundEngine.playClick()
        viewModelScope.launch {
            dao.deletePersona(id)
            val remaining = dao.getAllPersonasOnce()
            if (_uiState.value.activePersonaId == id && remaining.isNotEmpty()) {
                selectPersona(remaining.first().id)
            }
            scheduleBackgroundCloudSync()
        }
    }

    fun restoreDefaultPersonas() {
        soundEngine.playPop()
        viewModelScope.launch(Dispatchers.IO) {
            BuiltInPersonas.ALL.forEachIndexed { idx, p ->
                dao.upsertPersona(
                    CustomPersonaEntity(
                        id = p.id,
                        name = p.name,
                        iconKey = p.iconKey,
                        tagline = p.tagline,
                        systemPrompt = p.systemPrompt,
                        accentHex = p.accentHex,
                        createdAtMs = 1_700_000_000_000L + idx * 1000L,
                    )
                )
            }
            withContext(Dispatchers.Main) {
                showBanner("Restored all 8 default personas.")
            }
        }
    }

    fun addMemory(title: String, content: String) {
        soundEngine.playPop()
        viewModelScope.launch {
            dao.upsertMemory(MemoryEntity(UUID.randomUUID().toString(), title.trim(), content.trim()))
            scheduleBackgroundCloudSync()
            showBanner("Memory saved locally.")
        }
    }

    fun toggleMemory(memory: MemoryEntity) {
        viewModelScope.launch { dao.upsertMemory(memory.copy(enabled = !memory.enabled)) }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch { dao.deleteMemory(id) }
    }

    fun savePromptTemplate(existingId: String? = null, slashTrigger: String, title: String, body: String) {
        soundEngine.playPop()
        val normalized = if (existingId == ProviderPresets.ID_COMPACT_TEMPLATE) {
            "/compact"
        } else {
            slashTrigger.trim().let { if (it.startsWith("/")) it else "/$it" }
        }
        viewModelScope.launch {
            dao.upsertPromptTemplate(
                PromptTemplateEntity(
                    id = existingId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                    slashKey = normalized,
                    title = title.trim().ifBlank { normalized },
                    promptBody = body.trim(),
                )
            )
            scheduleBackgroundCloudSync()
            showBanner("Saved command $normalized")
        }
    }

    fun addPromptTemplate(slashTrigger: String, title: String, body: String) {
        savePromptTemplate(null, slashTrigger, title, body)
    }

    fun deletePromptTemplate(id: String) {
        if (id == ProviderPresets.ID_COMPACT_TEMPLATE) {
            showBanner("/compact is a built-in command and cannot be removed (you can edit its prompt).")
            return
        }
        viewModelScope.launch { dao.deletePromptTemplate(id) }
    }

    fun readAttachedTextFile(
        uri: Uri,
        onLoaded: (AttachedTextFile) -> Unit,
        onArchiveNeedsAgentMode: ((AttachedTextFile) -> Unit)? = null,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val wsDir = if (preferences.value.agentModeEnabled) resolveLocalWorkspaceDir() else null
                val doc = DocumentExtractor.inspectAndExtract(appContext, uri, wsDir)
                require(doc.extractedText.isNotBlank() || doc.rawBase64.isNotBlank()) {
                    "Selected file appears empty or unreadable."
                }
                AttachedTextFile(
                    fileName = doc.fileName,
                    content = doc.extractedText,
                    mimeType = doc.mimeType,
                    rawBase64 = doc.rawBase64,
                    supportsNativeInlineData = doc.supportsNativeInlineData,
                    isArchive = doc.isArchive,
                    localPath = doc.savedLocalPath,
                )
            }
            withContext(Dispatchers.Main) {
                result.onSuccess { file ->
                    soundEngine.playPop()
                    if (file.isArchive && !preferences.value.agentModeEnabled && onArchiveNeedsAgentMode != null) {
                        onArchiveNeedsAgentMode(file)
                    } else {
                        onLoaded(file)
                    }
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
                }
            }
        }
    }

    fun enableAgentModeAndAttachArchive(
        archiveFile: AttachedTextFile,
        onAttached: (AttachedTextFile) -> Unit,
    ) {
        soundEngine.playToggle(true)
        viewModelScope.launch {
            prefsStore.updateAgentMode(true)
            withContext(Dispatchers.IO) {
                val src = archiveFile.localPath.takeIf { it.isNotBlank() }?.let { File(it) }
                if (src != null && src.exists()) {
                    runCatching {
                        val wsFiles = File(resolveLocalWorkspaceDir(), "files").apply { mkdirs() }
                        src.copyTo(File(wsFiles, src.name), overwrite = true)
                    }
                }
            }
            onAttached(archiveFile)
            showBanner("Agent Mode enabled - ${archiveFile.fileName} is ready for autonomous extraction.")
        }
    }

    fun importVideoAttachment(
        uri: Uri,
        onLoaded: (VideoProcessor.AttachedVideo) -> Unit,
        onUpdated: (VideoProcessor.AttachedVideo) -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val wsDir = if (preferences.value.agentModeEnabled) resolveLocalWorkspaceDir() else null
            val res = VideoProcessor.importAndAnalyzeVideo(appContext, uri, wsDir)
            withContext(Dispatchers.Main) {
                res.onSuccess { video ->
                    soundEngine.playPop()
                    val initial = video.copy(transcriptNote = "Transcribing video audio track...")
                    onLoaded(initial)
                    viewModelScope.launch(Dispatchers.IO) {
                        val wavBytes = VideoProcessor.extractAudioWav16k(video.localPath)
                        val updatedVideo = if (wavBytes == null || wavBytes.isEmpty()) {
                            video.copy(transcriptNote = "No spoken audio track found; visual frames extracted.")
                        } else {
                            val prefs = preferences.value
                            val sttRes = sttEngine.transcribeWavExternal(
                                engineId = prefs.sttEngine,
                                apiKey = resolveSttApiKey(prefs.sttEngine),
                                modelOverride = prefs.sttModel,
                                wavBytes = wavBytes,
                            )
                            sttRes.fold(
                                onSuccess = { txt ->
                                    if (txt.isNotBlank()) {
                                        video.copy(transcript = txt, transcriptNote = "Audio transcribed")
                                    } else {
                                        video.copy(transcriptNote = "No clear speech detected; keyframes extracted.")
                                    }
                                },
                                onFailure = { err ->
                                    video.copy(transcriptNote = err.localizedMessage ?: "Audio transcription skipped; keyframes ready.")
                                },
                            )
                        }
                        withContext(Dispatchers.Main) {
                            onUpdated(updatedVideo)
                        }
                    }
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        errorMessage = err.localizedMessage ?: "Failed importing video.",
                    )
                }
            }
        }
    }

    fun importKaggleJsonUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = runCatching {
                appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.getOrDefault("")
            val parsed = kaggleEngine.saveCredentialsFromJson(raw)
            withContext(Dispatchers.Main) {
                parsed.onSuccess { (username, key) ->
                    viewModelScope.launch {
                        prefsStore.updateKaggleConfig(
                            username = username,
                            key = key,
                            slug = preferences.value.kaggleKernelSlug.ifBlank { KaggleImageEngine.DEFAULT_KERNEL_SLUG },
                            modelId = preferences.value.kaggleHfModel,
                        )
                        prefsStore.updateImagineConfig(
                            provider = "kaggle",
                            model = preferences.value.kagglePreset,
                            apiKey = preferences.value.imagineApiKey,
                            customUrl = preferences.value.imagineCustomUrl,
                        )
                        val (_, statusMsg) = kaggleEngine.validateCredentials(username, key)
                        _uiState.value = _uiState.value.copy(kaggleTestResult = statusMsg)
                        refreshKaggleCache()
                    }
                    soundEngine.playPop()
                    scheduleBackgroundCloudSync()
                    showBanner("Imported kaggle.json for @$username")
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
                }
            }
        }
    }

    fun saveKaggleCredentials(
        username: String,
        apiKey: String,
        hfToken: String? = null,
        civitaiToken: String? = null,
    ) {
        secureKaggleStore.saveCredentials(username, apiKey)
        if (hfToken != null) secureKaggleStore.saveHfToken(hfToken)
        if (civitaiToken != null) secureKaggleStore.saveCivitaiToken(civitaiToken)
        viewModelScope.launch {
            prefsStore.updateKaggleConfig(
                username = username.trim(),
                key = apiKey.trim(),
                slug = preferences.value.kaggleKernelSlug.ifBlank { KaggleImageEngine.DEFAULT_KERNEL_SLUG },
                modelId = preferences.value.kaggleHfModel,
            )
            scheduleBackgroundCloudSync()
        }
    }

    fun signInKaggleAccount(context: Context, onDone: (Result<String>) -> Unit = {}) {
        soundEngine.playClick()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(kaggleTestResult = "Opening Kaggle sign-in...")
            val res = KaggleOAuthClient().authorize(context)
            res.onSuccess { tokens ->
                kaggleEngine.saveOAuthTokens(tokens.username, tokens.refreshToken, tokens.accessToken, tokens.expiresInSeconds)
                runCatching { KolabStore(appContext).saveOAuth(tokens.username, tokens.refreshToken) }
                prefsStore.updateKaggleConfig(
                    username = tokens.username,
                    key = preferences.value.kaggleKey,
                    slug = preferences.value.kaggleKernelSlug,
                    modelId = preferences.value.kaggleHfModel,
                )
                scheduleBackgroundCloudSync()
                val (_, msg) = kaggleEngine.validateConnection(preferences.value)
                _uiState.value = _uiState.value.copy(kaggleTestResult = msg)
                showBanner("Signed in with Kaggle as @${tokens.username}. Image GPU is ready.")
                onDone(Result.success(tokens.username))
            }.onFailure { err ->
                val msg = "❌ Kaggle sign-in failed: ${err.localizedMessage ?: "unknown error"}"
                _uiState.value = _uiState.value.copy(kaggleTestResult = msg)
                showSettingsFeedback(msg, isError = true)
                onDone(Result.failure(err))
            }
        }
    }

    fun testKaggleConnection() {
        soundEngine.playClick()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(kaggleTestResult = "Testing Kaggle API...")
            val (ok, msg) = kaggleEngine.validateConnection(preferences.value)
            _uiState.value = _uiState.value.copy(kaggleTestResult = msg)
            showSettingsFeedback(msg, isError = !ok)
            if (ok) refreshKaggleCache()
        }
    }

    fun refreshKaggleCache() {
        viewModelScope.launch {
            val res = kaggleEngine.refreshCacheMap(preferences.value)
            res.onSuccess { map ->
                _uiState.value = _uiState.value.copy(kaggleCacheStatusMap = map)
                prefsStore.updateKaggleFullSettings(cacheMapJson = kaggleEngine.encodeCacheMap(map))
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(kaggleCacheStatusText = err.localizedMessage ?: "Cache check failed")
            }
        }
    }

    fun buildKaggleCache(presetLabel: String) {
        if (_uiState.value.kaggleCacheBusyPreset != null) return
        soundEngine.playPop()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                kaggleCacheBusyPreset = presetLabel,
                kaggleCacheStatusText = "Starting CPU-only cloud cache builder...",
            )
            val res = kaggleEngine.buildCloudCacheForPreset(
                prefs = preferences.value,
                presetLabel = presetLabel,
                onStatus = { st ->
                    _uiState.value = _uiState.value.copy(kaggleCacheStatusText = st)
                },
            )
            res.onSuccess { entry ->
                val updated = _uiState.value.kaggleCacheStatusMap + (presetLabel to entry)
                _uiState.value = _uiState.value.copy(
                    kaggleCacheBusyPreset = null,
                    kaggleCacheStatusText = "Cached $presetLabel (${String.format("%.2f", entry.bytes / 1_073_741_824.0)} GB)",
                    kaggleCacheStatusMap = updated,
                )
                prefsStore.updateKaggleFullSettings(cacheMapJson = kaggleEngine.encodeCacheMap(updated))
                showBanner("Cloud cache ready for $presetLabel")
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    kaggleCacheBusyPreset = null,
                    kaggleCacheStatusText = err.localizedMessage ?: "Cache build failed",
                    errorMessage = err.localizedMessage,
                )
            }
        }
    }

    fun deleteKaggleCache(presetLabel: String) {
        soundEngine.playClick()
        viewModelScope.launch {
            val slug = KaggleImageEngine.presetSlug(presetLabel)
            val res = kaggleEngine.deleteCacheDataset(preferences.value, slug)
            res.onSuccess {
                val updated = _uiState.value.kaggleCacheStatusMap + (
                    presetLabel to KaggleImageEngine.CacheEntry(slug = slug, exists = false, healthy = false)
                )
                _uiState.value = _uiState.value.copy(
                    kaggleCacheStatusMap = updated,
                    kaggleCacheStatusText = "Deleted cloud cache $slug",
                )
                prefsStore.updateKaggleFullSettings(cacheMapJson = kaggleEngine.encodeCacheMap(updated))
                showBanner("Deleted cloud cache $slug")
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
            }
        }
    }

    suspend fun enhanceKagglePrompt(rawPrompt: String, useLlm: Boolean): Result<String> {
        if (!useLlm) {
            return Result.success(KaggleImageEngine.enhancePromptLocal(rawPrompt))
        }
        val prefs = preferences.value
        val activeProv = _uiState.value.activeProvider
        return kaggleEngine.enhancePromptWithLlm(
            rawPrompt = rawPrompt,
            provider = activeProv,
            modelOverride = prefs.kaggleEnhancerModel,
        )
    }

    // ── Offline Local Models (Zero-Copy SAF Mount + Free RAM) ────────────

    fun refreshLocalModelsList(rawJsonOverride: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val files = onDeviceEngine.listInstalledModels()
            val registered = prefsStore.decodeRegisteredLocalModels(
                rawJsonOverride ?: preferences.value.registeredLocalModelsJson
            )
            val unified = onDeviceEngine.listAllAvailableModels(registered)
            _uiState.value = _uiState.value.copy(
                installedLocalModels = files,
                registeredLocalModels = unified,
            )
        }
    }

    fun importLocalModel(uri: Uri, onLoadedNavigateToChat: (() -> Unit)? = null) {
        viewModelScope.launch {
            val res = onDeviceEngine.mountOrImportModelFromUri(uri)
            res.onSuccess { item ->
                // Persist in registered models list so it NEVER disappears after app restart!
                val current = prefsStore.decodeRegisteredLocalModels(preferences.value.registeredLocalModelsJson)
                    .filterNot { it.uriOrPath == item.uriOrPath }
                val updated = listOf(item) + current
                prefsStore.updateRegisteredLocalModelsJson(prefsStore.encodeRegisteredLocalModels(updated))
                refreshLocalModelsList(prefsStore.encodeRegisteredLocalModels(updated))
                loadLocalModel(item, onLoadedNavigateToChat)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
            }
        }
    }

    fun downloadCuratedLocalModel(model: CuratedLocalModel, onLoadedNavigateToChat: (() -> Unit)? = null) {
        viewModelScope.launch {
            val res = onDeviceEngine.downloadCuratedModel(model)
            res.onSuccess { file ->
                val item = RegisteredLocalModel(
                    uriOrPath = file.absolutePath,
                    displayName = file.name,
                    sizeBytes = file.length(),
                    isContentUri = false,
                )
                refreshLocalModelsList()
                showBanner("Downloaded ${model.name}. Loading...")
                loadLocalModel(item, onLoadedNavigateToChat)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
            }
        }
    }

    fun loadLocalModelFile(file: File, onLoadedNavigateToChat: (() -> Unit)? = null) {
        loadLocalModel(
            RegisteredLocalModel(
                uriOrPath = file.absolutePath,
                displayName = file.name,
                sizeBytes = file.length(),
                isContentUri = false,
            ),
            onLoadedNavigateToChat,
        )
    }

    fun loadLocalModel(item: RegisteredLocalModel, onLoadedNavigateToChat: (() -> Unit)? = null) {
        val st = _uiState.value.localModelStatus
        if (st.loading) return
        if (st.loaded && (st.modelPath == item.uriOrPath || st.modelName == item.displayName)) {
            viewModelScope.launch {
                val onDeviceProv = dao.getProvider(ProviderPresets.ID_ON_DEVICE)
                if (onDeviceProv != null && onDeviceProv.selectedModel != item.displayName) {
                    dao.upsertProvider(onDeviceProv.copy(selectedModel = item.displayName, updatedAtMs = System.currentTimeMillis()))
                }
                prefsStore.updateActiveProviderId(ProviderPresets.ID_ON_DEVICE)
                soundEngine.playPop()
                showBanner("${item.displayName} is already loaded - opening Chat.")
                onLoadedNavigateToChat?.invoke()
            }
            return
        }
        viewModelScope.launch {
            val prefs = preferences.value
            val res = onDeviceEngine.loadModel(
                uriOrPath = item.uriOrPath,
                displayName = item.displayName,
                maxTokens = prefs.contextModify.ggufMaxTokens,
                useGpu = prefs.localUseGpu,
                shizukuAutoGuard = prefs.shizukuAutoGuard,
                ggufConfig = prefs.contextModify,
            )
            res.onSuccess {
                prefsStore.updateLocalModel(item.uriOrPath, item.displayName, prefs.contextModify.ggufMaxTokens, prefs.localUseGpu)
                val onDeviceProv = dao.getProvider(ProviderPresets.ID_ON_DEVICE)
                if (onDeviceProv != null) {
                    dao.upsertProvider(onDeviceProv.copy(selectedModel = item.displayName, updatedAtMs = System.currentTimeMillis()))
                }
                prefsStore.updateActiveProviderId(ProviderPresets.ID_ON_DEVICE)
                soundEngine.playPop()
                showBanner("Loaded offline model: ${item.displayName}")
                onLoadedNavigateToChat?.invoke()
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
            }
        }
    }

    fun unloadLocalModel() {
        onDeviceEngine.unloadModel(stopGuard = true)
        showBanner("Offline model unloaded.")
    }

    fun deleteLocalModel(file: File) {
        deleteLocalModelItem(
            RegisteredLocalModel(
                uriOrPath = file.absolutePath,
                displayName = file.name,
                sizeBytes = file.length(),
                isContentUri = false,
            )
        )
    }

    fun deleteLocalModelItem(item: RegisteredLocalModel) {
        viewModelScope.launch(Dispatchers.IO) {
            onDeviceEngine.deleteLocalModel(item)
            val prefs = preferences.value
            val remaining = prefsStore.decodeRegisteredLocalModels(prefs.registeredLocalModelsJson)
                .filterNot { it.uriOrPath == item.uriOrPath || it.displayName == item.displayName }
            val encoded = prefsStore.encodeRegisteredLocalModels(remaining)
            prefsStore.updateRegisteredLocalModelsJson(encoded)

            val installedFallback = onDeviceEngine.listAllAvailableModels(remaining)
            val nextModel = installedFallback.firstOrNull()
            if (prefs.localModelPath == item.uriOrPath || prefs.localModelName == item.displayName) {
                prefsStore.updateLocalModel(
                    path = nextModel?.uriOrPath.orEmpty(),
                    name = nextModel?.displayName.orEmpty(),
                    maxTokens = prefs.localMaxTokens,
                    useGpu = prefs.localUseGpu,
                )
            }
            val onDeviceProv = dao.getProvider(ProviderPresets.ID_ON_DEVICE)
            if (onDeviceProv != null && (onDeviceProv.selectedModel == item.displayName || installedFallback.isEmpty())) {
                dao.upsertProvider(
                    onDeviceProv.copy(
                        selectedModel = nextModel?.displayName ?: "No local model loaded",
                        updatedAtMs = System.currentTimeMillis(),
                    )
                )
            }
            refreshLocalModelsList(encoded)
        }
    }

    fun freeAllRam() {
        soundEngine.playPop()
        viewModelScope.launch {
            val shizukuConnected = _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_SHELL ||
                _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_ROOT
            val freedMb = onDeviceEngine.reclaimInternalRam(includeShizuku = shizukuConnected)
            val avail = onDeviceEngine.availableDeviceRamMb()
            if (!shizukuConnected) {
                val warn = "Shizuku is NOT connected - only cleared Cellium's own RAM (~${freedMb} MB; ${avail} MB device free). Start & authorize Shizuku in Agent & Shizuku to free your phone's full RAM."
                showSettingsFeedback(warn, isError = true)
            } else {
                val msg = if (freedMb > 0) {
                    "Freed ~${freedMb} MB across device via Shizuku (${avail} MB now free)."
                } else {
                    "Device RAM trimmed & caches cleared via Shizuku (${avail} MB available)."
                }
                showSettingsFeedback(msg, isError = false)
            }
        }
    }

    // ── Illume Artwork Engine ────────────────────────────────────────────

    suspend fun generateArtwork(
        prompt: String,
        negativePrompt: String = "",
        aspectRatio: String = "1:1",
        providerOverride: String? = null,
        modelOverride: String? = null,
    ): Result<ArtworkEntity> {
        val prefs = preferences.value
        val provider = providerOverride ?: prefs.imagineProvider
        if (provider == "kaggle") {
            val sizeLabel = when (aspectRatio) {
                "16:9" -> "1216x832 (16:9)"
                "9:16" -> "832x1216 (9:16)"
                "4:3" -> "1152x896 (4:3)"
                "3:4" -> "896x1152 (3:4)"
                "1:1" -> "1024x1024 (1:1)"
                else -> prefs.kaggleSize
            }
            return generateKaggleBatch(
                prompt = prompt,
                stickyPrompt = prefs.kaggleStickyPrompt,
                negativePrompt = negativePrompt.ifBlank { prefs.kaggleNegativePrompt },
                presetLabel = modelOverride?.takeIf { lbl -> KaggleImageEngine.MODEL_PRESETS.any { it.label == lbl } }
                    ?: prefs.kagglePreset,
                sizeLabel = sizeLabel,
                steps = prefs.kaggleSteps,
                guidance = prefs.kaggleGuidance,
                batch = 1,
                seed = prefs.kaggleSeed,
            ).map { it.first() }
        }
        val model = modelOverride ?: prefs.imagineModel
        _uiState.value = _uiState.value.copy(isGeneratingImage = true, imagineStatusText = "Starting Illume...", errorMessage = null)
        val res = imagineClient.generateImage(
            prompt = prompt,
            negativePrompt = negativePrompt,
            provider = provider,
            model = model,
            aspectRatio = aspectRatio,
            apiKey = prefs.imagineApiKey,
            customUrl = prefs.imagineCustomUrl,
            kaggleUsername = prefs.kaggleUsername,
            kaggleKey = prefs.kaggleKey,
            kaggleKernelSlug = prefs.kaggleKernelSlug,
            onStatusUpdate = { status ->
                _uiState.value = _uiState.value.copy(imagineStatusText = status)
            },
        )
        _uiState.value = _uiState.value.copy(isGeneratingImage = false, imagineStatusText = "")
        return res.map { gen ->
            val entity = ArtworkEntity(
                id = UUID.randomUUID().toString(),
                prompt = prompt,
                negativePrompt = negativePrompt,
                provider = gen.provider,
                model = gen.model,
                aspectRatio = aspectRatio,
                seed = gen.seed,
                localPath = gen.localFile.absolutePath,
            )
            dao.upsertArtwork(entity)
            _uiState.value = _uiState.value.copy(lastGeneratedImagePath = entity.localPath)
            soundEngine.playPop()
            entity
        }
    }

    suspend fun generateKaggleBatch(
        prompt: String,
        stickyPrompt: String = "",
        negativePrompt: String = KaggleImageEngine.DEFAULT_NEGATIVE_PROMPT,
        presetLabel: String = preferences.value.kagglePreset,
        sizeLabel: String = preferences.value.kaggleSize,
        steps: Int = preferences.value.kaggleSteps,
        guidance: Float = preferences.value.kaggleGuidance,
        batch: Int = preferences.value.kaggleBatch,
        seed: Long = preferences.value.kaggleSeed,
        initImagePath: String? = null,
        denoise: Float = 0.75f,
        onStatus: ((String) -> Unit)? = null,
    ): Result<List<ArtworkEntity>> {
        val prefs = preferences.value
        val combinedPrompt = buildString {
            append(prompt.trim())
            val sticky = stickyPrompt.trim()
            if (sticky.isNotBlank() && !prompt.contains(sticky, ignoreCase = true)) {
                if (isNotEmpty()) append(", ")
                append(sticky)
            }
        }
        val (w, h) = KaggleImageEngine.parseSize(sizeLabel)
        val initB64 = if (!initImagePath.isNullOrBlank()) {
            withContext(Dispatchers.IO) { KaggleImageEngine.encodeInitImageBase64(File(initImagePath)) }.orEmpty()
        } else ""
        val req = KaggleImageEngine.GenerationRequest(
            prompt = combinedPrompt,
            negativePrompt = negativePrompt.ifBlank { KaggleImageEngine.DEFAULT_NEGATIVE_PROMPT },
            steps = steps.coerceIn(1, 100),
            width = w,
            height = h,
            seed = seed,
            guidanceScale = guidance.coerceIn(0f, 20f),
            batch = batch.coerceIn(1, 20),
            initB64 = initB64,
            denoise = denoise.coerceIn(0.1f, 0.95f),
        )
        _uiState.value = _uiState.value.copy(
            isGeneratingImage = true,
            imagineStatusText = "Pushing Kaggle GPU render...",
            errorMessage = null,
        )
        val res = kaggleEngine.render(
            prefs = prefs,
            request = req,
            presetOverride = presetLabel,
            onProgress = { prog ->
                val formatted = KaggleImageEngine.formatStage(prog.stage, prog.detail)
                _uiState.value = _uiState.value.copy(imagineStatusText = formatted)
                onStatus?.invoke(formatted)
            },
        )
        _uiState.value = _uiState.value.copy(isGeneratingImage = false, imagineStatusText = "")
        return res.map { gen ->
            val entities = gen.allFiles.mapIndexed { idx, file ->
                val usedSeed = gen.seeds.getOrElse(idx) { if (seed >= 0L) seed + idx else -1L }
                ArtworkEntity(
                    id = UUID.randomUUID().toString(),
                    prompt = combinedPrompt,
                    negativePrompt = req.negativePrompt,
                    provider = "Kaggle GPU",
                    model = gen.presetLabel.ifBlank { presetLabel },
                    aspectRatio = sizeLabel.substringAfter("(").substringBefore(")").ifBlank { "${w}x${h}" },
                    seed = usedSeed,
                    localPath = file.absolutePath,
                )
            }
            entities.forEach { dao.upsertArtwork(it) }
            entities.firstOrNull()?.let { first ->
                _uiState.value = _uiState.value.copy(lastGeneratedImagePath = first.localPath)
            }
            soundEngine.playPop()
            entities
        }
    }

    private fun persistImagineQueue() {
        synchronized(imagineQueuePersistLock) {
            runCatching {
                val arr = org.json.JSONArray()
                _uiState.value.imagineQueue.forEach { item ->
                    val req = imagineQueueRequests[item.id] ?: return@forEach
                    val obj = org.json.JSONObject()
                    obj.put("id", item.id)
                    obj.put("prompt", item.prompt)
                    obj.put("provider", item.provider)
                    obj.put("detail", item.detail)
                    obj.put("status", item.status)
                    obj.put("error", item.error ?: org.json.JSONObject.NULL)
                    obj.put("resultPaths", org.json.JSONArray(item.resultPaths))
                    val r = org.json.JSONObject()
                    r.put("prompt", req.prompt)
                    r.put("negativePrompt", req.negativePrompt)
                    r.put("aspectRatio", req.aspectRatio)
                    r.put("provider", req.provider)
                    r.put("model", req.model)
                    r.put("presetLabel", req.presetLabel)
                    r.put("sizeLabel", req.sizeLabel)
                    r.put("steps", req.steps)
                    r.put("guidance", req.guidance.toDouble())
                    r.put("batch", req.batch)
                    r.put("seed", req.seed)
                    r.put("initImagePath", req.initImagePath ?: org.json.JSONObject.NULL)
                    r.put("denoise", req.denoise.toDouble())
                    obj.put("request", r)
                    arr.put(obj)
                }
                imagineQueuePrefs.edit().putString("queue", arr.toString()).apply()
            }
        }
    }

    private fun restoreImagineQueue() {
        runCatching {
            val raw = imagineQueuePrefs.getString("queue", "") ?: ""
            if (raw.isBlank()) return
            val arr = org.json.JSONArray(raw)
            val restoredItems = mutableListOf<ImagineQueueItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val r = obj.optJSONObject("request") ?: continue
                if (id.isBlank()) continue
                val req = ImagineQueueRequest(
                    prompt = r.optString("prompt"),
                    negativePrompt = r.optString("negativePrompt"),
                    aspectRatio = r.optString("aspectRatio", "1:1"),
                    provider = r.optString("provider", "aihorde"),
                    model = r.optString("model", "Auto (Fastest)"),
                    presetLabel = r.optString("presetLabel"),
                    sizeLabel = r.optString("sizeLabel"),
                    steps = r.optInt("steps", 8),
                    guidance = r.optDouble("guidance", 2.0).toFloat(),
                    batch = r.optInt("batch", 1),
                    seed = r.optLong("seed", -1L),
                    initImagePath = if (r.isNull("initImagePath")) null else r.optString("initImagePath").takeIf { it.isNotBlank() },
                    denoise = r.optDouble("denoise", 0.75).toFloat(),
                )
                val oldStatus = obj.optString("status", "queued")
                val pathsArr = obj.optJSONArray("resultPaths")
                val paths = mutableListOf<String>()
                if (pathsArr != null) {
                    for (j in 0 until pathsArr.length()) paths.add(pathsArr.optString(j))
                }
                val item = if (oldStatus == "done") {
                    ImagineQueueItem(
                        id = id,
                        prompt = req.prompt,
                        provider = obj.optString("provider", "Illume"),
                        detail = obj.optString("detail", "Done"),
                        status = "done",
                        error = null,
                        resultPaths = paths,
                    )
                } else {
                    ImagineQueueItem(
                        id = id,
                        prompt = req.prompt,
                        provider = obj.optString("provider", "Illume"),
                        detail = "Restored · waiting to retry",
                        status = "queued",
                        error = null,
                    )
                }
                imagineQueueRequests[id] = req
                restoredItems.add(item)
            }
            if (restoredItems.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(imagineQueue = restoredItems)
            }
        }
    }

    private fun isLikelyOfflineError(err: Throwable?): Boolean {
        if (err == null) return false
        if (err is OfflineDropException) return true
        if (!isDeviceOnlineNow()) return true
        val msg = (err.message ?: err.cause?.message ?: "").lowercase()
        return msg.contains("unable to resolve host") ||
            msg.contains("failed to connect") ||
            msg.contains("network is unreachable") ||
            msg.contains("no address associated") ||
            msg.contains("connection timed out") ||
            msg.contains("socket timeout") ||
            msg.contains("timeout") ||
            msg.contains("offline") ||
            msg.contains("internet") ||
            msg.contains("connection reset")
    }

    fun retryImagineQueueItem(id: String) {
        val target = _uiState.value.imagineQueue.firstOrNull { it.id == id } ?: return
        if (target.status == "running") return
        updateImagineQueueItem(id) { it.copy(status = "queued", detail = "Queued for retry", error = null) }
        persistImagineQueue()
        processImagineQueue()
    }

    fun enqueueImagineJob(request: ImagineQueueRequest) {
        val cleanPrompt = request.prompt.trim()
        if (cleanPrompt.isBlank()) return
        val id = UUID.randomUUID().toString()
        val label = if (request.provider == "kaggle") "Kaggle GPU" else request.provider.replaceFirstChar { it.uppercase() }
        val item = ImagineQueueItem(id = id, prompt = cleanPrompt, provider = label, detail = "Queued", status = "queued")
        imagineQueueRequests[id] = request.copy(prompt = cleanPrompt)
        _uiState.value = _uiState.value.copy(imagineQueue = _uiState.value.imagineQueue + item, errorMessage = null)
        persistImagineQueue()
        soundEngine.playSend()
        processImagineQueue()
    }

    fun removeImagineQueueItem(id: String) {
        val target = _uiState.value.imagineQueue.firstOrNull { it.id == id }
        if (target?.status == "running") {
            showBanner("This image is already rendering. Wait for it to finish.")
            return
        }
        imagineQueueRequests.remove(id)
        _uiState.value = _uiState.value.copy(imagineQueue = _uiState.value.imagineQueue.filterNot { it.id == id })
        persistImagineQueue()
    }

    fun clearFinishedImagineQueue() {
        val remaining = _uiState.value.imagineQueue.filter { it.status == "queued" || it.status == "running" }
        _uiState.value = _uiState.value.copy(imagineQueue = remaining)
        persistImagineQueue()
    }

    private fun updateImagineQueueItem(id: String, transform: (ImagineQueueItem) -> ImagineQueueItem) {
        _uiState.value = _uiState.value.copy(
            imagineQueue = _uiState.value.imagineQueue.map { if (it.id == id) transform(it) else it }
        )
        persistImagineQueue()
    }

    private suspend fun tryKolabGpuImagine(
        request: ImagineQueueRequest,
        onStatus: (String) -> Unit,
    ): List<ArtworkEntity>? {
        val settings = runCatching {
            CelSuite.HenryJayz.Cellium.kolab.KolabStore(appContext).loadSettings()
        }.getOrNull() ?: return null
        val imageUrl = settings.imageUrl.trim().trimEnd('/')
        if (imageUrl.isBlank()) return null
        val accel = settings.accelerator.lowercase()
        val gpuEnabled = accel.contains("gpu") || accel.contains("t4") || accel.contains("p100") ||
            accel.contains("l4") || accel.contains("a100") || accel.contains("v100") || accel.contains("g2") || accel.contains("p4")
        if (!gpuEnabled) return null
        if (!isDeviceOnlineNow()) return null
        val store = CelSuite.HenryJayz.Cellium.kolab.KolabStore(appContext)
        val secrets = store.loadSecrets()
        val user = secrets.bridgeUser.ifBlank { settings.bridgeUser }.ifBlank { "kolab" }
        val pass = secrets.bridgePass
        val auth = "Basic " + Base64.encodeToString("$user:$pass".toByteArray(), Base64.NO_WRAP)
        val (w, h) = runCatching {
            KaggleImageEngine.parseSize(request.sizeLabel.ifBlank { preferences.value.kaggleSize })
        }.getOrDefault(832 to 1216)
        return try {
            withContext(Dispatchers.IO) {
                onStatus("Routing to active Kolab GPU box...")
                val conn = (java.net.URL("$imageUrl/imagine").openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 420_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", auth)
                }
                val payload = org.json.JSONObject().apply {
                    put("prompt", request.prompt)
                    put("negative", request.negativePrompt)
                    put("width", w)
                    put("height", h)
                    put("steps", request.steps.coerceIn(1, 20))
                    put("guidance", request.guidance.toDouble())
                    put("batch", request.batch.coerceIn(1, 4))
                    put("seed", request.seed)
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) error("Kolab GPU HTTP $code: ${text.take(160)}")
                val arr = org.json.JSONObject(text).optJSONArray("images") ?: error("No images in Kolab response")
                val dir = imagineClient.galleryDir().apply { mkdirs() }
                val entities = mutableListOf<ArtworkEntity>()
                for (i in 0 until arr.length()) {
                    val b64 = arr.optString(i)
                    if (b64.isBlank()) continue
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    val file = File(dir, "kolab_${System.currentTimeMillis()}_$i.png")
                    FileOutputStream(file).use { it.write(bytes) }
                    val entity = ArtworkEntity(
                        id = UUID.randomUUID().toString(),
                        prompt = request.prompt,
                        negativePrompt = request.negativePrompt,
                        provider = "Kolab GPU",
                        model = "Kolab Box GPU",
                        aspectRatio = request.aspectRatio,
                        seed = if (request.seed >= 0L) request.seed + i else -1L,
                        localPath = file.absolutePath,
                    )
                    dao.upsertArtwork(entity)
                    entities.add(entity)
                }
                if (entities.isEmpty()) error("Kolab GPU returned no images")
                entities
            }
        } catch (err: Throwable) {
            DevLogBuffer.add("WARN", "Illume", "Kolab GPU route failed, using classic/Kaggle backend: ${err.message}")
            onStatus("Kolab box unavailable · using classic Kaggle backend")
            null
        }
    }

    private fun processImagineQueue() {
        if (imagineQueueJob?.isActive == true) return
        imagineQueueJob = viewModelScope.launch {
            while (true) {
                val next = _uiState.value.imagineQueue.firstOrNull { it.status == "queued" } ?: break
                val request = imagineQueueRequests[next.id] ?: run {
                    updateImagineQueueItem(next.id) { it.copy(status = "error", detail = "Missing request", error = "Queue item expired.") }
                    continue
                }
                if (!isDeviceOnlineNow() && request.provider != "local") {
                    updateImagineQueueItem(next.id) {
                        it.copy(
                            status = "queued",
                            detail = "Waiting for internet · will retry automatically",
                            error = null,
                        )
                    }
                    persistImagineQueue()
                    break
                }
                updateImagineQueueItem(next.id) { it.copy(status = "running", detail = "Starting...", error = null) }
                val res: Result<List<ArtworkEntity>> = if (request.provider == "kaggle") {
                    val kolabResult = tryKolabGpuImagine(request) { status ->
                        updateImagineQueueItem(next.id) { it.copy(detail = status.take(80)) }
                    }
                    if (kolabResult != null) {
                        kolabResult.firstOrNull()?.let { first ->
                            _uiState.value = _uiState.value.copy(lastGeneratedImagePath = first.localPath)
                        }
                        soundEngine.playPop()
                        Result.success(kolabResult)
                    } else {
                        generateKaggleBatch(
                            prompt = request.prompt,
                            stickyPrompt = "",
                            negativePrompt = request.negativePrompt,
                            presetLabel = request.presetLabel.ifBlank { preferences.value.kagglePreset },
                            sizeLabel = request.sizeLabel.ifBlank { preferences.value.kaggleSize },
                            steps = request.steps,
                            guidance = request.guidance,
                            batch = request.batch,
                            seed = request.seed,
                            initImagePath = request.initImagePath,
                            denoise = request.denoise,
                            onStatus = { status ->
                                updateImagineQueueItem(next.id) { it.copy(detail = status.take(80)) }
                            },
                        )
                    }
                } else {
                    updateImagineQueueItem(next.id) { it.copy(detail = "Rendering...") }
                    generateArtwork(
                        prompt = request.prompt,
                        negativePrompt = request.negativePrompt,
                        aspectRatio = request.aspectRatio,
                        providerOverride = request.provider,
                        modelOverride = request.model,
                    ).map { listOf(it) }
                }
                res.onSuccess { artworks ->
                    updateImagineQueueItem(next.id) {
                        it.copy(
                            status = "done",
                            detail = if (artworks.size > 1) "Done · ${artworks.size} images" else "Done",
                            resultPaths = artworks.map { art -> art.localPath },
                            error = null,
                        )
                    }
                    showBanner("Illume queue: rendered ${artworks.size} image(s).")
                }.onFailure { err ->
                    if (isLikelyOfflineError(err)) {
                        // Offline images stay in the persistent queue and retry
                        // automatically as soon as connectivity returns.
                        updateImagineQueueItem(next.id) {
                            it.copy(
                                status = "queued",
                                detail = "No internet · queued to retry",
                                error = null,
                            )
                        }
                        persistImagineQueue()
                        showBanner("Illume paused offline — job saved and will retry when internet returns.")
                        break
                    } else {
                        updateImagineQueueItem(next.id) {
                            it.copy(status = "error", detail = "Failed", error = err.localizedMessage ?: "Generation failed")
                        }
                        showBanner("Illume queue failed: ${err.localizedMessage ?: "unknown error"}")
                    }
                }
            }
            persistImagineQueue()
            _uiState.value = _uiState.value.copy(isGeneratingImage = false, imagineStatusText = "")
        }
    }

    fun saveArtworkToPhotos(artwork: ArtworkEntity) {
        viewModelScope.launch {
            val res = imagineClient.saveToDevicePhotos(File(artwork.localPath))
            res.onSuccess { showBanner(it) }
                .onFailure { _uiState.value = _uiState.value.copy(errorMessage = it.localizedMessage) }
        }
    }

    fun saveImageToDownloadsCellium(sourcePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val src = File(sourcePath)
                require(src.exists()) { "Image file no longer exists on device." }
                val ext = src.extension.lowercase().ifBlank { "png" }
                val mime = when (ext) {
                    "jpg", "jpeg" -> "image/jpeg"
                    "webp" -> "image/webp"
                    else -> "image/png"
                }
                val fileName = "Cellium_${System.currentTimeMillis()}.$ext"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Cellium")
                    }
                    val resolver = appContext.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Could not create Downloads/Cellium entry.")
                    resolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: throw IllegalStateException("Could not open Downloads stream.")
                } else {
                    @Suppress("DEPRECATION")
                    val dlDir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "Cellium",
                    ).apply { mkdirs() }
                    src.copyTo(File(dlDir, fileName), overwrite = true)
                }
                "Saved to Downloads/Cellium/$fileName"
            }
            withContext(Dispatchers.Main) {
                res.onSuccess {
                    soundEngine.playPop()
                    showBanner(it)
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
                }
            }
        }
    }

    fun saveImageToUri(sourcePath: String, targetUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val src = File(sourcePath)
                require(src.exists()) { "Image file no longer exists on device." }
                appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
                    src.inputStream().use { inp -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Unable to write to chosen location.")
                "Image saved successfully."
            }
            withContext(Dispatchers.Main) {
                res.onSuccess {
                    soundEngine.playPop()
                    showBanner(it)
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
                }
            }
        }
    }

    fun deleteArtwork(artwork: ArtworkEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            File(artwork.localPath).delete()
            dao.deleteArtwork(artwork.id)
        }
    }

    fun sendArtworkToChat(artwork: ArtworkEntity) {
        viewModelScope.launch {
            val sid = ensureActiveSession("Illume: ${artwork.prompt.take(32)}")
            val parentId = _uiState.value.activeMessages.lastOrNull()?.id
            val msgId = UUID.randomUUID().toString()
            dao.upsertMessage(
                MessageEntity(
                    id = msgId,
                    sessionId = sid,
                    parentId = parentId,
                    role = "assistant",
                    content = "Generated artwork for **\"${artwork.prompt}\"** via ${artwork.provider} (`${artwork.model}`).",
                    mood = "happy",
                    providerName = artwork.provider,
                    modelName = artwork.model,
                    attachmentPath = artwork.localPath,
                )
            )
            _selectedLeafBySession.value = _selectedLeafBySession.value + (sid to msgId)
            refreshSessionStats(sid)
            showBanner("Artwork posted to Chat.")
        }
    }

    // ── Backup JSON, Export, Shizuku & Cloud Sync + Quota Manager ────────

    fun exportFullBackupToUri(uri: Uri, includeApiKeys: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val payload = backupManager.exportToJson(includeApiKeys)
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Could not write backup file.")
            }
            withContext(Dispatchers.Main) {
                res.onSuccess {
                    soundEngine.playPop()
                    showBanner("Full backup saved (${if (includeApiKeys) "with" else "without"} API keys).")
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(errorMessage = err.localizedMessage)
                }
            }
        }
    }

    fun importFullBackupFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = runCatching {
                appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.getOrDefault("")
            val res = backupManager.importFromJson(raw)
            withContext(Dispatchers.Main) {
                res.onSuccess { r ->
                    soundEngine.playPop()
                    showBanner("Restored ${r.sessionsRestored} chats, ${r.messagesRestored} msgs, ${r.personasRestored} personas.")
                }.onFailure { err ->
                    _uiState.value = _uiState.value.copy(errorMessage = "Invalid backup JSON: ${err.localizedMessage}")
                }
            }
        }
    }

    fun exportActiveSessionMarkdown(): String? {
        val sess = _uiState.value.activeSession ?: return null
        return ChatTreeHelper.exportAsMarkdown(sess, _uiState.value.activeMessages)
    }

    fun exportActiveSessionJson(): String? {
        val sess = _uiState.value.activeSession ?: return null
        return ChatTreeHelper.exportAsJson(sess, _uiState.value.activeMessages)
    }

    fun triggerManualShizukuAntiKill() {
        soundEngine.playPop()
        viewModelScope.launch {
            MemoryGuardService.start(appContext, "Manual Shizuku Anti-Kill Active")
            val res = shizukuBridge.applyAntiKillProtection(reason = "Manual boost")
            res.onSuccess { showSettingsFeedback("Anti-Kill applied: ${it.take(120)}", isError = false) }
                .onFailure { showSettingsFeedback(it.localizedMessage ?: "Shizuku Anti-Kill failed", isError = true) }
        }
    }

    fun testShizukuCommand() {
        soundEngine.playClick()
        viewModelScope.launch {
            val res = shizukuBridge.runCommand("id && uname -m")
            res.onSuccess { out ->
                val clean = out.trim().ifBlank { "OK" }
                showSettingsFeedback("Shizuku shell OK: $clean", isError = false)
            }.onFailure { err ->
                showSettingsFeedback(err.localizedMessage ?: "Shizuku shell test failed", isError = true)
            }
        }
    }

    /**
     * Called immediately after signing in with Google from Guest Mode.
     * If BOTH local guest data and cloud account data exist, prompts the user to pick
     * Merge Both, Keep Local (Replace Cloud), or Keep Cloud (Replace Local).
     */
    fun checkAndSyncAfterGoogleSignIn() {
        viewModelScope.launch {
            val hasLocal = dao.getAllSessionsOnce().isNotEmpty() ||
                dao.getAllProviders().any { it.apiKey.isNotBlank() }
            val hasCloud = cloudSync.hasCloudData()
            if (hasLocal && hasCloud) {
                _uiState.value = _uiState.value.copy(pendingSyncConflict = true)
            } else {
                syncWithGoogleCloud(silent = false, mode = CloudSyncMode.MERGE_BOTH)
            }
        }
    }

    fun resolveSyncConflict(mode: CloudSyncMode) {
        _uiState.value = _uiState.value.copy(pendingSyncConflict = false)
        syncWithGoogleCloud(silent = false, mode = mode)
    }

    fun dismissSyncConflict() {
        _uiState.value = _uiState.value.copy(pendingSyncConflict = false)
    }

    fun setShizukuHideMicDot(enabled: Boolean) {
        soundEngine.playClick()
        viewModelScope.launch {
            val shizukuConnected = _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_SHELL ||
                _uiState.value.shizukuStatus == ShizukuStatus.CONNECTED_ROOT
            if (!shizukuConnected) {
                prefsStore.updateWakeWordSettings(
                    enabled = preferences.value.wakeWordEnabled,
                    shizukuHideDot = false,
                )
                showSettingsFeedback(
                    "Shizuku is not connected. Authorize Shizuku first to toggle the Android privacy indicator flag.",
                    isError = true,
                )
                return@launch
            }
            val flagVal = if (enabled) "false" else "true"
            val res = shizukuBridge.runCommand(
                "cmd device_config put privacy camera_mic_icons_enabled $flagVal default",
                timeoutSec = 10,
            )
            res.onSuccess {
                prefsStore.updateWakeWordSettings(
                    enabled = preferences.value.wakeWordEnabled,
                    shizukuHideDot = enabled,
                )
                showSettingsFeedback(
                    if (enabled) {
                        "System mic/camera privacy dot hidden OS-wide via Shizuku. Turn this OFF anytime to restore."
                    } else {
                        "Android system mic/camera privacy dot restored."
                    },
                    isError = false,
                )
            }.onFailure { err ->
                showSettingsFeedback(
                    "Failed updating privacy dot via Shizuku: ${err.localizedMessage}",
                    isError = true,
                )
            }
        }
    }

    fun syncWithGoogleCloud(silent: Boolean = false, mode: CloudSyncMode = CloudSyncMode.MERGE_BOTH) {
        viewModelScope.launch {
            if (!silent) {
                _uiState.value = _uiState.value.copy(isSyncingCloud = true, errorMessage = null, cloudStorageError = null)
            }
            val res = cloudSync.syncNow(preferences.value, mode)
            if (!silent) {
                _uiState.value = _uiState.value.copy(isSyncingCloud = false)
                res.onSuccess { report ->
                    _uiState.value = _uiState.value.copy(
                        cloudStorageSummary = report.storageSummary ?: _uiState.value.cloudStorageSummary,
                        cloudStorageError = null,
                        cloudQuotaExceededChats = if (report.quotaExceeded) report.oversizedChats else emptyList(),
                    )
                    if (report.storageSummary == null) {
                        refreshCloudStorage()
                    }
                    showSettingsFeedback(report.message, isError = report.quotaExceeded)
                }.onFailure {
                    showSettingsFeedback(it.localizedMessage ?: "Cloud sync failed", isError = true)
                }
            }
        }
    }

    fun dismissCloudQuotaDialog() {
        _uiState.value = _uiState.value.copy(cloudQuotaExceededChats = emptyList())
    }

    fun toggleExcludeChatFromCloudSync(sessionId: String) {
        val nextExcluded = sessionId !in preferences.value.excludedSyncSessionIds
        soundEngine.playToggle(nextExcluded)
        viewModelScope.launch {
            prefsStore.toggleExcludedSyncSession(sessionId, nextExcluded)
            showSettingsFeedback(
                if (nextExcluded) "Chat marked 'Don't Sync' (stays local only)."
                else "Chat re-enabled for compressed Cloud Sync.",
                isError = false,
            )
            refreshCloudStorage()
        }
    }

    fun refreshCloudStorage() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(cloudStorageLoading = true, cloudStorageError = null)
            val res = cloudSync.inspectCloudStorage(preferences.value)
            res.onSuccess { summary ->
                _uiState.value = _uiState.value.copy(
                    cloudStorageLoading = false,
                    cloudStorageSummary = summary,
                    cloudStorageError = null,
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    cloudStorageLoading = false,
                    cloudStorageError = err.localizedMessage ?: "Failed inspecting cloud storage.",
                )
            }
        }
    }

    fun deleteCloudStorageItem(collection: String, docId: String) {
        soundEngine.playClick()
        viewModelScope.launch {
            val res = cloudSync.deleteCloudItem(collection, docId)
            res.onSuccess {
                showSettingsFeedback("Deleted item from Cloud.", isError = false)
                refreshCloudStorage()
            }.onFailure {
                showSettingsFeedback(it.localizedMessage ?: "Cloud delete failed", isError = true)
            }
        }
    }

    private fun scheduleBackgroundCloudSync() {
        if (Firebase.auth.currentUser == null) return
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            delay(2500L)
            cloudSync.syncNow(preferences.value)
        }
    }

    fun clearBanner() { _uiState.value = _uiState.value.copy(bannerMessage = null) }
    fun clearError() { _uiState.value = _uiState.value.copy(errorMessage = null) }
    fun showBanner(msg: String) { _uiState.value = _uiState.value.copy(bannerMessage = msg) }
    fun showSettingsFeedback(msg: String, isError: Boolean = false) {
        _uiState.value = _uiState.value.copy(
            settingsFeedbackMessage = msg,
            settingsFeedbackIsError = isError,
        )
    }
    fun clearSettingsFeedback() {
        _uiState.value = _uiState.value.copy(
            settingsFeedbackMessage = null,
            settingsFeedbackIsError = false,
        )
    }

    // ── Internals ────────────────────────────────────────────────────────

    private suspend fun ensureActiveSession(firstPromptHint: String): String {
        val existing = _activeSessionId.value
        if (!existing.isNullOrBlank() && dao.getSession(existing) != null) return existing
        val id = UUID.randomUUID().toString()
        val prov = _uiState.value.activeProvider
        val autoTitle = buildSmartTitle(firstPromptHint)
        dao.upsertSession(
            SessionEntity(
                id = id,
                title = autoTitle,
                personaId = _uiState.value.activePersonaId,
                providerId = prov?.id ?: ProviderPresets.ID_POLLINATIONS_FREE,
                modelName = prov?.selectedModel.orEmpty(),
            )
        )
        _activeSessionId.value = id
        return id
    }

    private suspend fun refreshSessionStats(sessionId: String, firstPromptHint: String? = null) {
        val sess = dao.getSession(sessionId) ?: return
        val allMsgs = dao.getMessagesForSessionOnce(sessionId)
        val leaf = _selectedLeafBySession.value[sessionId] ?: allMsgs.lastOrNull()?.id.orEmpty()
        val path = ChatTreeHelper.buildActivePath(allMsgs, leaf).messages
        val title = if (sess.title == "New Chat" && !firstPromptHint.isNullOrBlank()) {
            buildSmartTitle(firstPromptHint)
        } else sess.title
        dao.upsertSession(
            sess.copy(
                title = title,
                activeLeafId = leaf,
                messageCount = path.size,
                tokenCount = path.sumOf { it.tokenEstimate },
                lastMessagePreview = path.lastOrNull()?.content?.take(140).orEmpty(),
                updatedAtMs = System.currentTimeMillis(),
            )
        )
        scheduleBackgroundCloudSync()
    }

    private fun buildSmartTitle(raw: String): String {
        val cleaned = raw.replace(Regex("[\\r\\n]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return "New Chat"
        val words = cleaned.split(" ").take(6).joinToString(" ")
        return words.take(44)
    }

    private fun attachmentsDir(): File {
        val dir = appContext.getExternalFilesDir("attachments") ?: File(appContext.filesDir, "attachments")
        DocumentExtractor.ensureNomedia(dir)
        return dir
    }

    private fun webImagesDir(): File {
        val dir = appContext.getExternalFilesDir("web_images") ?: File(appContext.filesDir, "web_images")
        DocumentExtractor.ensureNomedia(dir)
        return dir
    }

    private fun resolveLocalWorkspaceDir(): File {
        val preferred = File(preferences.value.agentWorkspacePath.trim().ifBlank { "/sdcard/Documents/CelliumProjects" })
        if (runCatching { preferred.mkdirs(); preferred.exists() && preferred.canWrite() }.getOrDefault(false)) {
            DocumentExtractor.ensureNomedia(preferred)
            return preferred
        }
        val fallback = appContext.getExternalFilesDir("agent_workspace") ?: File(appContext.filesDir, "agent_workspace")
        DocumentExtractor.ensureNomedia(fallback)
        return fallback
    }

    private fun copyImageToAgentWorkspace(sourceFile: File): String? = runCatching {
        if (!sourceFile.exists()) return@runCatching null
        val wsImages = DocumentExtractor.ensureNomedia(File(resolveLocalWorkspaceDir(), "images"))
        val dest = File(wsImages, sourceFile.name)
        sourceFile.copyTo(dest, overwrite = true)
        dest.absolutePath
    }.getOrNull()

    private fun saveAttachmentLocally(bitmap: Bitmap): String = runCatching {
        val dir = attachmentsDir()
        val f = File(dir, "att_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
        FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        f.absolutePath
    }.getOrDefault("")

    private fun decodeScaledBitmapFromFile(file: File, maxDim: Int = 1920): Bitmap? = runCatching {
        if (!file.exists() || !file.canRead() || file.length() <= 0L) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    private fun loadBitmapsFromAttachmentPaths(attachmentPath: String): List<Bitmap> {
        if (attachmentPath.isBlank()) return emptyList()
        return attachmentPath.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "SEE_ONCE_VIEWED" }
            .take(5)
            .mapNotNull { decodeScaledBitmapFromFile(File(it)) }
    }

    private suspend fun loadLocalOrShizukuBitmap(rawPath: String, shizukuConnected: Boolean): Bitmap? {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty()) return null
        val directFile = File(trimmed)
        if (directFile.exists() && directFile.canRead()) {
            decodeScaledBitmapFromFile(directFile)?.let { return it }
        }
        val wsCandidate = File(resolveLocalWorkspaceDir(), trimmed.removePrefix("/"))
        if (wsCandidate.exists() && wsCandidate.canRead()) {
            decodeScaledBitmapFromFile(wsCandidate)?.let { return it }
        }
        if (shizukuConnected) {
            val escaped = trimmed.replace("'", "'\\''")
            val res = shizukuBridge.runCommand("base64 -w 0 '$escaped' 2>/dev/null || base64 '$escaped'", timeoutSec = 10)
            val b64 = res.getOrNull()?.replace(Regex("\\s+"), "").orEmpty()
            if (b64.isNotBlank() && b64.length < 16_000_000) {
                return runCatching {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                    var sample = 1
                    while (bounds.outWidth / sample > 2560 || bounds.outHeight / sample > 2560) {
                        sample *= 2
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                }.getOrNull()
            }
        }
        return null
    }

    private fun resolveUriDisplayName(uri: Uri): String {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx).orEmpty()
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    }

    override fun onCleared() {
        super.onCleared()
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        arenaController.stop()
        shizukuBridge.unregisterListeners()
        soundEngine.release()
        ttsEngine.release()
    }
}
