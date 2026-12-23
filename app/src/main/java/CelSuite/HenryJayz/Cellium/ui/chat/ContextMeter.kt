package CelSuite.HenryJayz.Cellium.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import CelSuite.HenryJayz.Cellium.ai.ContextBudget
import CelSuite.HenryJayz.Cellium.ai.ContextUsage
import CelSuite.HenryJayz.Cellium.ui.theme.CelAmber
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelRedError
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary

/**
 * Thin context-window meter above the composer: used / total tokens for the
 * model you are chatting with, plus a 90% warning that either offers
 * "Compact now" or explains the smart auto-compact that is already running.
 */
@Composable
fun ContextMeterBar(
    usage: ContextUsage,
    autoCompactEnabled: Boolean,
    onCompactNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (usage.isEmpty) return
    val accent = when {
        usage.isWarning -> CelRedError
        usage.fraction >= 0.75f -> CelAmber
        else -> CelLavender
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Context",
                style = MaterialTheme.typography.labelSmall,
                color = CelTextSecondary,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(usage.fraction.coerceIn(0.01f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(accent),
                )
            }
            Text(
                text = "~${ContextBudget.formatTokens(usage.used)} / ${ContextBudget.formatTokens(usage.window)} · ${usage.percent}%",
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold,
            )
            if (usage.isWarning && !autoCompactEnabled) {
                TextButton(
                    onClick = onCompactNow,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp),
                ) {
                    Text(
                        text = "Compact now",
                        style = MaterialTheme.typography.labelSmall,
                        color = CelRedError,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        if (usage.isWarning) {
            Text(
                text = if (autoCompactEnabled) {
                    "90% used - auto-compacting now and keeping the last ${ContextUsage.KEEP_RECENT_MESSAGES} messages verbatim."
                } else {
                    "90% used - compact soon or the next reply may be cut off. ${ContextBudget.formatTokens(usage.remaining)} tokens left."
                },
                style = MaterialTheme.typography.labelSmall,
                color = accent.copy(alpha = 0.9f),
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
