package CelSuite.HenryJayz.Cellium.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.shizuku.CommandSafetyTier
import CelSuite.HenryJayz.Cellium.ui.components.MarkdownMessageContent
import CelSuite.HenryJayz.Cellium.ui.components.ThoughtAccordion
import CelSuite.HenryJayz.Cellium.ui.components.VelocityGlowBox
import CelSuite.HenryJayz.Cellium.ui.components.copyTextToClipboard
import CelSuite.HenryJayz.Cellium.ui.theme.CelAmberWarn
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelRedError
import CelSuite.HenryJayz.Cellium.ui.theme.CelSoftLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTerminalBg
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextMuted
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import java.io.File
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatMessageBubble(
    message: MessageEntity,
    personaName: String,
    branchInfo: BranchSlotInfo?,
    codeWordWrap: Boolean = true,
    agentModeEnabled: Boolean = false,
    speakingMessageId: String? = null,
    ttsLoadingMessageId: String? = null,
    onSwitchBranch: (String) -> Unit,
    onEditInPlace: (MessageEntity, String, Boolean) -> Unit,
    onEditAsBranch: (MessageEntity, String, Boolean) -> Unit,
    onRegenerate: (MessageEntity) -> Unit,
    onForkSession: (MessageEntity) -> Unit,
    onSpeak: (String) -> Unit,
    onDelete: (MessageEntity) -> Unit,
    onImageClick: (String) -> Unit = {},
    onSubmitCelQuestion: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val visuals = LocalCelliumVisuals.current
    val isUser = message.role == "user"
    val isTool = message.role == "tool"
    val isError = message.isError
    val isAgentCanvas = !isUser && agentModeEnabled && !isError && !message.isCompactSummary
    var showEditDialog by remember(message.id) { mutableStateOf(false) }
    var showSelectTextDialog by remember(message.id) { mutableStateOf(false) }
    var copiedJustNow by remember(message.id) { mutableStateOf(false) }
    var agentWorkExpanded by remember(message.id) { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(copiedJustNow) {
        if (copiedJustNow) {
            kotlinx.coroutines.delay(1500L)
            copiedJustNow = false
        }
    }

    if (showEditDialog) {
        EditMessageBranchDialog(
            message = message,
            onDismiss = { showEditDialog = false },
            onEditInPlace = { edited, regen ->
                showEditDialog = false
                onEditInPlace(message, edited, regen)
            },
            onEditAsBranch = { edited, regen ->
                showEditDialog = false
                onEditAsBranch(message, edited, regen)
            },
        )
    }

    if (showSelectTextDialog) {
        SelectMessageTextDialog(
            title = if (isUser) "Select Text · You" else "Select Text · ${message.speakerLabel.ifBlank { personaName }}",
            text = message.content,
            onCopyAll = {
                copyTextToClipboard(context, message.content)
                showSelectTextDialog = false
            },
            onDismiss = { showSelectTextDialog = false },
        )
    }

    if (isTool) {
        ToolExecutionCard(message)
        return
    }

    val attachedImageFiles = remember(message.attachmentPath) {
        if (message.attachmentPath.isBlank()) {
            emptyList()
        } else {
            message.attachmentPath
                .split("\n")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .map { File(it) }
        }
    }

    val bubbleBg = when {
        isError -> CelRedError.copy(alpha = 0.14f)
        message.isCompactSummary -> visuals.primary.copy(alpha = 0.14f)
        isAgentCanvas -> Color.Transparent
        isUser -> visuals.primary.copy(alpha = (visuals.glassOpacity * 0.50f).coerceIn(0.16f, 0.56f))
        else -> visuals.glassSurface
    }
    val bubbleBorder = when {
        isError -> CelRedError.copy(alpha = 0.55f)
        message.isCompactSummary -> visuals.primary.copy(alpha = 0.85f)
        isAgentCanvas -> Color.Transparent
        isUser -> visuals.activeBorder
        else -> visuals.subtleBorder
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (message.isCompactSummary) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = visuals.primary.copy(alpha = 0.45f))
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = visuals.primary.copy(alpha = 0.22f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, visuals.primary.copy(alpha = 0.7f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.Compress, contentDescription = null, tint = visuals.primary, modifier = Modifier.size(13.dp))
                        Text(
                            text = "COMPACTED CONTEXT",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = visuals.primary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.weight(1f), color = visuals.primary.copy(alpha = 0.45f))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(if (isAgentCanvas) 8.dp else 18.dp))
                .background(bubbleBg)
                .then(
                    if (isAgentCanvas) Modifier
                    else Modifier.border(1.dp, bubbleBorder, RoundedCornerShape(18.dp))
                )
                .combinedClickable(
                    onClick = {},
                    onLongClick = { showSelectTextDialog = true },
                )
                .padding(horizontal = if (isAgentCanvas) 4.dp else 13.dp, vertical = if (isAgentCanvas) 6.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Single-line header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val leftLabel = if (isUser) {
                    "You"
                } else {
                    val speaker = message.speakerLabel.ifBlank { personaName }
                    val cleanModel = message.modelName.removePrefix("models/")
                    listOf(speaker, message.providerName, cleanModel)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                }
                if (isError) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Error",
                        tint = CelRedError,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = leftLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = if (isError) CelRedError else if (isUser) CelSoftLavender else visuals.primary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!isUser && message.latencyMs > 0L) {
                    val secStr = String.format(Locale.US, "%.1fs", message.latencyMs / 1000.0)
                    val tpsStr = if (message.tokensPerSec >= 1f) {
                        " · ${String.format(Locale.US, "%.0f", message.tokensPerSec)} t/s"
                    } else ""
                    val costStr = if (message.estimatedCostUsd >= 0.0001) {
                        " · $${String.format(Locale.US, "%.4f", message.estimatedCostUsd)}"
                    } else ""
                    Text(
                        text = "$secStr$tpsStr$costStr",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontSize = 10.sp,
                        ),
                        color = CelTextMuted,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (message.attachmentFileName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = visuals.primary.copy(alpha = 0.14f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, visuals.subtleBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = "Attached file",
                            tint = CelLavender,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = message.attachmentFileName,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = CelTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (attachedImageFiles.size == 1) {
                val imgFile = attachedImageFiles.first()
                AsyncImage(
                    model = imgFile,
                    contentDescription = "Attached image (tap to expand)",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onImageClick(imgFile.absolutePath) },
                )
            } else if (attachedImageFiles.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    attachedImageFiles.forEachIndexed { idx, file ->
                        AsyncImage(
                            model = file,
                            contentDescription = "Attached image ${idx + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(155.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, visuals.subtleBorder, RoundedCornerShape(12.dp))
                                .clickable { onImageClick(file.absolutePath) },
                        )
                    }
                }
            }

            val parsedPills = remember(message.toolPillsJson) {
                if (message.toolPillsJson.isBlank()) emptyList()
                else runCatching {
                    val arr = org.json.JSONArray(message.toolPillsJson)
                    List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
                }.getOrDefault(emptyList())
            }

            if (isAgentCanvas && (parsedPills.isNotEmpty() || message.thought.isNotBlank() || message.preToolContent.isNotBlank())) {
                val workedSec = (message.latencyMs / 1000L).coerceAtLeast(1L)
                val workedLabel = if (workedSec >= 60L) {
                    "Worked for ${workedSec / 60L}m ${workedSec % 60L}s"
                } else if (message.latencyMs > 0L) {
                    "Worked for ${workedSec}s"
                } else {
                    "Agent Steps (${parsedPills.size.coerceAtLeast(1)})"
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { agentWorkExpanded = !agentWorkExpanded }
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = workedLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = visuals.textSecondary,
                    )
                    Icon(
                        imageVector = if (agentWorkExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                        contentDescription = "Toggle agent work",
                        tint = visuals.textMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
                AnimatedVisibility(visible = agentWorkExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (parsedPills.isNotEmpty()) {
                            ToolPillsStrip(pills = parsedPills, active = false)
                        }
                        if (message.thought.isNotBlank()) {
                            ThoughtAccordion(thought = message.thought)
                        }
                        if (message.preToolContent.isNotBlank()) {
                            PreToolAccordion(
                                content = message.preToolContent,
                                codeWordWrap = codeWordWrap,
                                onImageClick = onImageClick,
                            )
                        }
                    }
                }
            } else {
                if (!isUser && parsedPills.isNotEmpty()) {
                    ToolPillsStrip(pills = parsedPills, active = false)
                }
                if (message.thought.isNotBlank()) {
                    ThoughtAccordion(thought = message.thought)
                }
                if (!isUser && message.preToolContent.isNotBlank()) {
                    PreToolAccordion(
                        content = message.preToolContent,
                        codeWordWrap = codeWordWrap,
                        onImageClick = onImageClick,
                    )
                }
            }

            if (isUser) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CelTextPrimary,
                )
            } else {
                val questionExtract = remember(message.content) {
                    CelSuite.HenryJayz.Cellium.ui.components.CelQuestionParser.extract(message.content)
                }
                val planExtract = remember(questionExtract.second) {
                    CelSuite.HenryJayz.Cellium.assistant.AgentPlanParser.extract(questionExtract.second)
                }
                if (planExtract.first != null) {
                    CelSuite.HenryJayz.Cellium.ui.components.AgentPlanChecklistCard(plan = planExtract.first!!)
                }
                if (planExtract.second.isNotBlank()) {
                    InlineRichMessageContent(
                        text = planExtract.second,
                        codeWordWrap = codeWordWrap,
                        onImageClick = onImageClick,
                    )
                }
                if (questionExtract.first != null) {
                    CelSuite.HenryJayz.Cellium.ui.components.CelQuestionCard(
                        block = questionExtract.first!!,
                        onSubmitAnswers = onSubmitCelQuestion,
                    )
                }
            }

            if (isError) {
                Button(
                    onClick = { onRegenerate(message) },
                    colors = ButtonDefaults.buttonColors(containerColor = CelRedError),
                    modifier = Modifier.testTag("error_retry_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Retry Request", maxLines = 1, softWrap = false)
                }
            }

            // Branch switcher + Action toolbar (Copy, Select Text, Edit w/ Branch Choice, Retry, Speak, Fork, Delete)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (branchInfo != null && branchInfo.total > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { branchInfo.prevId?.let(onSwitchBranch) },
                            enabled = branchInfo.prevId != null,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Rounded.ChevronLeft,
                                contentDescription = "Previous branch",
                                tint = CelTextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = "${branchInfo.currentIndex + 1}/${branchInfo.total}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = CelLavender,
                            maxLines = 1,
                            softWrap = false,
                        )
                        IconButton(
                            onClick = { branchInfo.nextId?.let(onSwitchBranch) },
                            enabled = branchInfo.nextId != null,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "Next branch",
                                tint = CelTextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.size(4.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = {
                            copyTextToClipboard(context, message.content)
                            copiedJustNow = true
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = if (copiedJustNow) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy",
                            tint = if (copiedJustNow) CelEmeraldThought else CelTextMuted,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(
                        onClick = { showSelectTextDialog = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = "Select text", tint = CelTextMuted, modifier = Modifier.size(17.dp))
                    }
                    IconButton(
                        onClick = { showEditDialog = true },
                        modifier = Modifier.size(36.dp).testTag("edit_msg_btn_${message.id}"),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit message", tint = CelTextMuted, modifier = Modifier.size(17.dp))
                    }
                    if (!isUser) {
                        IconButton(
                            onClick = { onRegenerate(message) },
                            modifier = Modifier.size(36.dp).testTag("retry_msg_btn_${message.id}"),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Retry response", tint = CelLavender, modifier = Modifier.size(17.dp))
                        }
                        val isTtsLoading = ttsLoadingMessageId == message.id
                        val isSpeakingThis = speakingMessageId == message.id
                        IconButton(
                            onClick = { onSpeak(message.content) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            when {
                                isTtsLoading -> CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = visuals.primary,
                                )
                                isSpeakingThis -> Icon(
                                    imageVector = Icons.Rounded.StopCircle,
                                    contentDescription = "Stop speaking",
                                    tint = visuals.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                else -> Icon(
                                    imageVector = Icons.Rounded.VolumeUp,
                                    contentDescription = "Speak aloud",
                                    tint = CelTextMuted,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { onForkSession(message) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.AccountTree, contentDescription = "Fork into new chat", tint = CelTextMuted, modifier = Modifier.size(17.dp))
                    }
                    IconButton(
                        onClick = { onDelete(message) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = CelTextMuted, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ToolPillsStrip(
    pills: List<String>,
    active: Boolean,
) {
    val visuals = LocalCelliumVisuals.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        pills.forEachIndexed { idx, label ->
            val icon = when {
                label.contains("web", ignoreCase = true) || label.contains("search", ignoreCase = true) -> Icons.Rounded.Language
                label.contains("image", ignoreCase = true) || label.contains("inspect", ignoreCase = true) -> Icons.Rounded.ImageSearch
                label.contains("shell", ignoreCase = true) || label.contains("shizuku", ignoreCase = true) -> Icons.Rounded.Terminal
                label.contains("action", ignoreCase = true) || label.contains("android", ignoreCase = true) -> Icons.Rounded.PhoneAndroid
                else -> Icons.Rounded.AutoAwesome
            }
            val isLatestActive = active && idx == pills.lastIndex
            if (isLatestActive) {
                VelocityGlowBox(
                    active = true,
                    shape = RoundedCornerShape(99.dp),
                    glowColor = visuals.primary,
                    backgroundColor = visuals.primary.copy(alpha = 0.14f),
                    borderWidth = 1.6.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(icon, contentDescription = null, tint = visuals.primary, modifier = Modifier.size(13.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = visuals.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = visuals.primary.copy(alpha = 0.12f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, visuals.primary.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(icon, contentDescription = null, tint = visuals.primary, modifier = Modifier.size(13.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = visuals.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PreToolAccordion(
    content: String,
    codeWordWrap: Boolean = true,
    onImageClick: (String) -> Unit = {},
) {
    val visuals = LocalCelliumVisuals.current
    var expanded by remember(content) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(visuals.primary.copy(alpha = 0.08f))
            .border(1.dp, visuals.primary.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = visuals.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Pre-think",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = visuals.primary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse Pre-think" else "Expand Pre-think",
                tint = visuals.textMuted,
                modifier = Modifier.size(16.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
            ) {
                InlineRichMessageContent(
                    text = content,
                    codeWordWrap = codeWordWrap,
                    onImageClick = onImageClick,
                )
            }
        }
    }
}

@Composable
private fun SelectMessageTextDialog(
    title: String,
    text: String,
    onCopyAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF140D26),
        title = { Text(title, color = CelTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Long-press and drag below to select any specific part of this message:",
                    style = MaterialTheme.typography.labelSmall,
                    color = CelTextMuted,
                )
                SelectionContainer {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CelTextPrimary,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onCopyAll) {
                Text("Copy All", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", maxLines = 1, softWrap = false)
            }
        },
    )
}

@Composable
private fun EditMessageBranchDialog(
    message: MessageEntity,
    onDismiss: () -> Unit,
    onEditInPlace: (String, Boolean) -> Unit,
    onEditAsBranch: (String, Boolean) -> Unit,
) {
    val isUser = message.role == "user"
    var draft by remember(message.id) { mutableStateOf(message.content) }
    var regenerateReply by remember(message.id) { mutableStateOf(isUser) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF140D26),
        title = {
            Text(
                text = if (isUser) "Edit Your Message" else "Edit Cel's Reply",
                color = CelTextPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 240.dp),
                    label = { Text("Message content") },
                )
                if (isUser) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { regenerateReply = !regenerateReply },
                    ) {
                        Checkbox(checked = regenerateReply, onCheckedChange = { regenerateReply = it })
                        Text(
                            text = "Regenerate Cel's reply after saving",
                            style = MaterialTheme.typography.bodySmall,
                            color = CelTextSecondary,
                        )
                    }
                }
                Text(
                    text = "Overwrite this bubble in place or create a sibling branch you can switch between.",
                    style = MaterialTheme.typography.labelSmall,
                    color = CelTextMuted,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onEditInPlace(draft, regenerateReply) },
                    enabled = draft.isNotBlank(),
                    modifier = Modifier.testTag("edit_in_place_button"),
                ) {
                    Text("Edit", maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = { onEditAsBranch(draft, regenerateReply) },
                    enabled = draft.isNotBlank(),
                    modifier = Modifier.testTag("edit_as_branch_button"),
                ) {
                    Text("Branch", maxLines = 1, softWrap = false)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", maxLines = 1, softWrap = false) }
        },
    )
}

@Composable
private fun ToolExecutionCard(message: MessageEntity) {
    val context = LocalContext.current
    val badgeColor = when (message.toolStatus) {
        "approved" -> CelEmeraldThought
        "blocked" -> CelRedError
        else -> CelAmberWarn
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CelTerminalBg)
            .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = badgeColor, modifier = Modifier.size(16.dp))
                Text(
                    text = "${message.providerName.ifBlank { "AGENT SHELL" }.uppercase()} · ${message.toolStatus.uppercase()}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = badgeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = {
                    val payload = buildString {
                        if (message.toolCommand.isNotBlank()) appendLine("$ ${message.toolCommand}")
                        if (message.toolOutput.isNotBlank()) append(message.toolOutput)
                    }.trim()
                    if (payload.isNotBlank()) copyTextToClipboard(context, payload)
                },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy shell output", tint = CelTextMuted, modifier = Modifier.size(14.dp))
            }
        }
        if (message.toolCommand.isNotBlank()) {
            SelectionContainer {
                Text(
                    text = "$ ${message.toolCommand}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                    color = CelSoftLavender,
                )
            }
        }
        if (message.toolOutput.isNotBlank()) {
            SelectionContainer {
                Text(
                    text = message.toolOutput.take(2400),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, lineHeight = 16.sp),
                    color = CelTextSecondary,
                )
            }
        }
    }
}

@Composable
fun AgentCommandGuardDialog(
    pending: PendingAgentGuard,
    onApprove: (String) -> Unit,
    onDeny: () -> Unit,
) {
    var editableCmd by remember(pending) { mutableStateOf(pending.assessment.command) }
    val tier = pending.assessment.tier
    val tierColor = when (tier) {
        CommandSafetyTier.SAFE -> CelEmeraldThought
        CommandSafetyTier.CAUTION -> CelAmberWarn
        CommandSafetyTier.BLOCKED -> CelRedError
    }
    AlertDialog(
        onDismissRequest = onDeny,
        containerColor = Color(0xFF140D26),
        icon = { Icon(Icons.Rounded.Security, contentDescription = null, tint = tierColor) },
        title = { Text("Agent Command Guard · ${tier.name}", color = CelTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(pending.assessment.reason, style = MaterialTheme.typography.bodySmall, color = CelTextSecondary)
                OutlinedTextField(
                    value = editableCmd,
                    onValueChange = { editableCmd = it },
                    label = { Text("Shell command (editable)") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            if (tier != CommandSafetyTier.BLOCKED) {
                Button(
                    onClick = { onApprove(editableCmd) },
                    colors = ButtonDefaults.buttonColors(containerColor = tierColor),
                ) { Text("Run Command", color = Color.Black, maxLines = 1, softWrap = false) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDeny) {
                Text(if (tier == CommandSafetyTier.BLOCKED) "Dismiss" else "Deny", maxLines = 1, softWrap = false)
            }
        },
    )
}

private sealed class InlineContentSegment {
    data class Markdown(val text: String) : InlineContentSegment()
    data class Image(val path: String) : InlineContentSegment()
    data class Loading(val label: String) : InlineContentSegment()
}

private val INLINE_MARKER_REGEX = Regex("""\[\[CELLIUM_IMG(_LOADING)?:([^\]]+)]]""")

private fun parseInlineSegments(raw: String): List<InlineContentSegment> {
    if (!raw.contains("[[CELLIUM_IMG")) {
        return listOf(InlineContentSegment.Markdown(raw))
    }
    val segments = mutableListOf<InlineContentSegment>()
    var cursor = 0
    for (match in INLINE_MARKER_REGEX.findAll(raw)) {
        val before = raw.substring(cursor, match.range.first).trim()
        if (before.isNotEmpty()) {
            segments.add(InlineContentSegment.Markdown(before))
        }
        val isLoading = match.groupValues[1].isNotEmpty()
        val payload = match.groupValues[2].trim()
        if (isLoading) {
            segments.add(InlineContentSegment.Loading(payload))
        } else if (payload.isNotEmpty()) {
            segments.add(InlineContentSegment.Image(payload))
        }
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        val tail = raw.substring(cursor).trim()
        if (tail.isNotEmpty()) {
            segments.add(InlineContentSegment.Markdown(tail))
        }
    }
    return segments
}

/**
 * Renders assistant markdown with inline [[CELLIUM_IMG:<path>]] and [[CELLIUM_IMG_LOADING:<label>]]
 * markers right at the exact position where Cel placed each Illume or Web photo.
 */
@Composable
fun InlineRichMessageContent(
    text: String,
    codeWordWrap: Boolean,
    onImageClick: (String) -> Unit = {},
) {
    val visuals = LocalCelliumVisuals.current
    val segments = remember(text) { parseInlineSegments(text) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        segments.forEach { seg ->
            when (seg) {
                is InlineContentSegment.Markdown -> {
                    MarkdownMessageContent(text = seg.text, defaultWordWrap = codeWordWrap)
                }
                is InlineContentSegment.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(visuals.primary.copy(alpha = 0.14f))
                            .border(1.dp, visuals.activeBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = visuals.primary,
                        )
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = CelLavender, modifier = Modifier.size(16.dp))
                        Text(
                            text = seg.label.ifBlank { "Generating inline image..." },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = CelTextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is InlineContentSegment.Image -> {
                    val file = remember(seg.path) { File(seg.path) }
                    if (file.exists()) {
                        AsyncImage(
                            model = file,
                            contentDescription = "Inline image (tap to expand)",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, visuals.activeBorder, RoundedCornerShape(14.dp))
                                .clickable { onImageClick(file.absolutePath) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pure OLED black fullscreen image viewer with pinch-to-zoom, pan, double-tap zoom,
 * instant Save to Downloads/Cellium, Save As document picker, and X close button.
 */
@Composable
fun FullscreenImageViewerDialog(
    imagePath: String,
    onDismiss: () -> Unit,
    onSaveToDownloads: (String) -> Unit,
    onSaveAs: (String) -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    val file = remember(imagePath) { File(imagePath) }
    var scale by remember(imagePath) { mutableFloatStateOf(1f) }
    var offset by remember(imagePath) { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(imagePath) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                        )
                    }
                    .pointerInput(imagePath) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            offset = if (nextScale <= 1.02f) {
                                Offset.Zero
                            } else {
                                offset + pan
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = file,
                    contentDescription = "Fullscreen image preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                )
            }

            // Floating Top Action Bar: Save (Downloads/Cellium), Save As, Close (X)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .background(Color(0x99000000))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = visuals.primary.copy(alpha = 0.28f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, visuals.activeBorder),
                        modifier = Modifier
                            .clickable { onSaveToDownloads(imagePath) }
                            .testTag("viewer_save_downloads_btn"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = "Save to Downloads/Cellium", tint = Color.White, modifier = Modifier.size(17.dp))
                            Text("Save", style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1, softWrap = false)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0x33FFFFFF),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x55FFFFFF)),
                        modifier = Modifier
                            .clickable { onSaveAs(imagePath) }
                            .testTag("viewer_save_as_btn"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.SaveAs, contentDescription = "Save As", tint = Color.White, modifier = Modifier.size(17.dp))
                            Text("Save As", style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1, softWrap = false)
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x55FFFFFF))
                        .testTag("viewer_close_btn"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close fullscreen viewer", tint = Color.White)
                }
            }
        }
    }
}
