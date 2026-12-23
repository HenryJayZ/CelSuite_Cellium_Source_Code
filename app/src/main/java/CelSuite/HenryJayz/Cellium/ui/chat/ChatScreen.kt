package CelSuite.HenryJayz.Cellium.ui.chat

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import CelSuite.HenryJayz.Cellium.assistant.AgentBackgroundTask
import CelSuite.HenryJayz.Cellium.assistant.CelliumAgentTaskService
import CelSuite.HenryJayz.Cellium.avatar.AvatarLibrary
import CelSuite.HenryJayz.Cellium.avatar.DotMatrixAvatarCanvas
import CelSuite.HenryJayz.Cellium.core.CelliumSttEngine
import CelSuite.HenryJayz.Cellium.core.DocumentExtractor
import CelSuite.HenryJayz.Cellium.core.VideoProcessor
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.data.local.SessionEntity
import CelSuite.HenryJayz.Cellium.ai.ContextBudget
import CelSuite.HenryJayz.Cellium.ai.UniversalLlmClient
import CelSuite.HenryJayz.Cellium.ui.components.AgentBackgroundTasksBar
import CelSuite.HenryJayz.Cellium.ui.components.CelliumIcons
import CelSuite.HenryJayz.Cellium.ui.components.ChatDotsNavigator
import CelSuite.HenryJayz.Cellium.ui.components.GlassCard
import CelSuite.HenryJayz.Cellium.ui.components.GlassPill
import CelSuite.HenryJayz.Cellium.ui.components.MarkdownMessageContent
import CelSuite.HenryJayz.Cellium.ui.components.ThoughtAccordion
import CelSuite.HenryJayz.Cellium.ui.components.VectorBadgeIcon
import CelSuite.HenryJayz.Cellium.ui.components.VelocityGlowBox
import CelSuite.HenryJayz.Cellium.ui.components.copyTextToClipboard
import CelSuite.HenryJayz.Cellium.ui.settings.ProviderEditDialog
import CelSuite.HenryJayz.Cellium.ui.theme.CelAmber
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelRedError
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextMuted
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

@Composable
fun ChatScreen(
    viewModel: CelliumViewModel,
    onOpenArena: () -> Unit,
    onOpenArenaSession: (String) -> Unit,
    onOpenSettingsProviders: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visuals = LocalCelliumVisuals.current
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    // Read initial draft once on mount; do NOT collect chatDraftText as Compose state or every keystroke recomposes the whole ChatScreen!
    val initialChatDraft = remember { viewModel.chatDraftText.value }

    var pendingImages by remember { mutableStateOf<List<PendingImageAttachment>>(emptyList()) }
    var pendingFile by remember { mutableStateOf<AttachedTextFile?>(null) }
    var pendingVideo by remember { mutableStateOf<VideoProcessor.AttachedVideo?>(null) }
    var pendingArchiveConfirmFile by remember { mutableStateOf<AttachedTextFile?>(null) }
    var previewPendingFile by remember { mutableStateOf<AttachedTextFile?>(null) }
    var previewPendingImageIdx by remember { mutableStateOf<Int?>(null) }
    var injectedComposerText by remember { mutableStateOf<String?>(null) }
    var showSessionsSheet by remember { mutableStateOf(false) }
    var showProviderSheet by remember { mutableStateOf(false) }
    var showPersonaSheet by remember { mutableStateOf(false) }
    var showModifySheet by remember { mutableStateOf(false) }
    var showWorkspacePrompt by remember { mutableStateOf(false) }
    var showAgentOnboarding by remember { mutableStateOf(false) }
    var showThinkingMenu by remember { mutableStateOf(false) }
    var showQuickLockPinDialog by remember { mutableStateOf(false) }
    var quickLockPinInput by remember { mutableStateOf("") }
    var quickLockPinError by remember { mutableStateOf<String?>(null) }
    var configuringProvider by remember { mutableStateOf<ProviderProfileEntity?>(null) }
    var viewingImagePath by remember { mutableStateOf<String?>(null) }
    var saveAsSourcePath by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var wideSidebarOpen by rememberSaveable { mutableStateOf(true) }
    var wideTasksPanelOpen by rememberSaveable { mutableStateOf(false) }
    val backgroundAgentTasks by CelliumAgentTaskService.tasks.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    var userPausedAutoScroll by remember { mutableStateOf(false) }
    val isNearBottom by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }
    LaunchedEffect(listState.isScrollInProgress, isNearBottom) {
        if (listState.isScrollInProgress) {
            userPausedAutoScroll = !isNearBottom
        } else if (isNearBottom) {
            userPausedAutoScroll = false
        }
    }

    val starredModels = remember(prefs.starredModelsJson) {
        viewModel.prefsStore.decodeStarredModels(prefs.starredModelsJson)
    }

    var isRecordingVoice by remember { mutableStateOf(false) }
    var isTranscribingVoice by remember { mutableStateOf(false) }
    var autoSendAfterVoice by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableStateOf(0) }
    var recordingEngineLabel by remember { mutableStateOf("") }
    var deviceRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var deviceTimerJob by remember { mutableStateOf<Job?>(null) }
    var deviceCapturedChunks by remember { mutableStateOf("") }
    var deviceLivePartial by remember { mutableStateOf("") }
    var deviceManualActive by remember { mutableStateOf(false) }
    var deviceStopConsumed by remember { mutableStateOf(false) }
    var voiceGateJob by remember { mutableStateOf<Job?>(null) }

    fun acceptVoiceTranscript(raw: String, onApproved: () -> Unit) {
        val cleaned = CelliumSttEngine.sanitizeTranscript(raw).trim()
        if (cleaned.isBlank()) {
            autoSendAfterVoice = false
            return
        }
        if (!prefs.voiceAiFilterEnabled) {
            onApproved()
            return
        }
        voiceGateJob?.cancel()
        isTranscribingVoice = true
        recordingEngineLabel = "Checking voice…"
        voiceGateJob = scope.launch {
            val approved = viewModel.approveVoiceTranscript(cleaned)
            if (!approved) {
                isTranscribingVoice = false
                autoSendAfterVoice = false
                recordingEngineLabel = ""
                viewModel.showBanner("Ignored background noise/music.")
                return@launch
            }
            isTranscribingVoice = false
            recordingEngineLabel = ""
            onApproved()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            deviceStopConsumed = true
            deviceManualActive = false
            deviceTimerJob?.cancel()
            voiceGateJob?.cancel()
            runCatching {
                deviceRecognizer?.setRecognitionListener(null)
                deviceRecognizer?.cancel()
                deviceRecognizer?.destroy()
            }
            deviceRecognizer = null
        }
    }

    fun startDeviceInlineListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            viewModel.showBanner("Device speech recognition service not available on this phone.")
            return
        }
        runCatching {
            deviceRecognizer?.setRecognitionListener(null)
            deviceRecognizer?.cancel()
            deviceRecognizer?.destroy()
        }
        val sr = CelliumSttEngine.createBestDeviceSpeechRecognizer(context) ?: run {
            viewModel.showBanner("No speech recognition service available on this phone.")
            return
        }
        deviceRecognizer = sr
        deviceCapturedChunks = ""
        deviceLivePartial = ""
        deviceStopConsumed = false
        deviceManualActive = true
        isRecordingVoice = true
        isTranscribingVoice = false
        recordingSeconds = 0
        recordingEngineLabel = "Android Speech"
        deviceTimerJob?.cancel()
        deviceTimerJob = scope.launch {
            while (deviceManualActive) {
                delay(1000L)
                if (deviceManualActive) recordingSeconds++
            }
        }

        fun launchSingleDeviceListen() {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 60_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 60_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 60_000L)
            }
            runCatching { sr.startListening(intent) }
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                if (deviceStopConsumed) return
                val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (p.isNotBlank()) deviceLivePartial = p
            }
            override fun onResults(results: Bundle?) {
                if (deviceStopConsumed) return
                val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                if (best.isNotBlank()) {
                    deviceCapturedChunks = listOf(deviceCapturedChunks, best).filter { it.isNotBlank() }.joinToString(" ")
                }
                deviceLivePartial = ""
                if (deviceManualActive) {
                    // User hasn't tapped Stop yet - keep listening seamlessly!
                    launchSingleDeviceListen()
                } else {
                    deviceStopConsumed = true
                    val finalTxt = deviceCapturedChunks.trim()
                    deviceCapturedChunks = ""
                    isRecordingVoice = false
                    isTranscribingVoice = false
                    if (finalTxt.isNotBlank()) {
                        acceptVoiceTranscript(finalTxt) { injectedComposerText = finalTxt }
                    } else {
                        autoSendAfterVoice = false
                    }
                }
            }
            override fun onError(error: Int) {
                if (deviceStopConsumed) return
                if (deviceManualActive && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    launchSingleDeviceListen()
                } else {
                    deviceStopConsumed = true
                    val finalTxt = listOf(deviceCapturedChunks, deviceLivePartial).filter { it.isNotBlank() }.joinToString(" ").trim()
                    deviceCapturedChunks = ""
                    deviceLivePartial = ""
                    deviceManualActive = false
                    deviceTimerJob?.cancel()
                    isRecordingVoice = false
                    isTranscribingVoice = false
                    if (finalTxt.isNotBlank()) {
                        acceptVoiceTranscript(finalTxt) { injectedComposerText = finalTxt }
                    } else {
                        autoSendAfterVoice = false
                    }
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        launchSingleDeviceListen()
    }

    val startVoiceRecording: () -> Unit = {
        val engineId = prefs.sttEngine
        if (engineId == CelliumSttEngine.ENGINE_DEVICE) {
            startDeviceInlineListening()
        } else {
            val opt = CelliumSttEngine.ALL_ENGINES.firstOrNull { it.id == engineId }
            val apiKey = viewModel.resolveSttApiKey(engineId)
            if (opt?.requiresKey == true && apiKey.isBlank()) {
                viewModel.showBanner("Add your ${opt.label} API key in Settings -> Voice & Audio first.")
            } else {
                isRecordingVoice = true
                isTranscribingVoice = false
                recordingSeconds = 0
                recordingEngineLabel = opt?.label ?: engineId
                scope.launch {
                    val res = viewModel.sttEngine.recordAndTranscribe(
                        engineId = engineId,
                        apiKey = apiKey,
                        modelOverride = prefs.sttModel,
                        manualStopOnly = true,
                        maxDurationMs = 180_000L,
                        onElapsedSeconds = { sec -> recordingSeconds = sec },
                        onTranscribing = {
                            isRecordingVoice = false
                            isTranscribingVoice = true
                        },
                        onModelAutoSelected = { picked ->
                            viewModel.persistAutoSelectedSttModel(engineId, picked)
                        },
                    )
                    isRecordingVoice = false
                    isTranscribingVoice = false
                    res.onSuccess { txt ->
                        val cleaned = CelliumSttEngine.sanitizeTranscript(txt).trim()
                        if (cleaned.isNotBlank()) {
                            acceptVoiceTranscript(cleaned) { injectedComposerText = cleaned }
                        } else {
                            autoSendAfterVoice = false
                        }
                    }.onFailure { err ->
                        autoSendAfterVoice = false
                        val msg = err.localizedMessage.orEmpty()
                        if (!msg.contains("cancelled", ignoreCase = true)) {
                            viewModel.showBanner("STT error: ${msg.ifBlank { "Failed" }}")
                        }
                    }
                }
            }
        }
    }

    val stopVoiceRecording: () -> Unit = {
        if (prefs.sttEngine == CelliumSttEngine.ENGINE_DEVICE && deviceManualActive) {
            deviceStopConsumed = true
            deviceManualActive = false
            deviceTimerJob?.cancel()
            runCatching {
                deviceRecognizer?.setRecognitionListener(null)
                deviceRecognizer?.stopListening()
            }
            val combined = listOf(deviceCapturedChunks, deviceLivePartial).filter { it.isNotBlank() }.joinToString(" ").trim()
            deviceCapturedChunks = ""
            deviceLivePartial = ""
            isRecordingVoice = false
            isTranscribingVoice = false
            if (combined.isNotBlank()) {
                acceptVoiceTranscript(combined) { injectedComposerText = combined }
            } else {
                autoSendAfterVoice = false
            }
        } else {
            viewModel.sttEngine.requestStopRecording()
        }
    }

    val stopVoiceAndSend: () -> Unit = {
        autoSendAfterVoice = true
        stopVoiceRecording()
    }

    val cancelVoiceRecording: () -> Unit = {
        autoSendAfterVoice = false
        voiceGateJob?.cancel()
        voiceGateJob = null
        isTranscribingVoice = false
        recordingEngineLabel = ""
        if (prefs.sttEngine == CelliumSttEngine.ENGINE_DEVICE) {
            deviceStopConsumed = true
            deviceManualActive = false
            deviceTimerJob?.cancel()
            deviceCapturedChunks = ""
            deviceLivePartial = ""
            runCatching {
                deviceRecognizer?.setRecognitionListener(null)
                deviceRecognizer?.cancel()
            }
            isRecordingVoice = false
            isTranscribingVoice = false
        } else {
            viewModel.sttEngine.cancelRecording()
            isRecordingVoice = false
            isTranscribingVoice = false
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceRecording()
        else viewModel.showBanner("Microphone permission required for voice input.")
    }

    fun enqueueCompressedUris(uris: List<Uri>) {
        val availableSlots = (5 - pendingImages.size).coerceAtLeast(0)
        val targets = uris.take(availableSlots)
        if (targets.isEmpty()) return
        targets.forEach { uri ->
            val slotId = UUID.randomUUID().toString()
            pendingImages = pendingImages + PendingImageAttachment(id = slotId, bitmap = null, isCompressing = true)
            scope.launch {
                val compressed = withContext(Dispatchers.IO) {
                    DocumentExtractor.compressUriToFullHd(context, uri)
                }
                if (compressed != null) {
                    viewModel.soundEngine.playPop()
                    pendingImages = pendingImages.map { item ->
                        if (item.id == slotId) item.copy(bitmap = compressed, isCompressing = false) else item
                    }
                } else {
                    pendingImages = pendingImages.filterNot { it.id == slotId }
                    viewModel.showBanner("Could not decode image.")
                }
            }
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            enqueueCompressedUris(listOf(uri))
        }
    }

    val launchCameraCapture: () -> Unit = {
        runCatching {
            val camDir = File(context.cacheDir, "camera").apply { mkdirs() }
            val photoFile = File(camDir, "cel_cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
            pendingCameraUri = uri
            takePhotoLauncher.launch(uri)
        }.onFailure { err ->
            viewModel.showBanner("Could not open camera: ${err.localizedMessage}")
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCameraCapture()
        else viewModel.showBanner("Camera permission is required to take a photo.")
    }

    val saveAsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/*")) { uri ->
        val src = saveAsSourcePath
        saveAsSourcePath = null
        if (uri != null && !src.isNullOrBlank()) {
            viewModel.saveImageToUri(src, uri)
        }
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) {
            enqueueCompressedUris(uris)
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importVideoAttachment(
                uri = uri,
                onLoaded = { loaded -> pendingVideo = loaded },
                onUpdated = { updated ->
                    if (pendingVideo?.id == updated.id) {
                        pendingVideo = updated
                    }
                },
            )
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.readAttachedTextFile(
                uri = uri,
                onLoaded = { loaded -> pendingFile = loaded },
                onArchiveNeedsAgentMode = { archive -> pendingArchiveConfirmFile = archive },
            )
        }
    }

    LaunchedEffect(
        ui.activeMessages.size,
        ui.isStreaming,
        ui.isGeneratingImage,
        ui.streamingContent.length,
        ui.streamingThought.length,
    ) {
        if (!userPausedAutoScroll) {
            val total = listState.layoutInfo.totalItemsCount
            if (total > 0) {
                listState.scrollToItem(total - 1)
            }
        }
    }

    val persona = ui.resolvedPersona
    val activeProv = ui.activeProvider
    val contextUsage = remember(ui.activeMessages, ui.activeProvider, ui.streamingContent.length, ui.isStreaming, prefs.contextModify.ggufContextLength) {
        ContextBudget.snapshot(
            provider = ui.activeProvider,
            model = ui.activeProvider?.selectedModel.orEmpty(),
            messages = ui.activeMessages,
            prefs = prefs,
            streamingText = ui.streamingContent,
            isStreaming = ui.isStreaming,
        )
    }
    val isOfflineProvider = activeProv?.protocol == "on_device"
    val scrollCaptureActive = LocalScrollCaptureInProgress.current

    val isActiveSessionOfflineQueued = ui.activeSessionId != null && ui.activeSessionId in ui.offlineQueuedSessions
    val runningBgTaskCount = remember(backgroundAgentTasks) { backgroundAgentTasks.count { it.status == "running" } }

    // No redundant .statusBarsPadding() here - CelliumApp Scaffold handles safeDrawing + consumeWindowInsets
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.nativeKeyEvent.keyCode) {
                        android.view.KeyEvent.KEYCODE_PAGE_UP -> {
                            val page = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(200f)
                            userPausedAutoScroll = true
                            scope.launch { listState.animateScrollBy(-page) }
                            true
                        }
                        android.view.KeyEvent.KEYCODE_PAGE_DOWN -> {
                            val page = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(200f)
                            scope.launch { listState.animateScrollBy(page) }
                            true
                        }
                        else -> false
                    }
                } else false
            },
    ) {
        val isWideScreen = maxWidth >= 760.dp

        Row(modifier = Modifier.fillMaxSize()) {
            // Left Antigravity Conversations Sidebar on wide / landscape screens
            if (isWideScreen && wideSidebarOpen && !scrollCaptureActive) {
                AntigravityWideSessionsSidebar(
                    sessions = ui.sessions,
                    activeSessionId = ui.activeSessionId,
                    sendingSessions = ui.sendingSessions,
                    offlineQueuedSessions = ui.offlineQueuedSessions,
                    pendingActionSessions = ui.pendingActionSessions,
                    unreadReplySessions = ui.unreadReplySessions,
                    onSelectSession = { sid -> viewModel.selectSession(sid) },
                    onOpenArenaSession = onOpenArenaSession,
                    onNewChat = {
                        viewModel.soundEngine.playPop()
                        viewModel.startNewSession()
                    },
                    onOpenFullDrawer = { showSessionsSheet = true },
                    onRenameSession = { id, title -> viewModel.renameSession(id, title) },
                    modifier = Modifier
                        .width(272.dp)
                        .fillMaxHeight(),
                )
                VerticalDivider(color = visuals.subtleBorder)
            }

            // Main Chat Canvas
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
        // Liquid Glass Top Bar (hidden during Android/Samsung Scroll Capture so tiles stitch cleanly)
        if (!scrollCaptureActive) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isWideScreen) {
                GlassPill(
                    onClick = {
                        viewModel.soundEngine.playClick()
                        wideSidebarOpen = !wideSidebarOpen
                    },
                    selected = wideSidebarOpen,
                    modifier = Modifier.testTag("wide_sidebar_toggle"),
                ) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Toggle Sidebar", tint = CelLavender, modifier = Modifier.size(16.dp))
                }
            }
            val visibleSessionCount = remember(ui.sessions) { ui.sessions.count { !it.archived && !it.isLocked } }
            GlassPill(
                onClick = {
                    viewModel.soundEngine.playClick()
                    showSessionsSheet = true
                },
                modifier = Modifier.testTag("sessions_drawer_button"),
            ) {
                Icon(Icons.Rounded.History, contentDescription = "Sessions", tint = CelLavender, modifier = Modifier.size(16.dp))
                Text(
                    text = "$visibleSessionCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = CelTextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (isOfflineProvider) {
                GlassPill(
                    onClick = {
                        viewModel.soundEngine.playClick()
                        showModifySheet = true
                    },
                    modifier = Modifier.testTag("offline_modify_pill"),
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Modify GGUF & Context", tint = visuals.primary, modifier = Modifier.size(15.dp))
                    Text("Modify", style = MaterialTheme.typography.labelMedium, color = CelTextPrimary, maxLines = 1, softWrap = false)
                }
            }

            GlassPill(
                onClick = {
                    viewModel.soundEngine.playClick()
                    showProviderSheet = true
                },
                selected = true,
                modifier = Modifier.testTag("provider_dropdown_pill"),
            ) {
                Icon(
                    imageVector = CelliumIcons.resolve(activeProv?.badge ?: "sparkle"),
                    contentDescription = null,
                    tint = visuals.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = buildAnnotatedString {
                        if (activeProv == null) {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = CelTextPrimary)) {
                                append("Select Model")
                            }
                        } else {
                            val rawModel = if (activeProv.protocol == "on_device") {
                                ui.localModelStatus.modelName.ifBlank { activeProv.selectedModel.ifBlank { "No model" } }
                            } else {
                                activeProv.selectedModel
                                    .removePrefix("models/")
                                    .substringAfterLast('/')
                                    .ifBlank { "select model" }
                            }
                            val shortProv = activeProv.name
                                .substringBefore(" (")
                                .replace(" AI", "")
                                .trim()
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = CelTextPrimary)) {
                                append(rawModel.take(24))
                            }
                            withStyle(
                                SpanStyle(
                                    color = CelLavender.copy(alpha = 0.80f),
                                    fontFamily = JetBrainsMono,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            ) {
                                append("  ✦ $shortProv")
                            }
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 242.dp),
                )
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = CelLavender, modifier = Modifier.size(16.dp))
            }

            GlassPill(
                onClick = {
                    viewModel.soundEngine.playClick()
                    showPersonaSheet = true
                },
                modifier = Modifier.testTag("persona_picker_pill"),
            ) {
                Icon(
                    imageVector = CelliumIcons.resolve(persona.iconKey),
                    contentDescription = null,
                    tint = CelLavender,
                    modifier = Modifier.size(15.dp),
                )
                Text(persona.name, style = MaterialTheme.typography.labelMedium, color = CelTextPrimary, maxLines = 1, softWrap = false)
            }

            GlassPill(
                onClick = {
                    viewModel.soundEngine.playPop()
                    onOpenArena()
                },
                modifier = Modifier.testTag("chat_top_arena_button"),
            ) {
                Icon(Icons.Rounded.Forum, contentDescription = "Arena 2-AI Group Chat", tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                Text("Arena", style = MaterialTheme.typography.labelMedium, color = CelTextPrimary, maxLines = 1, softWrap = false)
            }

            GlassPill(
                onClick = {
                    viewModel.soundEngine.playClick()
                    val enabling = !prefs.agentModeEnabled
                    scope.launch {
                        viewModel.prefsStore.updateAgentMode(enabling)
                    }
                    if (enabling && !prefs.agentModeOnboardingSeen) {
                        showAgentOnboarding = true
                    } else if (enabling && !prefs.agentWorkspacePrompted) {
                        showWorkspacePrompt = true
                    }
                },
                selected = prefs.agentModeEnabled,
                modifier = Modifier.testTag("agent_mode_toggle"),
            ) {
                Icon(
                    Icons.Rounded.Terminal,
                    contentDescription = "Agent Mode",
                    tint = if (prefs.agentModeEnabled) CelEmeraldThought else CelTextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (prefs.agentModeEnabled) "Agent ON" else "Agent",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (prefs.agentModeEnabled) CelEmeraldThought else CelTextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            if (prefs.agentModeEnabled) {
                GlassPill(
                    onClick = {
                        viewModel.soundEngine.playToggle(!prefs.agentAutoContinue)
                        scope.launch {
                            viewModel.prefsStore.updateAgentAutoContinue(!prefs.agentAutoContinue)
                        }
                    },
                    selected = prefs.agentAutoContinue,
                    modifier = Modifier.testTag("agent_auto_run_toggle"),
                ) {
                    Icon(
                        Icons.Rounded.Autorenew,
                        contentDescription = "Auto-Run Agent",
                        tint = if (prefs.agentAutoContinue) CelEmeraldThought else CelTextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (prefs.agentAutoContinue) "Auto-Run ON" else "Auto-Run",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (prefs.agentAutoContinue) CelEmeraldThought else CelTextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // Dynamic Thinking Level Dropdown Pill (right behind Agent toggle)
            val thinkingLevels = remember(activeProv?.protocol, activeProv?.baseUrl, activeProv?.selectedModel, activeProv?.supportedThinkingLevels) {
                if (activeProv == null) emptyList()
                else {
                    val saved = activeProv.supportedThinkingLevels
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                    saved.ifEmpty {
                        UniversalLlmClient.discoverThinkingLevels(
                            activeProv.protocol,
                            activeProv.baseUrl,
                            activeProv.selectedModel,
                        )
                    }
                }
            }
            if (thinkingLevels.isNotEmpty() && activeProv != null) {
                Box {
                    val activeLevel = activeProv.selectedThinkingLevel.ifBlank { "auto" }
                    GlassPill(
                        onClick = {
                            viewModel.soundEngine.playClick()
                            showThinkingMenu = true
                        },
                        selected = activeProv.selectedThinkingLevel.isNotBlank(),
                        modifier = Modifier.testTag("thinking_level_pill"),
                    ) {
                        Icon(
                            Icons.Rounded.Psychology,
                            contentDescription = "Thinking level",
                            tint = visuals.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Think: ${activeLevel.replaceFirstChar { it.uppercase() }}",
                            style = MaterialTheme.typography.labelMedium,
                            color = visuals.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = CelLavender, modifier = Modifier.size(15.dp))
                    }
                    DropdownMenu(
                        expanded = showThinkingMenu,
                        onDismissRequest = { showThinkingMenu = false },
                    ) {
                        thinkingLevels.forEach { lvl ->
                            val isSelected = (lvl == "auto" && activeProv.selectedThinkingLevel.isBlank()) ||
                                lvl.equals(activeProv.selectedThinkingLevel, ignoreCase = true)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = lvl.replaceFirstChar { it.uppercase() } + if (isSelected) "  ✓" else "",
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    showThinkingMenu = false
                                    viewModel.updateActiveProviderThinkingLevel(lvl)
                                },
                            )
                        }
                    }
                }
            }

            // Quick Chat Lock Padlock Pill
            val activeSess = ui.activeSession
            if (activeSess != null) {
                GlassPill(
                    onClick = {
                        viewModel.soundEngine.playClick()
                        if (prefs.vaultPinHash.isBlank()) {
                            quickLockPinInput = ""
                            quickLockPinError = null
                            showQuickLockPinDialog = true
                        } else {
                            viewModel.toggleLockSession(activeSess)
                        }
                    },
                    selected = activeSess.isLocked,
                    modifier = Modifier.testTag("quick_lock_chat_pill"),
                ) {
                    Icon(
                        imageVector = if (activeSess.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = if (activeSess.isLocked) "Unlock this chat" else "Lock this chat",
                        tint = if (activeSess.isLocked) CelAmber else CelTextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            if (isWideScreen) {
                GlassPill(
                    onClick = {
                        viewModel.soundEngine.playClick()
                        wideTasksPanelOpen = !wideTasksPanelOpen
                    },
                    selected = wideTasksPanelOpen || runningBgTaskCount > 0,
                    modifier = Modifier.testTag("wide_tasks_panel_toggle"),
                ) {
                    Icon(
                        Icons.Rounded.Checklist,
                        contentDescription = "Background Agent Tasks",
                        tint = if (runningBgTaskCount > 0) CelEmeraldThought else CelLavender,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (runningBgTaskCount > 0) "Tasks ($runningBgTaskCount)" else "Tasks",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (runningBgTaskCount > 0) CelEmeraldThought else CelTextPrimary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            GlassPill(
                onClick = {
                    viewModel.soundEngine.playPop()
                    viewModel.startNewSession()
                },
                modifier = Modifier.testTag("new_chat_button"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "New Chat", tint = CelLavender, modifier = Modifier.size(16.dp))
            }
        }
        }

        // Error or status banner
        ui.errorMessage?.let { err ->
            Surface(
                color = CelRedError.copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(err, style = MaterialTheme.typography.labelSmall, color = CelRedError, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        viewModel.clearError()
                        viewModel.retryLastUserTurn()
                    }) { Text("Retry", color = CelTextPrimary, maxLines = 1, softWrap = false) }
                    IconButton(onClick = { viewModel.clearError() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = CelRedError, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        ui.bannerMessage?.let { msg ->
            Surface(
                color = CelEmeraldThought.copy(alpha = 0.15f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = CelEmeraldThought, modifier = Modifier.weight(1f))
                    IconButton(onClick = { viewModel.clearBanner() }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = CelEmeraldThought, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // Chat Timeline or Welcome Hero
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (ui.activeMessages.isEmpty() && !ui.isStreaming && !ui.isGeneratingImage) {
                EmptyChatHero(
                    personaName = persona.name,
                    personaIconKey = persona.iconKey,
                    personaTagline = persona.tagline,
                    providerName = activeProv?.name ?: "Pollinations AI (Free · No Key)",
                    mood = ui.currentMood,
                    avatarGender = prefs.avatarGender,
                    highFps = prefs.highFpsMode,
                    onQuickPrompt = { viewModel.sendMessage(it) },
                    onOpenArena = onOpenArena,
                )
            } else {
                val onSwitchBranchStable = remember(viewModel) { { id: String -> viewModel.switchBranch(id) } }
                val onEditInPlaceStable = remember(viewModel) {
                    { m: CelSuite.HenryJayz.Cellium.data.local.MessageEntity, edited: String, regen: Boolean, thought: String, paths: String, keepFile: Boolean ->
                        viewModel.editMessageInPlace(m, edited, regen, thought, paths, keepFile)
                    }
                }
                val onEditAsBranchStable = remember(viewModel) {
                    { m: CelSuite.HenryJayz.Cellium.data.local.MessageEntity, edited: String, regen: Boolean, thought: String, paths: String, keepFile: Boolean ->
                        viewModel.editMessageAsBranch(m, edited, regen, thought, paths, keepFile)
                    }
                }
                val onRegenStable = remember(viewModel) { { m: CelSuite.HenryJayz.Cellium.data.local.MessageEntity -> viewModel.regenerateAssistantMessage(m) } }
                val onForkStable = remember(viewModel) { { m: CelSuite.HenryJayz.Cellium.data.local.MessageEntity -> viewModel.forkSessionFromMessage(m) } }
                val onDeleteStable = remember(viewModel) { { m: CelSuite.HenryJayz.Cellium.data.local.MessageEntity -> viewModel.deleteMessage(m) } }
                val onDeleteAndBelowStable = remember(viewModel) { { m: CelSuite.HenryJayz.Cellium.data.local.MessageEntity -> viewModel.deleteMessageAndBelow(m) } }
                val onImageClickStable = remember { { path: String -> viewingImagePath = path } }
                val onSubmitCelQuestionStable = remember(viewModel) { { answer: String -> viewModel.sendMessage(answer) } }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = if (isWideScreen) 32.dp else 18.dp,
                        end = if (isWideScreen) 24.dp else 12.dp,
                        top = 10.dp,
                        bottom = 10.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(ui.activeMessages, key = { _, m -> m.id }) { idx, msg ->
                        ChatMessageBubble(
                            message = msg,
                            personaName = persona.name,
                            userName = prefs.userName,
                            branchInfo = ui.branchInfoById[msg.id],
                            messagesBelowCount = (ui.activeMessages.lastIndex - idx).coerceAtLeast(0),
                            codeWordWrap = prefs.codeWordWrap,
                            agentModeEnabled = prefs.agentModeEnabled,
                            speakingMessageId = ui.speakingMessageId,
                            ttsLoadingMessageId = ui.ttsLoadingMessageId,
                            onSwitchBranch = onSwitchBranchStable,
                            onEditInPlace = onEditInPlaceStable,
                            onEditAsBranch = onEditAsBranchStable,
                            onRegenerate = onRegenStable,
                            onForkSession = onForkStable,
                            onSpeak = { txt -> viewModel.toggleSpeakMessage(msg.id, txt) },
                            onDelete = onDeleteStable,
                            onDeleteAndBelow = onDeleteAndBelowStable,
                            onImageClick = onImageClickStable,
                            onSubmitCelQuestion = onSubmitCelQuestionStable,
                        )
                    }
                    if (ui.isStreaming) {
                        item(key = "streaming_live_bubble") {
                            StreamingAssistantBubble(
                                personaName = persona.name,
                                providerName = activeProv?.name.orEmpty(),
                                thought = ui.streamingThought,
                                content = ui.streamingContent,
                                toolPills = ui.streamingToolPills,
                                preToolContent = ui.streamingPreToolContent,
                                retryStatusText = ui.retryStatusText,
                                codeWordWrap = prefs.codeWordWrap,
                                onImageClick = onImageClickStable,
                            )
                        }
                    }
                    if (ui.isGeneratingImage) {
                        item(key = "illume_generating_card") {
                            GlassCard(highlighted = true, contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = visuals.primary)
                                    Icon(Icons.Rounded.Palette, contentDescription = null, tint = CelLavender, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Illume Generating Artwork...", style = MaterialTheme.typography.labelMedium, color = CelTextPrimary)
                                        Text(
                                            text = ui.imagineStatusText.ifBlank { "Rendering image via ${prefs.imagineProvider} (${prefs.imagineModel})..." },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CelTextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item(key = "chat_bottom_anchor") {
                        Spacer(Modifier.height(2.dp))
                    }
                }

                // Centered Velocity Purple Jump-to-Bottom Pill when user scrolls up
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isNearBottom && ui.activeMessages.isNotEmpty(),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                ) {
                    VelocityGlowBox(
                        active = true,
                        shape = RoundedCornerShape(99.dp),
                        glowColor = visuals.primary,
                        backgroundColor = Color(0xE8160C2E),
                        borderWidth = 2.dp,
                        modifier = Modifier
                            .clickable {
                                viewModel.soundEngine.playClick()
                                userPausedAutoScroll = false
                                scope.launch {
                                    val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                    listState.animateScrollToItem(target)
                                }
                            }
                            .testTag("jump_to_bottom_fab"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Jump to bottom",
                                tint = visuals.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Latest",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Antigravity Left-Edge Dots Navigator (tap/scrub any turn to preview & jump)
                if (!scrollCaptureActive) {
                    ChatDotsNavigator(
                        messages = ui.activeMessages,
                        listState = listState,
                        onJumpToIndex = { targetIdx ->
                            userPausedAutoScroll = true
                            scope.launch {
                                listState.animateScrollToItem(targetIdx.coerceIn(0, (ui.activeMessages.size - 1).coerceAtLeast(0)))
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 3.dp),
                    )
                }
            }
        }

        // Background Agent Tasks Live Bar (compact on mobile or when right panel is closed)
        if (!scrollCaptureActive && runningBgTaskCount > 0 && (!isWideScreen || !wideTasksPanelOpen)) {
            AgentBackgroundTasksBar(
                tasks = backgroundAgentTasks,
                onStopTask = { taskId ->
                    CelliumAgentTaskService.finishTask(context, taskId, status = "done", finalNote = "Stopped by user")
                    viewModel.stopStreaming()
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        // Offline Queued Status Strip ("Offline, sending later" with Stop/Cancel support)
        if (!scrollCaptureActive && isActiveSessionOfflineQueued) {
            Surface(
                color = CelAmber.copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 3.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = CelAmber, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Offline, sending later - auto-sends as soon as connection returns",
                        style = MaterialTheme.typography.labelSmall,
                        color = CelAmber,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { viewModel.stopStreaming() }) {
                        Text("Cancel", color = CelRedError, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Isolated Zero-Lag Composer Bar (hidden during Android/Samsung Scroll Capture)
        if (!scrollCaptureActive) {
            ContextMeterBar(
                usage = contextUsage,
                autoCompactEnabled = prefs.autoCompactEnabled,
                onCompactNow = { viewModel.compactFromMeter() },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            ChatComposerBar(
                personaName = persona.name,
                isStreaming = ui.isStreaming || isActiveSessionOfflineQueued,
                promptTemplates = ui.promptTemplates,
                pendingImages = pendingImages,
                pendingFile = pendingFile,
                pendingVideo = pendingVideo,
                injectedText = injectedComposerText,
                onClearInjectedText = { injectedComposerText = null },
                onPastedBitmap = { bmp ->
                    if (pendingImages.size < 5) {
                        val slotId = UUID.randomUUID().toString()
                        pendingImages = pendingImages + PendingImageAttachment(id = slotId, bitmap = null, isCompressing = true)
                        scope.launch {
                            val compressed = withContext(Dispatchers.IO) {
                                DocumentExtractor.compressBitmapToFullHd(bmp)
                            }
                            viewModel.soundEngine.playPop()
                            pendingImages = pendingImages.map { item ->
                                if (item.id == slotId) item.copy(bitmap = compressed, isCompressing = false) else item
                            }
                        }
                    }
                },
                onRemoveImageAt = { idx ->
                    pendingImages = pendingImages.filterIndexed { i, _ -> i != idx }
                    previewPendingImageIdx?.let { openIdx ->
                        previewPendingImageIdx = when {
                            openIdx == idx -> null
                            openIdx > idx -> openIdx - 1
                            else -> openIdx
                        }
                    }
                },
                onToggleSeeOnceAt = { idx ->
                    pendingImages = pendingImages.mapIndexed { i, item ->
                        if (i == idx) item.copy(isSeeOnce = !item.isSeeOnce) else item
                    }
                },
                onPreviewPendingImageAt = { idx ->
                    if (pendingImages.getOrNull(idx)?.bitmap != null) {
                        previewPendingImageIdx = idx
                    }
                },
                onClearFile = { pendingFile = null },
                onPreviewPendingFile = {
                    if (pendingFile != null) previewPendingFile = pendingFile
                },
                onClearVideo = { pendingVideo = null },
                onPickImage = {
                    multiPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onPickVideo = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                onTakePhoto = {
                    val camOk = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (camOk) launchCameraCapture()
                    else cameraPermLauncher.launch(Manifest.permission.CAMERA)
                },
                onPickFile = {
                    filePicker.launch(arrayOf("*/*"))
                },
                onStartVoiceInput = {
                    val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (micOk) startVoiceRecording()
                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onCancelVoiceInput = cancelVoiceRecording,
                onStopVoiceInput = stopVoiceRecording,
                onStopVoiceAndSend = stopVoiceAndSend,
                autoSendAfterInject = autoSendAfterVoice,
                onConsumedAutoSend = { autoSendAfterVoice = false },
                isRecordingVoice = isRecordingVoice,
                isTranscribingVoice = isTranscribingVoice,
                recordingSeconds = recordingSeconds,
                recordingEngineLabel = recordingEngineLabel,
                initialDraft = initialChatDraft,
                onDraftChanged = remember(viewModel) { { draft: String -> viewModel.updateChatDraftText(draft) } },
                onOpenArena = onOpenArena,
                onStopStreaming = { viewModel.stopStreaming() },
                onSend = { text ->
                    userPausedAutoScroll = false
                    val readyItems = pendingImages.filter { !it.isCompressing && it.bitmap != null }
                    val file = pendingFile
                    val vid = pendingVideo
                    pendingImages = emptyList()
                    pendingFile = null
                    pendingVideo = null
                    previewPendingImageIdx = null
                    viewModel.sendMessage(
                        prompt = text,
                        attachmentBitmaps = readyItems.mapNotNull { it.bitmap },
                        attachedFile = file,
                        seeOnceFlags = readyItems.map { it.isSeeOnce },
                        attachedVideo = vid,
                    )
                },
            )
        }
            } // end Center Chat Canvas Column

            // Right Antigravity Background Agent Tasks Panel on wide / landscape screens
            if (isWideScreen && wideTasksPanelOpen && !scrollCaptureActive) {
                VerticalDivider(color = visuals.subtleBorder)
                AntigravityWideTasksPanel(
                    tasks = backgroundAgentTasks,
                    onStopTask = { taskId ->
                        CelliumAgentTaskService.finishTask(context, taskId, status = "done", finalNote = "Stopped by user")
                        viewModel.stopStreaming()
                    },
                    onClearCompleted = { CelliumAgentTaskService.clearCompletedTasks() },
                    onClose = { wideTasksPanelOpen = false },
                    modifier = Modifier
                        .width(264.dp)
                        .fillMaxHeight(),
                )
            }
        } // end Row
    } // end BoxWithConstraints

    ui.pendingGuard?.let { pending ->
        AgentCommandGuardDialog(
            pending = pending,
            onApprove = { viewModel.approvePendingAgentCommand(it) },
            onDeny = { viewModel.denyPendingAgentCommand() },
        )
    }

    if (showProviderSheet) {
        ProviderSearchDropdownSheet(
            savedProviders = ui.providers,
            activeProviderId = activeProv?.id,
            onSelectCatalogProvider = { viewModel.activateCatalogProvider(it) },
            onSelectSavedProviderModel = { pid, model -> viewModel.selectProvider(pid, model) },
            onFetchActiveModels = { viewModel.fetchLiveModels(it) },
            onOpenSettingsProviders = onOpenSettingsProviders,
            onDismiss = { showProviderSheet = false },
            hiddenProviderIds = prefs.hiddenProviderIds,
            starredModels = starredModels,
            onToggleHideProvider = { viewModel.toggleHideProvider(it) },
            onToggleStarModel = { pid, pname, model -> viewModel.toggleStarModel(pid, pname, model) },
            onRequestConfigureKey = { prov -> configuringProvider = prov },
        )
    }

    configuringProvider?.let { prov ->
        ProviderEditDialog(
            provider = prov,
            onDismiss = { configuringProvider = null },
            onSave = { updated ->
                scope.launch {
                    viewModel.saveProviderProfile(updated)
                    viewModel.selectProvider(updated.id, updated.selectedModel)
                }
                configuringProvider = null
            },
            onDelete = if (prov.isCustom) {
                {
                    viewModel.deleteCustomProvider(prov.id)
                    configuringProvider = null
                }
            } else null,
            onFetchModels = { draft -> viewModel.fetchLiveModels(draft) },
            starredModels = starredModels,
            onToggleStarModel = { pid, pname, model -> viewModel.toggleStarModel(pid, pname, model) },
        )
    }

    if (showModifySheet) {
        ContextModifySheet(
            config = prefs.contextModify,
            isOfflineProvider = isOfflineProvider,
            onSave = { cfg ->
                scope.launch {
                    viewModel.prefsStore.updateContextModify(cfg)
                    viewModel.showBanner("Context & Engine parameters updated.")
                }
            },
            onDismiss = { showModifySheet = false },
        )
    }

    if (showAgentOnboarding) {
        AlertDialog(
            onDismissRequest = {
                showAgentOnboarding = false
                scope.launch { viewModel.prefsStore.markAgentModeOnboardingSeen() }
                if (!prefs.agentWorkspacePrompted) showWorkspacePrompt = true
            },
            containerColor = Color(0xFF140D26),
            icon = { Icon(Icons.Rounded.Terminal, contentDescription = null, tint = CelEmeraldThought) },
            title = { Text("Cel Autonomous Agent Mode", color = CelTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Agent Mode empowers Cel with an autonomous Antigravity-style Read-Reason-Act execution loop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CelTextPrimary,
                    )
                    Text(
                        text = "• Reads project files & runs shell inspections via Shizuku or local sandbox.\n• Chains multi-step builds, edits, and verification tests automatically.\n• Guarded by Command Safety tiers: risky or destructive commands always ask your approval first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CelTextSecondary,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAgentOnboarding = false
                        scope.launch { viewModel.prefsStore.markAgentModeOnboardingSeen() }
                        if (!prefs.agentWorkspacePrompted) showWorkspacePrompt = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                ) {
                    Text("Got It", maxLines = 1, softWrap = false)
                }
            },
        )
    }

    if (showQuickLockPinDialog) {
        AlertDialog(
            onDismissRequest = { showQuickLockPinDialog = false },
            containerColor = Color(0xFF140D26),
            icon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = CelAmber) },
            title = { Text("Set Vault PIN to Lock Chat", color = CelTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Create a 4-digit PIN to protect locked chats across Chat, Live Mode, and Floating Cel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CelTextSecondary,
                    )
                    OutlinedTextField(
                        value = quickLockPinInput,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) quickLockPinInput = it },
                        label = { Text("4-6 digit PIN") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    quickLockPinError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = CelRedError)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (quickLockPinInput.length < 4) {
                            quickLockPinError = "Enter at least 4 digits."
                        } else {
                            viewModel.setVaultPin(quickLockPinInput)
                            ui.activeSession?.let { viewModel.toggleLockSession(it) }
                            showQuickLockPinDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                ) {
                    Text("Set PIN & Lock", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuickLockPinDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showWorkspacePrompt) {
        var draftDir by remember(prefs.agentWorkspacePath) { mutableStateOf(prefs.agentWorkspacePath) }
        AlertDialog(
            onDismissRequest = {
                showWorkspacePrompt = false
                scope.launch { viewModel.prefsStore.updateAgentWorkspace(draftDir, prompted = true) }
            },
            containerColor = Color(0xFF140D26),
            icon = { Icon(Icons.Rounded.Folder, contentDescription = null, tint = CelEmeraldThought) },
            title = { Text("Agent Project Workspace", color = CelTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Choose where Cel's Shizuku Agent should create files and run project tasks. You can change this anytime in Settings -> Agent & Shizuku.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CelTextSecondary,
                    )
                    OutlinedTextField(
                        value = draftDir,
                        onValueChange = { draftDir = it },
                        label = { Text("Workspace Directory") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWorkspacePrompt = false
                        scope.launch {
                            viewModel.prefsStore.updateAgentWorkspace(draftDir, prompted = true)
                            viewModel.showBanner("Agent workspace set to ${draftDir.trim()}")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                ) {
                    Text("Save Workspace", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showWorkspacePrompt = false
                    scope.launch { viewModel.prefsStore.updateAgentWorkspace(prefs.agentWorkspacePath, prompted = true) }
                }) {
                    Text("Keep Default", maxLines = 1, softWrap = false)
                }
            },
        )
    }

    if (showSessionsSheet) {
        SessionsDrawerSheet(
            sessions = ui.sessions,
            activeSessionId = ui.activeSessionId,
            onSearchContent = { viewModel.searchSessionIdsByContent(it) },
            onSelect = { viewModel.selectSession(it) },
            onNewChat = { viewModel.startNewSession() },
            onOpenArena = onOpenArena,
            onOpenArenaSession = onOpenArenaSession,
            onTogglePin = { viewModel.togglePinSession(it) },
            onToggleArchive = { viewModel.toggleArchiveSession(it) },
            onDelete = { viewModel.deleteSession(it) },
            onRename = { session, newTitle -> viewModel.renameSession(session.id, newTitle) },
            onExportMd = {
                viewModel.exportActiveSessionMarkdown()?.let {
                    copyTextToClipboard(context, it)
                    viewModel.showBanner("Markdown transcript copied to clipboard.")
                }
            },
            onExportJson = {
                viewModel.exportActiveSessionJson()?.let {
                    copyTextToClipboard(context, it)
                    viewModel.showBanner("JSON transcript copied to clipboard.")
                }
            },
            onDismiss = { showSessionsSheet = false },
            hasVaultPin = prefs.vaultPinHash.isNotBlank(),
            onVerifyVaultPin = { viewModel.verifyVaultPin(it) },
            onSetVaultPin = { viewModel.setVaultPin(it) },
            onToggleLock = { viewModel.toggleLockSession(it) },
            onWipeLockedChats = { viewModel.wipeLockedChatsAndResetPin() },
            sendingSessions = ui.sendingSessions,
            offlineQueuedSessions = ui.offlineQueuedSessions,
            pendingActionSessions = ui.pendingActionSessions,
            unreadReplySessions = ui.unreadReplySessions,
        )
    }

    if (showPersonaSheet) {
        PersonaPickerSheet(
            activePersonaId = ui.activePersonaId,
            customPersonas = ui.customPersonas,
            onSelect = { viewModel.selectPersona(it) },
            onDismiss = { showPersonaSheet = false },
        )
    }

    viewingImagePath?.let { imgPath ->
        FullscreenImageViewerDialog(
            imagePath = imgPath,
            onDismiss = { viewingImagePath = null },
            onSaveToDownloads = { path -> viewModel.saveImageToDownloadsCellium(path) },
            onSaveAs = { path ->
                saveAsSourcePath = path
                val ext = File(path).extension.ifBlank { "png" }
                saveAsLauncher.launch("Cellium_${System.currentTimeMillis()}.$ext")
            },
        )
    }

    pendingArchiveConfirmFile?.let { archive ->
        AlertDialog(
            onDismissRequest = { pendingArchiveConfirmFile = null },
            containerColor = Color(0xFF140D26),
            icon = { Icon(Icons.Rounded.Terminal, contentDescription = null, tint = CelAmber) },
            title = { Text("Archive Requires Agent Mode", color = CelTextPrimary) },
            text = {
                Text(
                    text = "\"${archive.fileName}\" is a compressed archive. Turning on Agent Mode lets Cel unpack and inspect its files in your project workspace.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingArchiveConfirmFile = null
                        viewModel.enableAgentModeAndAttachArchive(archive) { updated ->
                            pendingFile = updated
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                ) {
                    Text("Turn ON Agent Mode", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingArchiveConfirmFile = null
                        pendingFile = archive
                    },
                ) {
                    Text("Attach Listing Only", color = CelTextSecondary, maxLines = 1, softWrap = false)
                }
            },
        )
    }

    previewPendingFile?.let { fileItem ->
        DocumentPreviewDialog(
            fileName = fileItem.fileName,
            content = fileItem.content,
            onDismiss = { previewPendingFile = null },
        )
    }

    previewPendingImageIdx?.let { idx ->
        val pendingItem = pendingImages.getOrNull(idx)
        val bmp = pendingItem?.bitmap
        if (pendingItem != null && bmp != null) {
            FullscreenBitmapViewerDialog(
                bitmap = bmp,
                isSeeOnce = pendingItem.isSeeOnce,
                onToggleSeeOnce = {
                    pendingImages = pendingImages.mapIndexed { i, it ->
                        if (i == idx) it.copy(isSeeOnce = !it.isSeeOnce) else it
                    }
                },
                onDismiss = { previewPendingImageIdx = null },
            )
        }
    }
}

@Composable
private fun StreamingAssistantBubble(
    personaName: String,
    providerName: String,
    thought: String,
    content: String,
    toolPills: List<String> = emptyList(),
    preToolContent: String = "",
    retryStatusText: String = "",
    codeWordWrap: Boolean = true,
    onImageClick: (String) -> Unit = {},
) {
    val visuals = LocalCelliumVisuals.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(visuals.glassSurface)
            .border(1.dp, visuals.activeBorder, RoundedCornerShape(18.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "$personaName · $providerName · streaming",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
            color = visuals.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (toolPills.isNotEmpty()) {
            ToolPillsStrip(pills = toolPills, active = true)
        }
        if (retryStatusText.isNotBlank()) {
            Surface(
                color = CelAmber.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = retryStatusText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = CelAmber,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (thought.isNotBlank()) ThoughtAccordion(thought = thought)
        if (preToolContent.isNotBlank()) {
            PreToolAccordion(
                content = preToolContent,
                codeWordWrap = codeWordWrap,
                onImageClick = onImageClick,
            )
        }
        if (content.isNotBlank()) {
            InlineRichMessageContent(
                text = content,
                codeWordWrap = codeWordWrap,
                onImageClick = onImageClick,
            )
        } else if (retryStatusText.isBlank() && toolPills.isEmpty()) {
            Text("Thinking...", style = MaterialTheme.typography.bodySmall, color = CelTextSecondary)
        }
    }
}

@Composable
private fun EmptyChatHero(
    personaName: String,
    personaIconKey: String,
    personaTagline: String,
    providerName: String,
    mood: String,
    avatarGender: String,
    highFps: Boolean,
    onQuickPrompt: (String) -> Unit,
    onOpenArena: () -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    val context = LocalContext.current
    var avatarLibrary by remember { mutableStateOf<AvatarLibrary?>(null) }
    LaunchedEffect(context) {
        avatarLibrary = withContext(Dispatchers.IO) { AvatarLibrary.load(context) }
    }
    val expr = remember(avatarLibrary, avatarGender, mood) {
        val baseName = when (mood.lowercase()) {
            "happy" -> "Happy"
            "thinking" -> "Thinking"
            "sad" -> "Sad"
            "surprised" -> "Surprised"
            else -> "Neutral"
        }
        avatarLibrary?.get(avatarGender, baseName, "Base")
            ?: avatarLibrary?.get(avatarGender, "Happy", "Base")
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        DotMatrixAvatarCanvas(
            expression = expr,
            scale = 1.0f,
            showGrid = false,
            highFps = highFps,
            modifier = Modifier.size(132.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VectorBadgeIcon(iconKey = personaIconKey, contentDescription = null, tint = visuals.primary, containerSize = 30.dp, iconSize = 17.dp)
            Text(
                text = personaName,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = CelTextPrimary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = personaTagline,
            style = MaterialTheme.typography.bodySmall,
            color = CelTextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Active Engine: $providerName",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
            color = CelLavender,
        )
        Spacer(Modifier.height(18.dp))
        GlassCard(contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quick Launch", style = MaterialTheme.typography.labelLarge, color = CelLavender)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlassPill(onClick = { onQuickPrompt("Hey Cel! Give me a quick rundown of what we can build today.") }) {
                        Text("Say hi to Cel", style = MaterialTheme.typography.labelSmall, color = CelTextPrimary, maxLines = 1, softWrap = false)
                    }
                    GlassPill(onClick = { onQuickPrompt("/web latest Android AI news") }) {
                        Text("/web search", style = MaterialTheme.typography.labelSmall, color = CelTextPrimary, maxLines = 1, softWrap = false)
                    }
                    GlassPill(onClick = onOpenArena) {
                        Icon(Icons.Rounded.Forum, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(14.dp))
                        Text("2-AI Arena", style = MaterialTheme.typography.labelSmall, color = CelTextPrimary, maxLines = 1, softWrap = false)
                    }
                    GlassPill(onClick = { onQuickPrompt("/illume neon obsidian cyberpunk library, liquid glass aesthetic") }) {
                        Text("/illume art", style = MaterialTheme.typography.labelSmall, color = CelTextPrimary, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AntigravityWideSessionsSidebar(
    sessions: List<SessionEntity>,
    activeSessionId: String?,
    sendingSessions: Set<String>,
    offlineQueuedSessions: Set<String>,
    pendingActionSessions: Set<String>,
    unreadReplySessions: Set<String>,
    onSelectSession: (String) -> Unit,
    onOpenArenaSession: (String) -> Unit,
    onNewChat: () -> Unit,
    onOpenFullDrawer: () -> Unit,
    onRenameSession: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val visuals = LocalCelliumVisuals.current
    var query by remember { mutableStateOf("") }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    val visible = remember(sessions, query) {
        val q = query.trim().lowercase()
        sessions.filter { !it.archived && !it.isLocked }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) || it.lastMessagePreview.lowercase().contains(q) }
    }
    Column(
        modifier = modifier
            .background(Color(0xCC0D081B))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Conversations",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = CelTextPrimary,
            )
            TextButton(onClick = onOpenFullDrawer) {
                Text("Vault & All", style = MaterialTheme.typography.labelSmall, color = CelLavender, maxLines = 1, softWrap = false)
            }
        }
        Button(
            onClick = onNewChat,
            colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("New Conversation", maxLines = 1, softWrap = false)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Filter chats...", style = MaterialTheme.typography.labelSmall) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = CelLavender, modifier = Modifier.size(16.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(visible, key = { "wide_sess_${it.id}" }) { s ->
                val isActive = s.id == activeSessionId
                val dotColor = when {
                    s.id in sendingSessions || s.id in offlineQueuedSessions -> Color(0xFFEF4444)
                    s.id in pendingActionSessions -> Color(0xFFA855F7)
                    s.id in unreadReplySessions -> Color(0xFF3B82F6)
                    else -> null
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isActive) visuals.primary.copy(alpha = 0.22f) else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (isActive) visuals.activeBorder else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .combinedClickable(
                            onClick = {
                                if (s.isArena) onOpenArenaSession(s.id) else onSelectSession(s.id)
                            },
                            onLongClick = {
                                renameTargetId = s.id
                                renameDraft = s.title
                            },
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (dotColor != null) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    }
                    if (s.pinned) {
                        Icon(Icons.Rounded.PushPin, contentDescription = null, tint = CelLavender, modifier = Modifier.size(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.title.ifBlank { "Untitled Chat" },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isActive) CelTextPrimary else CelTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (s.id in offlineQueuedSessions) "Offline, sending later" else "${s.messageCount} msgs",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontSize = 10.sp),
                            color = if (s.id in offlineQueuedSessions) CelAmber else CelTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        renameTargetId?.let { targetId ->
            AlertDialog(
                onDismissRequest = { renameTargetId = null },
                containerColor = Color(0xFF130B24),
                title = { Text("Rename chat", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary) },
                text = {
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it.take(120) },
                        label = { Text("Chat name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val newTitle = renameDraft.trim()
                        if (newTitle.isNotEmpty()) onRenameSession(targetId, newTitle)
                        renameTargetId = null
                    }) { Text("Save", color = CelLavender, fontWeight = FontWeight.SemiBold) }
                },
                dismissButton = {
                    TextButton(onClick = { renameTargetId = null }) { Text("Cancel", color = CelTextSecondary) }
                },
            )
        }
    }
}

@Composable
private fun AntigravityWideTasksPanel(
    tasks: List<AgentBackgroundTask>,
    onStopTask: (String) -> Unit,
    onClearCompleted: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visuals = LocalCelliumVisuals.current
    Column(
        modifier = modifier
            .background(Color(0xCC0D081B))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Agent Tasks",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = CelTextPrimary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tasks.any { it.status != "running" }) {
                    TextButton(onClick = onClearCompleted) {
                        Text("Clear", style = MaterialTheme.typography.labelSmall, color = CelLavender, maxLines = 1, softWrap = false)
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close tasks panel", tint = CelTextMuted, modifier = Modifier.size(16.dp))
                }
            }
        }
        HorizontalDivider(color = visuals.subtleBorder)
        if (tasks.isEmpty()) {
            Text(
                text = "No background agent tasks yet. Enable Agent Mode to run autonomous multi-step workflows that stay alive in the background.",
                style = MaterialTheme.typography.bodySmall,
                color = CelTextSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tasks, key = { it.id }) { task ->
                    val running = task.status == "running"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (running) visuals.primary.copy(alpha = 0.14f) else visuals.glassSurface)
                            .border(1.dp, if (running) visuals.activeBorder else visuals.subtleBorder, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (running) {
                                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = visuals.primary)
                            } else {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = CelEmeraldThought, modifier = Modifier.size(14.dp))
                            }
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = CelTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${task.elapsedSec}s",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = CelTextMuted,
                            )
                        }
                        Text(
                            text = task.currentAction,
                            style = MaterialTheme.typography.labelSmall,
                            color = CelTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (task.steps.isNotEmpty()) {
                            val doneCount = task.steps.count { it.done }
                            Text(
                                text = "$doneCount / ${task.steps.size} steps complete",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = CelLavender,
                            )
                        }
                        if (running) {
                            TextButton(
                                onClick = { onStopTask(task.id) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text("Stop Task", style = MaterialTheme.typography.labelSmall, color = CelRedError)
                            }
                        }
                    }
                }
            }
        }
    }
}
