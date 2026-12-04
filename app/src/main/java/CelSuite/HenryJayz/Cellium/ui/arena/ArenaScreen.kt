package CelSuite.HenryJayz.Cellium.ui.arena

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalog
import CelSuite.HenryJayz.Cellium.data.BuiltInPersonas
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.ui.chat.CelliumViewModel
import CelSuite.HenryJayz.Cellium.ui.chat.PersonaPickerSheet
import CelSuite.HenryJayz.Cellium.ui.chat.ProviderSearchDropdownSheet
import CelSuite.HenryJayz.Cellium.ui.components.GlassCard
import CelSuite.HenryJayz.Cellium.ui.components.MarkdownMessageContent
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    var input by remember { mutableStateOf("") }
    var showHamburgerMenu by remember { mutableStateOf(false) }
    var pickingProviderForSlot by remember { mutableStateOf<String?>(null) }
    var pickingPersonaForSlot by remember { mutableStateOf<String?>(null) }
    var configuringProviderForSlot by remember { mutableStateOf<Pair<String, ProviderProfileEntity>?>(null) }
    var actionMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var selectTextMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var editingMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var exportNotice by remember { mutableStateOf<String?>(null) }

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
            .windowInsetsPadding(WindowInsets.safeDrawing),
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
                    Text(
                        text = when {
                            arena.isRunning && arena.isPaused -> "Paused · Tap Resume or send a message"
                            arena.isRunning -> "Live · AI ${arena.activeSpeaker.ifBlank { arena.nextTurnSlot }} speaking"
                            else -> "Long-press any bubble to edit, copy, or re-send"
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
                ArenaSlotCard(
                    slotLabel = "AI ${participant.slot}",
                    accent = accent,
                    providerName = provName,
                    modelName = participant.modelName,
                    personaName = persona.name,
                    personaIconKey = persona.iconKey,
                    isSpeaking = arena.activeSpeaker == participant.slot,
                    canRemove = arena.participants.size > 2,
                    onRemove = { viewModel.arenaController.removeParticipant(participant.slot) },
                    onPickProvider = { pickingProviderForSlot = participant.slot },
                    onPickPersona = { pickingPersonaForSlot = participant.slot },
                    modifier = if (arena.participants.size == 2) Modifier.width(172.dp) else Modifier.width(162.dp),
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
                    items(arena.messages, key = { it.id }) { msg ->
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
                                modifier = Modifier.fillMaxWidth(),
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
                                        text = msg.modelName.take(20),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = visuals.textMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            MarkdownMessageContent(
                                text = msg.content,
                                defaultWordWrap = prefs.codeWordWrap,
                            )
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
                                if (arena.retryStatusText.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = arena.retryStatusText,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = CelAmber,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                MarkdownMessageContent(
                                    text = arena.streamingContent.ifBlank { "..." },
                                    defaultWordWrap = prefs.codeWordWrap,
                                )
                            }
                        }
                    }
                }
            }
        }

        // User Injection Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Send a topic or chime in anytime...") },
                modifier = Modifier.weight(1f).testTag("arena_input_field"),
                maxLines = 3,
            )
            IconButton(
                onClick = {
                    val toSend = input.trim()
                    if (toSend.isNotEmpty()) {
                        input = ""
                        viewModel.arenaController.sendUserPromptAndRun(toSend, autoContinue = true)
                    }
                },
                enabled = input.isNotBlank(),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (input.isNotBlank()) visuals.primary else Color(0xFF2D2246))
                    .testTag("arena_send_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send to Arena", tint = Color.White)
            }
        }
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
        var draft by remember(msg.id) { mutableStateOf(msg.content) }
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            containerColor = Color(0xFF140D26),
            title = { Text("Edit ${msg.speakerLabel.ifBlank { "Message" }}", color = CelTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Bubble content") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 240.dp),
                    )
                    Text(
                        text = "Save updates this bubble in place. Edit & Re-send deletes subsequent turns and lets the next AI respond to this edited bubble.",
                        style = MaterialTheme.typography.labelSmall,
                        color = CelTextMuted,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.arenaController.editArenaMessage(msg, draft, resendAfter = false)
                            editingMessage = null
                        },
                        enabled = draft.isNotBlank(),
                    ) {
                        Text("Save", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            viewModel.arenaController.editArenaMessage(msg, draft, resendAfter = true)
                            editingMessage = null
                        },
                        enabled = draft.isNotBlank(),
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
    accent: Color,
    providerName: String,
    modelName: String,
    personaName: String,
    personaIconKey: String,
    isSpeaking: Boolean,
    canRemove: Boolean = false,
    onRemove: () -> Unit = {},
    onPickProvider: () -> Unit,
    onPickPersona: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visuals = LocalCelliumVisuals.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSpeaking) accent.copy(alpha = 0.22f) else visuals.glassSurface)
            .border(if (isSpeaking) 1.5.dp else 1.dp, accent.copy(alpha = if (isSpeaking) 0.9f else 0.45f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onPickPersona),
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
            if (canRemove) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove $slotLabel",
                    tint = visuals.textMuted,
                    modifier = Modifier.size(15.dp).clickable(onClick = onRemove),
                )
            }
        }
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
