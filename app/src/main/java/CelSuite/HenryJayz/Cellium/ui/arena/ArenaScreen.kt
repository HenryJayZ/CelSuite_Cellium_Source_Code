package CelSuite.HenryJayz.Cellium.ui.arena

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalog
import CelSuite.HenryJayz.Cellium.assistant.AgentPlanParser
import CelSuite.HenryJayz.Cellium.core.CelliumSttEngine
import CelSuite.HenryJayz.Cellium.core.DocumentExtractor
import CelSuite.HenryJayz.Cellium.core.VideoProcessor
import CelSuite.HenryJayz.Cellium.data.BuiltInPersonas
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.ui.chat.AgentCommandGuardDialog
import CelSuite.HenryJayz.Cellium.ui.chat.AttachedTextFile
import CelSuite.HenryJayz.Cellium.ui.chat.CelliumViewModel
import CelSuite.HenryJayz.Cellium.ui.chat.ChatComposerBar
import CelSuite.HenryJayz.Cellium.ui.chat.DocumentPreviewDialog
import CelSuite.HenryJayz.Cellium.ui.chat.FullscreenBitmapViewerDialog
import CelSuite.HenryJayz.Cellium.ui.chat.FullscreenImageViewerDialog
import CelSuite.HenryJayz.Cellium.ui.chat.InlineRichMessageContent
import CelSuite.HenryJayz.Cellium.ui.chat.MessageDetailsDialog
import CelSuite.HenryJayz.Cellium.ui.chat.PendingImageAttachment
import CelSuite.HenryJayz.Cellium.ui.chat.PersonaPickerSheet
import CelSuite.HenryJayz.Cellium.ui.chat.PreToolAccordion
import CelSuite.HenryJayz.Cellium.ui.chat.ProviderSearchDropdownSheet
import CelSuite.HenryJayz.Cellium.ui.components.ThoughtAccordion
import CelSuite.HenryJayz.Cellium.ui.chat.ToolExecutionCard
import CelSuite.HenryJayz.Cellium.ui.chat.ToolPillsStrip
import CelSuite.HenryJayz.Cellium.ui.components.AgentPlanChecklistCard
import CelSuite.HenryJayz.Cellium.ui.components.CelQuestionCard
import CelSuite.HenryJayz.Cellium.ui.components.CelQuestionParser
import CelSuite.HenryJayz.Cellium.ui.components.GlassCard
import CelSuite.HenryJayz.Cellium.ui.components.VectorBadgeIcon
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
import java.util.UUID

private val ARENA_SLOT_ACCENTS = listOf(
    Color(0xFFA855F7), // A - Violet
    Color(0xFF38BDF8), // B - Cyan
    Color(0xFF10B981), // C - Emerald
    Color(0xFFF59E0B), // D - Amber
    Color(0xFFEC4899), // E - Pink
    Color(0xFF6366F1), // F - Indigo
    Color(0xFF14B8A6), // G - Teal
    Color(0xFFF43F5E), // H - Rose
)

private fun slotAccent(slot: String, index: Int, primary: Color): Color {
    if (index == 0 || slot == "A") return primary
    return ARENA_SLOT_ACCENTS[index % ARENA_SLOT_ACCENTS.size]
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArenaScreen(
    viewModel: CelliumViewModel,
    initialSessionId: String? = null,
    onBack: () -> Unit,
    onOpenSettingsProviders: () -> Unit,
) {
    BackHandler {
        viewModel.arenaController.pause()
        onBack()
    }

    val context = LocalContext.current
    val visuals = LocalCelliumVisuals.current
    val scope = rememberCoroutineScope()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val arena by viewModel.arenaController.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    var showHamburgerMenu by remember { mutableStateOf(false) }
    var pickingProviderForSlot by remember { mutableStateOf<String?>(null) }
    var pickingPersonaForSlot by remember { mutableStateOf<String?>(null) }
    var configuringProviderForSlot by remember { mutableStateOf<Pair<String, ProviderProfileEntity>?>(null) }
    var actionMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var selectTextMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var editingMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var exportNotice by remember { mutableStateOf<String?>(null) }

    // Upload attachments & Fullscreen Viewer state (matching ChatScreen)
    var pendingImages by remember { mutableStateOf<List<PendingImageAttachment>>(emptyList()) }
    var pendingFile by remember { mutableStateOf<AttachedTextFile?>(null) }
    var pendingVideo by remember { mutableStateOf<VideoProcessor.AttachedVideo?>(null) }
    var previewPendingFile by remember { mutableStateOf<AttachedTextFile?>(null) }
    var pendingArchiveConfirmFile by remember { mutableStateOf<AttachedTextFile?>(null) }
    var viewingFileMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var viewingDetailsMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var previewPendingImageIdx by remember { mutableStateOf<Int?>(null) }
    var viewingImagePath by remember { mutableStateOf<String?>(null) }
    var saveAsSourcePath by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    // Voice STT state (matching ChatScreen)
    var injectedComposerText by remember { mutableStateOf<String?>(null) }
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
                exportNotice = "Ignored background noise/music."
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
        val sr = CelliumSttEngine.createBestDeviceSpeechRecognizer(context)
        if (sr == null) {
            exportNotice = "Device speech recognition service not available on this phone."
            return
        }
        runCatching {
            deviceRecognizer?.setRecognitionListener(null)
            deviceRecognizer?.cancel()
            deviceRecognizer?.destroy()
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
                exportNotice = "Add your ${opt.label} API key in Settings -> Voice & Audio first."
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
                            exportNotice = "STT error: ${msg.ifBlank { "Failed" }}"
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
        else exportNotice = "Microphone permission required for voice input."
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
                    exportNotice = "Could not decode image."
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
            val photoFile = File(camDir, "cel_arena_cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
            pendingCameraUri = uri
            takePhotoLauncher.launch(uri)
        }.onFailure { err ->
            exportNotice = "Could not open camera: ${err.localizedMessage}"
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCameraCapture()
        else exportNotice = "Camera permission is required to take a photo."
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
        if (uris.isNotEmpty()) enqueueCompressedUris(uris)
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importVideoAttachment(
                uri = uri,
                onLoaded = { loaded -> pendingVideo = loaded },
                onUpdated = { updated -> if (pendingVideo?.id == updated.id) pendingVideo = updated },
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

    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                val payload = viewModel.arenaController.exportArenaJson()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(payload.toByteArray(Charsets.UTF_8))
                        }
                        true
                    }.getOrDefault(false)
                }
                exportNotice = if (ok) "Exported Arena transcript as .JSON" else "Failed to write .JSON file."
            }
        }
    }

    val exportMdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) {
            scope.launch {
                val payload = viewModel.arenaController.exportArenaMarkdown()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(payload.toByteArray(Charsets.UTF_8))
                        }
                        true
                    }.getOrDefault(false)
                }
                exportNotice = if (ok) "Exported Arena transcript as .MD" else "Failed to write .MD file."
            }
        }
    }

    val starredModels = remember(prefs.starredModelsJson) {
        viewModel.prefsStore.decodeStarredModels(prefs.starredModelsJson)
    }

    LaunchedEffect(initialSessionId) {
        viewModel.arenaController.ensureArenaSession(initialSessionId)
    }

    LaunchedEffect(arena.messages.size, arena.streamingContent.isNotEmpty()) {
        val count = arena.messages.size + if (arena.activeSpeaker.isNotEmpty()) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    val allPersonas = ui.allPersonaSpecs

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
    ) {
        // Header with SVG Hamburger Menu
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                IconButton(onClick = { viewModel.arenaController.pause(); onBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = visuals.textPrimary)
                }
                VectorBadgeIcon(iconKey = "forum", contentDescription = null, tint = Color(0xFF38BDF8), containerSize = 32.dp, iconSize = 18.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Arena Mode · ${arena.participants.size}-AI Group Chat",
                        style = MaterialTheme.typography.titleSmall,
                        color = visuals.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val nextIdx = arena.participants.indexOfFirst { it.slot == arena.nextTurnSlot }.coerceAtLeast(0)
                    val nextPart = arena.participants.getOrNull(nextIdx)
                    val nextPersonaName = nextPart?.let { np ->
                        allPersonas.firstOrNull { it.id == np.personaId }?.name
                            ?: BuiltInPersonas.ALL[nextIdx % BuiltInPersonas.ALL.size].name
                    } ?: "AI"
                    Text(
                        text = when {
                            arena.isRunning && arena.isPaused -> "Paused · Next: #${nextIdx + 1} $nextPersonaName (tap AI to switch)"
                            arena.isRunning -> "Live · AI ${arena.activeSpeaker.ifBlank { arena.nextTurnSlot }} speaking"
                            else -> "Next: #${nextIdx + 1} $nextPersonaName · Tap AI for next turn, # to reorder"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = CelLavender,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Box {
                IconButton(
                    onClick = {
                        viewModel.soundEngine.playClick()
                        showHamburgerMenu = true
                    },
                    modifier = Modifier.testTag("arena_hamburger_menu_button"),
                ) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Arena Menu", tint = CelLavender)
                }
                DropdownMenu(
                    expanded = showHamburgerMenu,
                    onDismissRequest = { showHamburgerMenu = false },
                ) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, tint = visuals.primary) },
                        text = { Text("New Arena") },
                        onClick = {
                            showHamburgerMenu = false
                            viewModel.arenaController.startFreshArena()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = Color(0xFF10B981)) },
                        text = { Text("Add AI (${arena.participants.size}/8)") },
                        enabled = arena.participants.size < 8,
                        onClick = {
                            showHamburgerMenu = false
                            viewModel.arenaController.addParticipant()
                        },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.Code, contentDescription = null, tint = Color(0xFF38BDF8)) },
                        text = { Text("Export as .JSON") },
                        enabled = arena.messages.isNotEmpty(),
                        onClick = {
                            showHamburgerMenu = false
                            exportJsonLauncher.launch("Cellium_Arena_${System.currentTimeMillis()}.json")
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null, tint = CelAmber) },
                        text = { Text("Export as .MD") },
                        enabled = arena.messages.isNotEmpty(),
                        onClick = {
                            showHamburgerMenu = false
                            exportMdLauncher.launch("Cellium_Arena_${System.currentTimeMillis()}.md")
                        },
                    )
                }
            }
        }

        // Scrollable Multi-AI Participant Strip (2 to 8 competing AIs)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            arena.participants.forEachIndexed { idx, participant ->
                val provName = ui.providers.firstOrNull { it.id == participant.providerId }?.name
                    ?: ProviderCatalog.byId(participant.providerId)?.name ?: "Provider ${participant.slot}"
                val persona = allPersonas.firstOrNull { it.id == participant.personaId }
                    ?: BuiltInPersonas.ALL[idx % BuiltInPersonas.ALL.size]
                val accent = slotAccent(participant.slot, idx, visuals.primary)
                val isSpeaking = arena.activeSpeaker == participant.slot
                val isNextTurn = arena.nextTurnSlot == participant.slot && !isSpeaking
                ArenaSlotCard(
                    slotLabel = "AI ${participant.slot}",
                    orderIndex = idx,
                    totalCount = arena.participants.size,
                    accent = accent,
                    providerName = provName,
                    modelName = participant.modelName,
                    personaName = persona.name,
                    personaIconKey = persona.iconKey,
                    isSpeaking = isSpeaking,
                    isNextTurn = isNextTurn,
                    canRemove = arena.participants.size > 2,
                    onSelectNextTurn = { viewModel.arenaController.setNextTurnSlot(participant.slot) },
                    onMoveToOrder = { targetIdx -> viewModel.arenaController.moveParticipant(participant.slot, targetIdx) },
                    onRemove = { viewModel.arenaController.removeParticipant(participant.slot) },
                    onPickProvider = { pickingProviderForSlot = participant.slot },
                    onPickPersona = { pickingPersonaForSlot = participant.slot },
                    modifier = if (arena.participants.size == 2) Modifier.width(176.dp) else Modifier.width(166.dp),
                )
            }
            if (arena.participants.size < 8) {
                Surface(
                    onClick = { viewModel.arenaController.addParticipant() },
                    shape = RoundedCornerShape(14.dp),
                    color = visuals.glassSurface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, visuals.subtleBorder),
                    modifier = Modifier.height(74.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = "Add AI", tint = CelLavender, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.height(2.dp))
                        Text("Add AI", style = MaterialTheme.typography.labelSmall, color = visuals.textSecondary, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Playback Controls Bar (Single-line buttons)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (arena.isRunning && !arena.isPaused) {
                Button(
                    onClick = { viewModel.arenaController.pause() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                    modifier = Modifier.weight(1f).testTag("arena_pause_button"),
                ) {
                    Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Pause", maxLines = 1, softWrap = false)
                }
            } else {
                Button(
                    onClick = { viewModel.arenaController.resume() },
                    enabled = arena.messages.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = CelEmeraldThought),
                    modifier = Modifier.weight(1f).testTag("arena_resume_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(if (arena.isPaused) "Resume" else "Auto Talk", color = Color.Black, maxLines = 1, softWrap = false)
                }
            }
            OutlinedButton(
                onClick = { viewModel.arenaController.stepOnce() },
                enabled = arena.messages.isNotEmpty() && (!arena.isRunning || arena.isPaused),
                modifier = Modifier.testTag("arena_step_button"),
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Step", maxLines = 1, softWrap = false)
            }
            if (arena.isRunning) {
                OutlinedButton(
                    onClick = { viewModel.arenaController.stop() },
                    modifier = Modifier.testTag("arena_stop_button"),
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, tint = CelRedError, modifier = Modifier.size(16.dp))
                    Text("Stop", color = CelRedError, maxLines = 1, softWrap = false)
                }
            }
        }

        exportNotice?.let { note ->
            Surface(
                color = CelEmeraldThought.copy(alpha = 0.16f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(note, style = MaterialTheme.typography.labelSmall, color = CelEmeraldThought, modifier = Modifier.weight(1f))
                    IconButton(onClick = { exportNotice = null }, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = CelEmeraldThought, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        arena.errorMessage?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.labelSmall,
                color = CelRedError,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            )
        }

        // Conversation Feed
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (arena.messages.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Rounded.Forum, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Start a ${arena.participants.size}-AI Group Chat", style = MaterialTheme.typography.titleMedium, color = visuals.textPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Add up to 8 AIs, send a topic below, and watch them debate or collaborate turn-by-turn. Long-press any bubble to select text, edit in place, or edit & re-send.",
                        style = MaterialTheme.typography.bodySmall,
                        color = visuals.textSecondary,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(arena.messages, key = { _, m -> m.id }) { msgIdx, msg ->
                        if (msg.role == "tool") {
                            ToolExecutionCard(msg)
                            return@itemsIndexed
                        }
                        val isUser = msg.role == "user"
                        val slotLetter = Regex("""^AI\s+([A-Z0-9]+)""").find(msg.speakerLabel)?.groupValues?.getOrNull(1)
                        val slotIdx = arena.participants.indexOfFirst { it.slot == slotLetter }.coerceAtLeast(0)
                        val accent = if (isUser) CelEmeraldThought else slotAccent(slotLetter ?: "A", slotIdx, visuals.primary)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isUser) accent.copy(alpha = 0.16f) else visuals.glassSurface)
                                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        viewModel.soundEngine.playClick()
                                        actionMessage = msg
                                    },
                                )
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { viewingDetailsMessage = msg }
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = msg.speakerLabel.ifBlank { if (isUser) "You" else "AI" },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!isUser && msg.modelName.isNotBlank()) {
                                    Text(
                                        text = msg.modelName.removePrefix("models/").take(20),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = visuals.textMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }

                            val seeOnceCount = remember(msg.attachmentPath) {
                                if (msg.attachmentPath.isBlank()) 0
                                else msg.attachmentPath.lines().count { it.trim() == "SEE_ONCE_VIEWED" }
                            }
                            if (seeOnceCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF2B184B),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFA855F7).copy(alpha = 0.65f)),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.VisibilityOff,
                                            contentDescription = null,
                                            tint = Color(0xFFD8B4FE),
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Text(
                                            text = if (seeOnceCount == 1) "1 · See-once photo (Viewed)" else "$seeOnceCount · See-once photos (Viewed)",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = Color(0xFFE9D5FF),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }

                            val attachedPaths = remember(msg.attachmentPath) {
                                msg.attachmentPath.lines().map { it.trim() }.filter { it.isNotEmpty() && it != "SEE_ONCE_VIEWED" }
                            }
                            if (attachedPaths.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    attachedPaths.forEach { p ->
                                        val file = File(p)
                                        if (file.exists()) {
                                            AsyncImage(
                                                model = file,
                                                contentDescription = "Attached image",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(132.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .border(1.dp, visuals.subtleBorder, RoundedCornerShape(10.dp))
                                                    .clickable { viewingImagePath = file.absolutePath },
                                            )
                                        }
                                    }
                                }
                            }
                            if (msg.attachmentFileName.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = visuals.primary.copy(alpha = 0.14f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, visuals.subtleBorder),
                                    modifier = Modifier.clickable { viewingFileMessage = msg },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.Description, contentDescription = "Preview attached file", tint = CelLavender, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = msg.attachmentFileName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = CelTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Text(
                                            text = "Tap to view",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = CelLavender,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }

                            val parsedPills = remember(msg.toolPillsJson) {
                                if (msg.toolPillsJson.isBlank()) emptyList()
                                else runCatching {
                                    val arr = org.json.JSONArray(msg.toolPillsJson)
                                    List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
                                }.getOrDefault(emptyList())
                            }
                            if (!isUser && parsedPills.isNotEmpty()) {
                                ToolPillsStrip(pills = parsedPills, active = false)
                            }
                            if (!isUser && msg.thought.isNotBlank()) {
                                ThoughtAccordion(thought = msg.thought)
                            }
                            if (!isUser && msg.preToolContent.isNotBlank()) {
                                PreToolAccordion(
                                    content = msg.preToolContent,
                                    codeWordWrap = prefs.codeWordWrap,
                                    onImageClick = { viewingImagePath = it },
                                )
                            }

                            if (isUser) {
                                Text(
                                    text = msg.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CelTextPrimary,
                                )
                            } else {
                                val questionExtract = remember(msg.content) {
                                    CelQuestionParser.extract(msg.content)
                                }
                                val planExtract = remember(questionExtract.second) {
                                    AgentPlanParser.extract(questionExtract.second)
                                }
                                if (planExtract.first != null) {
                                    AgentPlanChecklistCard(plan = planExtract.first!!)
                                }
                                if (planExtract.second.isNotBlank()) {
                                    InlineRichMessageContent(
                                        text = planExtract.second,
                                        codeWordWrap = prefs.codeWordWrap,
                                        onImageClick = { viewingImagePath = it },
                                    )
                                }
                                questionExtract.first?.let { qBlock ->
                                    val answeredLater = remember(arena.messages.size, msgIdx, qBlock.title) {
                                        arena.messages.drop(msgIdx + 1).any { m ->
                                            m.role == "user" && m.content.startsWith("My answers for **${qBlock.title}**")
                                        }
                                    }
                                    CelQuestionCard(
                                        block = qBlock,
                                        alreadySubmitted = answeredLater,
                                        onSubmitAnswers = { summary ->
                                            viewModel.arenaController.sendUserPromptAndRun(summary, autoContinue = true)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (arena.activeSpeaker.isNotEmpty()) {
                        item(key = "arena_streaming") {
                            val activeIdx = arena.participants.indexOfFirst { it.slot == arena.activeSpeaker }.coerceAtLeast(0)
                            val accent = slotAccent(arena.activeSpeaker, activeIdx, visuals.primary)
                            GlassCard(highlighted = true, contentPadding = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "AI ${arena.activeSpeaker} is replying...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = accent,
                                )
                                if (arena.streamingToolPills.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    ToolPillsStrip(pills = arena.streamingToolPills, active = true)
                                }
                                if (arena.streamingPreToolContent.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    PreToolAccordion(
                                        content = arena.streamingPreToolContent,
                                        codeWordWrap = prefs.codeWordWrap,
                                        onImageClick = { viewingImagePath = it },
                                    )
                                }
                                if (arena.retryStatusText.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = arena.retryStatusText,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = CelAmber,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                val streamPlan = remember(arena.streamingContent) {
                                    val cleanQ = arena.streamingContent
                                        .replace(Regex("""\[CelQuestion][\s\S]*?(?:\[/CelQuestion]|$)""", RegexOption.IGNORE_CASE), "")
                                        .trim()
                                    AgentPlanParser.extract(cleanQ)
                                }
                                if (streamPlan.first != null) {
                                    AgentPlanChecklistCard(plan = streamPlan.first!!)
                                    Spacer(Modifier.height(4.dp))
                                }
                                InlineRichMessageContent(
                                    text = streamPlan.second.ifBlank { arena.streamingContent.ifBlank { "..." } },
                                    codeWordWrap = prefs.codeWordWrap,
                                    onImageClick = { viewingImagePath = it },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Full Arena Injection Bar (supports Camera, Photos, Video, Files, Voice Mic & Prompt Templates)
        ChatComposerBar(
            personaName = "Arena",
            isStreaming = false,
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
                if (pendingImages.getOrNull(idx)?.bitmap != null) previewPendingImageIdx = idx
            },
            onClearFile = { pendingFile = null },
            onPreviewPendingFile = { if (pendingFile != null) previewPendingFile = pendingFile },
            onClearVideo = { pendingVideo = null },
            onPickImage = { multiPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onPickVideo = { videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
            onTakePhoto = {
                val camOk = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (camOk) launchCameraCapture() else cameraPermLauncher.launch(Manifest.permission.CAMERA)
            },
            onPickFile = { filePicker.launch(arrayOf("*/*")) },
            onStartVoiceInput = {
                val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (micOk) startVoiceRecording() else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
            onOpenArena = {},
            onStopStreaming = { viewModel.arenaController.stop() },
            placeholderOverride = "Topic, file, photo, or voice to chime in...",
            enableSlashCommands = false,
            onSend = { toSend ->
                val readyItems = pendingImages.filter { !it.isCompressing && it.bitmap != null }
                val file = pendingFile
                val vid = pendingVideo
                pendingImages = emptyList()
                pendingFile = null
                pendingVideo = null
                previewPendingImageIdx = null
                viewModel.arenaController.sendUserPromptAndRun(
                    text = toSend,
                    autoContinue = true,
                    attachmentBitmaps = readyItems.mapNotNull { it.bitmap },
                    attachedFile = file,
                    seeOnceFlags = readyItems.map { it.isSeeOnce },
                    attachedVideo = vid,
                )
            },
        )
    }

    viewingImagePath?.let { imgPath ->
        FullscreenImageViewerDialog(
            imagePath = imgPath,
            onDismiss = { viewingImagePath = null },
            onSaveToDownloads = { path -> viewModel.saveImageToDownloadsCellium(path) },
            onSaveAs = { path ->
                saveAsSourcePath = path
                saveAsLauncher.launch("Cellium_Arena_${System.currentTimeMillis()}.png")
            },
        )
    }

    previewPendingImageIdx?.let { openIdx ->
        val item = pendingImages.getOrNull(openIdx)
        val bmp = item?.bitmap
        if (bmp != null) {
            FullscreenBitmapViewerDialog(
                bitmap = bmp,
                isSeeOnce = item.isSeeOnce,
                onToggleSeeOnce = {
                    pendingImages = pendingImages.mapIndexed { i, cur ->
                        if (i == openIdx) cur.copy(isSeeOnce = !cur.isSeeOnce) else cur
                    }
                },
                onDismiss = { previewPendingImageIdx = null },
            )
        } else {
            previewPendingImageIdx = null
        }
    }

    previewPendingFile?.let { file ->
        DocumentPreviewDialog(
            fileName = file.fileName,
            content = file.content,
            onDismiss = { previewPendingFile = null },
        )
    }

    viewingFileMessage?.let { msg ->
        DocumentPreviewDialog(
            fileName = msg.attachmentFileName,
            content = msg.attachmentFileContent,
            onDismiss = { viewingFileMessage = null },
        )
    }

    viewingDetailsMessage?.let { msg ->
        val slotLetter = Regex("""^AI\s+([A-Z0-9]+)""").find(msg.speakerLabel)?.groupValues?.getOrNull(1)
        val part = arena.participants.firstOrNull { it.slot == slotLetter }
        val detailsPersona = part?.let { p ->
            allPersonas.firstOrNull { it.id == p.personaId }?.name
        } ?: msg.speakerLabel.ifBlank { "AI" }
        MessageDetailsDialog(
            message = msg,
            personaName = detailsPersona,
            onDismiss = { viewingDetailsMessage = null },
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
                    text = "\"${archive.fileName}\" is a compressed archive. Turning on Agent Mode lets Arena AIs unpack and inspect its files in your project workspace.",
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

    arena.pendingGuard?.let { pending ->
        AgentCommandGuardDialog(
            pending = pending,
            onApprove = { editedCmd -> viewModel.arenaController.approvePendingArenaCommand(editedCmd) },
            onDeny = { viewModel.arenaController.denyPendingArenaCommand() },
        )
    }

    // Long-press Bubble Action Dialog
    actionMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { actionMessage = null },
            containerColor = Color(0xFF140D26),
            title = {
                Text(
                    text = msg.speakerLabel.ifBlank { if (msg.role == "user") "You" else "AI" },
                    color = CelTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            actionMessage = null
                            selectTextMessage = msg
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Select & Copy Text")
                    }
                    OutlinedButton(
                        onClick = {
                            copyTextToClipboard(context, msg.content)
                            actionMessage = null
                            exportNotice = "Copied bubble text to clipboard."
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Copy Entire Bubble")
                    }
                    Button(
                        onClick = {
                            actionMessage = null
                            editingMessage = msg
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Edit / Edit & Re-send")
                    }
                    OutlinedButton(
                        onClick = {
                            actionMessage = null
                            viewModel.arenaController.deleteArenaMessage(msg)
                            exportNotice = "Deleted message from Arena."
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CelRedError),
                        modifier = Modifier.fillMaxWidth().testTag("arena_delete_message"),
                    ) {
                        Text("Delete This Message")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { actionMessage = null }) { Text("Close") }
            },
        )
    }

    // Select Text Dialog
    selectTextMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { selectTextMessage = null },
            containerColor = Color(0xFF140D26),
            title = { Text("Select Text · ${msg.speakerLabel.ifBlank { "Bubble" }}", color = CelTextPrimary) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SelectionContainer {
                        Text(msg.content, style = MaterialTheme.typography.bodyMedium, color = CelTextPrimary)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    copyTextToClipboard(context, msg.content)
                    selectTextMessage = null
                }) { Text("Copy All") }
            },
            dismissButton = {
                TextButton(onClick = { selectTextMessage = null }) { Text("Done") }
            },
        )
    }

    // Edit Bubble / Edit & Re-send Dialog
    editingMessage?.let { msg ->
        val isUserMsg = msg.role == "user"
        var draft by remember(msg.id) { mutableStateOf(msg.content) }
        var draftThought by remember(msg.id) { mutableStateOf(msg.thought) }
        var imagePaths by remember(msg.id) {
            mutableStateOf(
                msg.attachmentPath
                    .split("\n")
                    .map { it.trim() }
                    .filter { it.isNotBlank() && it != "SEE_ONCE_VIEWED" }
            )
        }
        var keepFile by remember(msg.id) { mutableStateOf(msg.attachmentFileName.isNotBlank()) }
        val canSave = draft.isNotBlank() || draftThought.isNotBlank() || imagePaths.isNotEmpty() || keepFile

        AlertDialog(
            onDismissRequest = { editingMessage = null },
            containerColor = Color(0xFF140D26),
            title = { Text("Edit ${msg.speakerLabel.ifBlank { "Message" }}", color = CelTextPrimary) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (imagePaths.isNotEmpty() || keepFile) {
                        Text(
                            text = "Attachments (tap X to remove)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = CelLavender,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            imagePaths.forEachIndexed { idx, path ->
                                Box(modifier = Modifier.size(64.dp)) {
                                    AsyncImage(
                                        model = File(path),
                                        contentDescription = "Attached image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, CelLavender.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .align(Alignment.TopEnd)
                                            .clip(CircleShape)
                                            .background(CelRedError)
                                            .clickable {
                                                imagePaths = imagePaths.filterIndexed { i, _ -> i != idx }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = Color.White, modifier = Modifier.size(12.dp))
                                    }
                                }
                            }
                            if (keepFile && msg.attachmentFileName.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF241642),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, CelLavender.copy(alpha = 0.5f)),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.Description, contentDescription = null, tint = CelLavender, modifier = Modifier.size(14.dp))
                                        Text(
                                            text = msg.attachmentFileName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = CelTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        IconButton(
                                            onClick = { keepFile = false },
                                            modifier = Modifier.size(20.dp),
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Remove file", tint = CelRedError, modifier = Modifier.size(13.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!isUserMsg || msg.thought.isNotBlank()) {
                        OutlinedTextField(
                            value = draftThought,
                            onValueChange = { draftThought = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp, max = 160.dp),
                            label = { Text("Thought Process (optional)") },
                        )
                    }

                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Bubble content") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 220.dp),
                    )
                    Text(
                        text = "Save updates this bubble in place. Re-send deletes subsequent turns and lets the next AI respond to this edited bubble.",
                        style = MaterialTheme.typography.labelSmall,
                        color = CelTextMuted,
                    )
                }
            },
            confirmButton = {
                val joinedPaths = imagePaths.joinToString("\n")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.arenaController.editArenaMessage(
                                message = msg,
                                newContent = draft,
                                resendAfter = false,
                                newThought = draftThought,
                                updatedAttachmentPath = joinedPaths,
                                keepFile = keepFile,
                            )
                            editingMessage = null
                        },
                        enabled = canSave,
                    ) {
                        Text("Save", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            viewModel.arenaController.editArenaMessage(
                                message = msg,
                                newContent = draft,
                                resendAfter = true,
                                newThought = draftThought,
                                updatedAttachmentPath = joinedPaths,
                                keepFile = keepFile,
                            )
                            editingMessage = null
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Re-send", maxLines = 1, softWrap = false)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) { Text("Cancel") }
            },
        )
    }

    pickingProviderForSlot?.let { slot ->
        val current = arena.participants.firstOrNull { it.slot == slot }
        ProviderSearchDropdownSheet(
            savedProviders = ui.providers,
            activeProviderId = current?.providerId ?: arena.providerAId,
            onSelectCatalogProvider = { entry ->
                viewModel.ensureCatalogProviderSaved(entry)
                val saved = ui.providers.firstOrNull { it.id == entry.id }
                val resolvedModel = saved?.selectedModel?.takeIf { it.isNotBlank() }
                    ?: entry.defaultModel.takeIf { it.isNotBlank() }
                    ?: ""
                viewModel.arenaController.updateParticipant(
                    slot = slot,
                    providerId = entry.id,
                    model = resolvedModel,
                    personaId = current?.personaId ?: "default",
                )
            },
            onSelectSavedProviderModel = { pid, model ->
                viewModel.arenaController.updateParticipant(
                    slot = slot,
                    providerId = pid,
                    model = model,
                    personaId = current?.personaId ?: "default",
                )
            },
            onFetchActiveModels = { viewModel.fetchLiveModels(it) },
            onOpenSettingsProviders = onOpenSettingsProviders,
            onDismiss = { pickingProviderForSlot = null },
            hiddenProviderIds = prefs.hiddenProviderIds,
            starredModels = starredModels,
            onToggleHideProvider = { viewModel.toggleHideProvider(it) },
            onToggleStarModel = { pid, pname, model -> viewModel.toggleStarModel(pid, pname, model) },
            onRequestConfigureKey = { prov -> configuringProviderForSlot = slot to prov },
            dismissOnProviderPick = false,
        )
    }

    configuringProviderForSlot?.let { (slot, prov) ->
        val current = arena.participants.firstOrNull { it.slot == slot }
        ProviderEditDialog(
            provider = prov,
            onDismiss = { configuringProviderForSlot = null },
            onSave = { updated ->
                scope.launch {
                    viewModel.saveProviderProfile(updated)
                    viewModel.arenaController.updateParticipant(
                        slot = slot,
                        providerId = updated.id,
                        model = updated.selectedModel,
                        personaId = current?.personaId ?: "default",
                    )
                }
                configuringProviderForSlot = null
            },
            onDelete = if (prov.isCustom) {
                {
                    viewModel.deleteCustomProvider(prov.id)
                    configuringProviderForSlot = null
                }
            } else null,
            onFetchModels = { draft -> viewModel.fetchLiveModels(draft) },
            starredModels = starredModels,
            onToggleStarModel = { pid, pname, model -> viewModel.toggleStarModel(pid, pname, model) },
        )
    }

    pickingPersonaForSlot?.let { slot ->
        val current = arena.participants.firstOrNull { it.slot == slot }
        PersonaPickerSheet(
            activePersonaId = current?.personaId ?: arena.personaAId,
            customPersonas = ui.customPersonas,
            onSelect = { pid ->
                viewModel.arenaController.updateParticipant(
                    slot = slot,
                    providerId = current?.providerId ?: arena.providerAId,
                    model = current?.modelName ?: arena.modelA,
                    personaId = pid,
                )
            },
            onDismiss = { pickingPersonaForSlot = null },
        )
    }
}

@Composable
private fun ArenaSlotCard(
    slotLabel: String,
    orderIndex: Int,
    totalCount: Int,
    accent: Color,
    providerName: String,
    modelName: String,
    personaName: String,
    personaIconKey: String,
    isSpeaking: Boolean,
    isNextTurn: Boolean,
    canRemove: Boolean = false,
    onSelectNextTurn: () -> Unit,
    onMoveToOrder: (Int) -> Unit,
    onRemove: () -> Unit = {},
    onPickProvider: () -> Unit,
    onPickPersona: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visuals = LocalCelliumVisuals.current
    var showOrderMenu by remember { mutableStateOf(false) }
    val highlighted = isSpeaking || isNextTurn

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    isSpeaking -> accent.copy(alpha = 0.24f)
                    isNextTurn -> accent.copy(alpha = 0.14f)
                    else -> visuals.glassSurface
                }
            )
            .border(
                width = if (highlighted) 1.6.dp else 1.dp,
                color = when {
                    isSpeaking -> accent.copy(alpha = 0.95f)
                    isNextTurn -> accent.copy(alpha = 0.85f)
                    else -> accent.copy(alpha = 0.42f)
                },
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onSelectNextTurn)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Top strip: Numeric speaking order dropdown (#1, #2, ...) + LIVE/NEXT pill + Remove
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box {
                Surface(
                    onClick = { showOrderMenu = true },
                    shape = RoundedCornerShape(7.dp),
                    color = accent.copy(alpha = 0.22f),
                    modifier = Modifier.testTag("arena_order_badge_${orderIndex + 1}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = "#${orderIndex + 1}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = visuals.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Reorder AI position",
                            tint = accent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showOrderMenu,
                    onDismissRequest = { showOrderMenu = false },
                ) {
                    for (pos in 0 until totalCount) {
                        val isCurrent = pos == orderIndex
                        DropdownMenuItem(
                            leadingIcon = if (isCurrent) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, tint = visuals.primary, modifier = Modifier.size(16.dp)) }
                            } else null,
                            text = {
                                Text(
                                    text = "Order #${pos + 1}" + if (pos == 0) " (First)" else if (pos == totalCount - 1) " (Last)" else "",
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                showOrderMenu = false
                                onMoveToOrder(pos)
                            },
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isSpeaking || isNextTurn) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isSpeaking) accent.copy(alpha = 0.30f) else CelEmeraldThought.copy(alpha = 0.22f),
                    ) {
                        Text(
                            text = if (isSpeaking) "LIVE" else "NEXT",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = if (isSpeaking) accent else CelEmeraldThought,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                if (canRemove) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove $slotLabel",
                        tint = visuals.textMuted,
                        modifier = Modifier.size(15.dp).clickable(onClick = onRemove),
                    )
                }
            }
        }

        // Persona selector row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onPickPersona)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            VectorBadgeIcon(iconKey = personaIconKey, contentDescription = null, tint = accent, containerSize = 22.dp, iconSize = 13.dp)
            Text(
                text = "$slotLabel · $personaName",
                style = MaterialTheme.typography.labelMedium,
                color = visuals.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = "Change Persona",
                tint = visuals.textMuted,
                modifier = Modifier.size(14.dp),
            )
        }

        // Provider / model pill
        Surface(
            onClick = onPickProvider,
            shape = RoundedCornerShape(8.dp),
            color = accent.copy(alpha = 0.14f),
        ) {
            val cleanModel = modelName.removePrefix("models/").substringAfterLast('/').ifBlank { "select model" }
            val shortProv = providerName.substringBefore(" (").trim()
            Text(
                text = "${cleanModel.take(16)} · ${shortProv.take(10)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = CelLavender,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}
