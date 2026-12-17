package CelSuite.HenryJayz.Cellium.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextMuted
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChatTurnNavItem(
    val turnIndex: Int,
    val listIndex: Int,
    val userPrompt: String,
    val assistantPreview: String,
    val timestampMs: Long,
)

private fun buildTurnNavItems(messages: List<MessageEntity>): List<ChatTurnNavItem> {
    if (messages.isEmpty()) return emptyList()
    val turns = mutableListOf<ChatTurnNavItem>()
    var i = 0
    while (i < messages.size) {
        val m = messages[i]
        if (m.role == "user") {
            val userIdx = i
            val userText = cleanPreviewText(m.content)
            var assistantText = ""
            var j = i + 1
            while (j < messages.size && messages[j].role != "user") {
                if (messages[j].role == "assistant" && messages[j].content.isNotBlank()) {
                    assistantText = cleanPreviewText(messages[j].content)
                }
                j++
            }
            turns += ChatTurnNavItem(
                turnIndex = turns.size,
                listIndex = userIdx,
                userPrompt = userText.ifBlank { "Attachment / prompt" },
                assistantPreview = assistantText,
                timestampMs = m.createdAtMs,
            )
            i = j
        } else {
            i++
        }
    }
    return turns
}

private fun cleanPreviewText(raw: String): String {
    return raw
        .replace(Regex("""\[AGENT_PLAN][\s\S]*?\[/AGENT_PLAN]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\[CelQuestion][\s\S]*?\[/CelQuestion]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""```[\s\S]*?```"""), "[code]")
        .replace(Regex("""[*_`#>]+"""), "")
        .replace(Regex("""\s+"""), " ")
        .trim()
}

/**
 * Antigravity-style vertical dots navigator along the left edge of the chat timeline.
 * Tap or scrub vertically across dots to preview any conversation turn and jump straight to it.
 */
@Composable
fun ChatDotsNavigator(
    messages: List<MessageEntity>,
    listState: LazyListState,
    onJumpToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val turns = remember(messages) { buildTurnNavItems(messages) }
    if (turns.size < 2) return

    val visuals = LocalCelliumVisuals.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val activeTurnIdx by remember(turns, listState) {
        derivedStateOf {
            val firstVisible = listState.firstVisibleItemIndex
            var best = 0
            for (idx in turns.indices) {
                if (turns[idx].listIndex <= firstVisible + 1) {
                    best = idx
                } else {
                    break
                }
            }
            best
        }
    }

    var scrubbingTurnIdx by remember { mutableStateOf<Int?>(null) }
    var railHeightPx by remember { mutableIntStateOf(1) }

    // Cap visible dots at 28 sampled evenly so extremely long 200-turn chats stay crisp & touchable
    val displayedTurns = remember(turns) {
        if (turns.size <= 28) turns
        else {
            val maxDots = 28
            List(maxDots) { slot ->
                val mapped = ((slot.toFloat() / (maxDots - 1).coerceAtLeast(1)) * (turns.size - 1)).toInt()
                    .coerceIn(0, turns.lastIndex)
                turns[mapped]
            }.distinctBy { it.turnIndex }
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Vertical dot rail with generous 44.dp touch target for effortless tapping & scrubbing
        Box(
            modifier = Modifier
                .widthIn(min = 44.dp)
                .onSizeChanged { railHeightPx = it.height.coerceAtLeast(1) }
                .pointerInput(displayedTurns) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        fun pickIdx(y: Float): Int {
                            val h = railHeightPx.coerceAtLeast(1).toFloat()
                            val fraction = (y / h).coerceIn(0f, 1f)
                            return (fraction * displayedTurns.lastIndex).toInt().coerceIn(0, displayedTurns.lastIndex)
                        }
                        var currentSlot = pickIdx(down.position.y)
                        scrubbingTurnIdx = currentSlot
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                val target = displayedTurns.getOrNull(currentSlot)
                                scrubbingTurnIdx = null
                                if (target != null) {
                                    onJumpToIndex(target.listIndex)
                                }
                                break
                            }
                            currentSlot = pickIdx(change.position.y)
                            scrubbingTurnIdx = currentSlot
                            change.consume()
                        }
                    }
                }
                .padding(start = 2.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color(0xC4110B1F))
                    .border(1.dp, visuals.subtleBorder, RoundedCornerShape(99.dp))
                    .padding(horizontal = 7.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                displayedTurns.forEachIndexed { slot, item ->
                    val isScrubbing = scrubbingTurnIdx == slot
                    val isCurrent = scrubbingTurnIdx == null && item.turnIndex == activeTurnIdx
                    val dotColor = when {
                        isScrubbing -> visuals.primary
                        isCurrent -> CelLavender
                        else -> CelTextMuted.copy(alpha = 0.6f)
                    }
                    Box(
                        modifier = Modifier
                            .size(
                                width = if (isScrubbing) 9.dp else if (isCurrent) 8.dp else 5.dp,
                                height = if (isScrubbing) 14.dp else if (isCurrent) 10.dp else 5.dp,
                            )
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }
        }

        // Antigravity Floating Turn Preview Card while touching/scrubbing
        val previewItem = scrubbingTurnIdx?.let { displayedTurns.getOrNull(it) }
        AnimatedVisibility(
            visible = previewItem != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            if (previewItem != null) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 190.dp, max = 260.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xF2120B24))
                        .border(1.dp, visuals.activeBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = previewItem.userPrompt,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = CelTextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (previewItem.assistantPreview.isNotBlank()) {
                        HorizontalDivider(color = visuals.subtleBorder)
                        Text(
                            text = previewItem.assistantPreview,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = CelTextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(1.dp))
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${previewItem.turnIndex + 1} of ${turns.size}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = visuals.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = timeFormatter.format(Date(previewItem.timestampMs)),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = CelTextMuted,
                        )
                    }
                }
            }
        }
    }
}
