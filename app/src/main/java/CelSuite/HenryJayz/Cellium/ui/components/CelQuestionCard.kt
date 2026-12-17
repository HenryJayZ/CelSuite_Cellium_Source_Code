package CelSuite.HenryJayz.Cellium.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTerminalBg
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class CelQuestionItem(
    val id: String,
    val prompt: String,
    val multiSelect: Boolean = false,
    val options: List<String> = emptyList(),
    val allowOther: Boolean = true,
)

data class CelQuestionBlock(
    val title: String,
    val questions: List<CelQuestionItem>,
)

object CelQuestionParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val BLOCK_REGEX = Regex(
        """(?:```[a-zA-Z]*\s*)?\[CelQuestion]\s*([\s\S]*?)\s*\[/CelQuestion](?:\s*```)?""",
        RegexOption.IGNORE_CASE,
    )
    private val UNCLOSED_BLOCK_REGEX = Regex(
        """(?:```[a-zA-Z]*\s*)?\[CelQuestion]\s*(\{[\s\S]*\})\s*(?:```)?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    fun containsQuestionBlock(raw: String): Boolean =
        BLOCK_REGEX.containsMatchIn(raw) || UNCLOSED_BLOCK_REGEX.containsMatchIn(raw)

    fun extract(raw: String): Pair<CelQuestionBlock?, String> {
        val closedMatch = BLOCK_REGEX.find(raw)
        if (closedMatch != null) {
            val payload = stripCodeFences(closedMatch.groupValues[1])
            val cleaned = raw.replace(BLOCK_REGEX, "").trim()
            val parsed = parsePayload(payload)
            return parsed to cleaned
        }
        val unclosedMatch = UNCLOSED_BLOCK_REGEX.find(raw)
        if (unclosedMatch != null) {
            val payload = stripCodeFences(unclosedMatch.groupValues[1])
            val cleaned = raw.replace(UNCLOSED_BLOCK_REGEX, "").trim()
            val parsed = parsePayload(payload)
            if (parsed != null) return parsed to cleaned
        }
        return null to raw
    }

    private fun stripCodeFences(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.substringAfter('\n', s.removePrefix("```"))
        }
        if (s.endsWith("```")) {
            s = s.removeSuffix("```")
        }
        val braceStart = s.indexOf('{')
        val braceEnd = s.lastIndexOf('}')
        if (braceStart >= 0 && braceEnd > braceStart) {
            return s.substring(braceStart, braceEnd + 1).trim()
        }
        return s.trim()
    }

    private fun parsePayload(payload: String): CelQuestionBlock? {
        if (payload.isBlank()) return null
        val fromJson = runCatching {
            val obj = json.parseToJsonElement(payload).jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Cel Question" }
            val qArr = obj["questions"]?.jsonArray
            if (qArr != null && qArr.isNotEmpty()) {
                val items = qArr.mapIndexedNotNull { idx, el ->
                    val qObj = el as? JsonObject ?: return@mapIndexedNotNull null
                    val id = qObj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "q${idx + 1}" }
                    val prompt = (qObj["prompt"]?.jsonPrimitive?.contentOrNull
                        ?: qObj["question"]?.jsonPrimitive?.contentOrNull)?.trim().orEmpty()
                    if (prompt.isBlank()) return@mapIndexedNotNull null
                    val multi = qObj["multiSelect"]?.jsonPrimitive?.booleanOrNull
                        ?: qObj["multi_select"]?.jsonPrimitive?.booleanOrNull
                        ?: false
                    val allowOther = qObj["allowOther"]?.jsonPrimitive?.booleanOrNull ?: true
                    val opts = qObj["options"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
                        .orEmpty()
                    CelQuestionItem(
                        id = id,
                        prompt = prompt,
                        multiSelect = multi,
                        options = opts,
                        allowOther = allowOther,
                    )
                }
                if (items.isNotEmpty()) CelQuestionBlock(title = title, questions = items) else null
            } else {
                // Single-question shortcut JSON: {"prompt":"...","options":[...]}
                val prompt = (obj["prompt"]?.jsonPrimitive?.contentOrNull
                    ?: obj["question"]?.jsonPrimitive?.contentOrNull)?.trim().orEmpty()
                val opts = obj["options"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
                    .orEmpty()
                if (prompt.isNotBlank() || opts.isNotEmpty()) {
                    CelQuestionBlock(
                        title = title,
                        questions = listOf(
                            CelQuestionItem(
                                id = "q1",
                                prompt = prompt.ifBlank { title },
                                multiSelect = obj["multiSelect"]?.jsonPrimitive?.booleanOrNull ?: true,
                                options = opts,
                                allowOther = obj["allowOther"]?.jsonPrimitive?.booleanOrNull ?: true,
                            )
                        ),
                    )
                } else null
            }
        }.getOrNull()

        if (fromJson != null) return fromJson

        // Graceful checklist fallback if model emitted plain markdown lines inside [CelQuestion]
        val lines = payload.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return null
        val bulletOptions = lines.mapNotNull { l ->
            val stripped = l.removePrefix("- [ ]").removePrefix("- [x]").removePrefix("-").removePrefix("*").trim()
            stripped.takeIf { it.isNotBlank() }
        }
        return CelQuestionBlock(
            title = "Checklist",
            questions = listOf(
                CelQuestionItem(
                    id = "q1",
                    prompt = "Select all that apply:",
                    multiSelect = true,
                    options = bulletOptions,
                    allowOther = true,
                )
            ),
        )
    }
}

/**
 * Interactive Antigravity / Cel [CelQuestion] card.
 * Capped cleanly at half the screen height (`screenHeightDp * 0.5f`) with smooth internal scrolling
 * so unlimited questions or checklist items never overwhelm the chat screen.
 */
@Composable
fun CelQuestionCard(
    block: CelQuestionBlock,
    alreadySubmitted: Boolean = false,
    onSubmitAnswers: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visuals = LocalCelliumVisuals.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val maxCardHeight = (screenHeightDp * 0.5f).coerceIn(240f, 440f).dp
    val scrollState = rememberScrollState()

    val selectedMap = remember(block) { mutableStateMapOf<String, Set<String>>() }
    val customTextMap = remember(block) { mutableStateMapOf<String, String>() }
    var submitted by remember(block, alreadySubmitted) { mutableStateOf(alreadySubmitted) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CelTerminalBg.copy(alpha = 0.92f),
        border = androidx.compose.foundation.BorderStroke(1.dp, visuals.activeBorder.copy(alpha = 0.72f)),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxCardHeight),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Card Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(visuals.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Rounded.Checklist,
                        contentDescription = null,
                        tint = visuals.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = block.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = CelTextPrimary,
                    )
                }
                Text(
                    text = if (submitted) "Submitted" else "${block.questions.size} item${if (block.questions.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (submitted) CelEmeraldThought else CelLavender,
                )
            }

            HorizontalDivider(color = visuals.subtleBorder)

            // Scrollable Question & Checklist Body
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                block.questions.forEachIndexed { qIdx, q ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (block.questions.size > 1) "${qIdx + 1}. ${q.prompt}" else q.prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = CelTextPrimary,
                        )
                        val selected = selectedMap[q.id].orEmpty()
                        q.options.forEach { opt ->
                            val isSelected = opt in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) visuals.primary.copy(alpha = 0.22f)
                                        else visuals.cardBg.copy(alpha = 0.55f)
                                    )
                                    .border(
                                        1.dp,
                                        if (isSelected) visuals.primary else visuals.subtleBorder,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable(enabled = !submitted) {
                                        selectedMap[q.id] = if (q.multiSelect) {
                                            if (isSelected) selected - opt else selected + opt
                                        } else {
                                            setOf(opt)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = when {
                                        q.multiSelect && isSelected -> Icons.Rounded.CheckBox
                                        q.multiSelect -> Icons.Rounded.CheckBoxOutlineBlank
                                        isSelected -> Icons.Rounded.RadioButtonChecked
                                        else -> Icons.Rounded.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                    tint = if (isSelected) visuals.primary else CelTextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = opt,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) CelTextPrimary else CelTextSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        if (q.allowOther && !submitted) {
                            OutlinedTextField(
                                value = customTextMap[q.id].orEmpty(),
                                onValueChange = { customTextMap[q.id] = it },
                                placeholder = { Text("Or type your own answer...", style = MaterialTheme.typography.bodySmall) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            if (!submitted) {
                HorizontalDivider(color = visuals.subtleBorder)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    val hasAnyAnswer = block.questions.any { q ->
                        selectedMap[q.id].orEmpty().isNotEmpty() || !customTextMap[q.id].isNullOrBlank()
                    }
                    Button(
                        onClick = {
                            val summary = buildString {
                                append("My answers for **${block.title}**:\n")
                                block.questions.forEachIndexed { idx, q ->
                                    val chosen = selectedMap[q.id].orEmpty().toMutableList()
                                    val custom = customTextMap[q.id]?.trim().orEmpty()
                                    if (custom.isNotBlank()) chosen.add(custom)
                                    val answerText = if (chosen.isEmpty()) "(Skipped)" else chosen.joinToString(", ")
                                    append("${idx + 1}. ${q.prompt} -> $answerText\n")
                                }
                            }.trim()
                            submitted = true
                            onSubmitAnswers(summary)
                        },
                        enabled = hasAnyAnswer,
                        colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Submit Answers", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
