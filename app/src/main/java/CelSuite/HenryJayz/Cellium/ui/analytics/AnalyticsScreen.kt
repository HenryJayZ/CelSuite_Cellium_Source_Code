package CelSuite.HenryJayz.Cellium.ui.analytics

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.ui.chat.CelliumViewModel
import CelSuite.HenryJayz.Cellium.ui.components.GlassCard
import CelSuite.HenryJayz.Cellium.ui.components.VectorBadgeIcon
import CelSuite.HenryJayz.Cellium.ui.components.copyTextToClipboard
import CelSuite.HenryJayz.Cellium.ui.theme.CelAmber
import CelSuite.HenryJayz.Cellium.ui.theme.CelBorderSubtle
import CelSuite.HenryJayz.Cellium.ui.theme.CelDangerRed
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTerminalBg
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono

/**
 * Stats & Developer Console sub-screen (opened from Settings).
 * Note: RAM Watchdog now lives inside Settings -> Shizuku & RAM Watchdog per user request.
 */
@Composable
fun AnalyticsScreen(
    viewModel: CelliumViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val logs by DevLogBuffer.entries.collectAsStateWithLifecycle()

    val totalTokens = uiState.sessions.sumOf { it.tokenCount }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Settings", tint = CelTextPrimary)
                }
                Column {
                    Text("Stats & Developer Console", style = MaterialTheme.typography.titleLarge, color = CelTextPrimary)
                    Text(
                        "Local Room SQLite metrics & live network/engine logs",
                        style = MaterialTheme.typography.bodySmall,
                        color = CelTextSecondary,
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiCard("Sessions", "${uiState.sessions.size}", Modifier.weight(1f))
                KpiCard("Messages", "${uiState.totalMessageCount}", Modifier.weight(1f))
                KpiCard("Est. Tokens", "$totalTokens", Modifier.weight(1f))
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiCard("Artworks", "${uiState.artworks.size}", Modifier.weight(1f))
                KpiCard("Personas", "${8 + uiState.customPersonas.size}", Modifier.weight(1f))
                KpiCard("Memories", "${uiState.memories.size}", Modifier.weight(1f))
            }
        }

        item {
            GlassCard(shape = RoundedCornerShape(20.dp)) {
                Text("Ready Providers", style = MaterialTheme.typography.titleSmall, color = CelTextPrimary)
                Spacer(Modifier.height(8.dp))
                val readyProviders = uiState.providers.filter { !it.requiresKey || it.apiKey.isNotBlank() || it.protocol == "on_device" }
                if (readyProviders.isEmpty()) {
                    Text("No providers configured yet.", style = MaterialTheme.typography.bodySmall, color = CelTextSecondary)
                } else {
                    readyProviders.take(12).forEach { p ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VectorBadgeIcon(iconKey = p.badge, contentDescription = null, containerSize = 22.dp, iconSize = 12.dp)
                                Text(p.name, style = MaterialTheme.typography.bodySmall, color = CelTextPrimary)
                            }
                            Text(p.selectedModel.take(24), style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = CelLavender)
                        }
                    }
                }
            }
        }

        item {
            GlassCard(shape = RoundedCornerShape(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Face,
                            contentDescription = null,
                            tint = CelLavender,
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text(
                                text = "Show Name of Cel's Face Animation",
                                style = MaterialTheme.typography.titleSmall,
                                color = CelTextPrimary,
                            )
                            Text(
                                text = "Displays the active expression name at the top-right in Live Mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = CelTextSecondary,
                            )
                        }
                    }
                    Switch(
                        checked = prefs.showAvatarAnimName,
                        onCheckedChange = { enabled ->
                            viewModel.soundEngine.playClick()
                            scope.launch { viewModel.prefsStore.updateShowAvatarAnimName(enabled) }
                        },
                        modifier = Modifier.testTag("toggle_show_avatar_anim_name"),
                    )
                }
            }
        }

        item {
            GlassCard(shape = RoundedCornerShape(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Developer Console (${logs.size})", style = MaterialTheme.typography.titleSmall, color = CelTextPrimary)
                    Row {
                        IconButton(
                            onClick = {
                                val text = logs.joinToString("\n") { "[${it.timestamp}] ${it.level}/${it.tag}: ${it.message}" }
                                copyTextToClipboard(context, text)
                                viewModel.showBanner("Copied ${logs.size} log lines.")
                            },
                            modifier = Modifier.testTag("dev_console_copy_all"),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy all logs", tint = CelTextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { DevLogBuffer.clear() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear logs", tint = CelDangerRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CelTerminalBg)
                        .border(1.dp, CelBorderSubtle, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (logs.isEmpty()) {
                        Text("No logs yet.", style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono), color = CelTextSecondary)
                    } else {
                        logs.takeLast(30).reversed().forEach { entry ->
                            val col = when (entry.level) {
                                "ERROR" -> CelDangerRed
                                "WARN" -> CelAmber
                                else -> CelEmeraldThought
                            }
                            Text(
                                text = "[${entry.timestamp}] ${entry.tag}: ${entry.message}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    lineHeight = 15.sp,
                                ),
                                color = col,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier, shape = RoundedCornerShape(16.dp), contentPadding = 12.dp) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = CelTextPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
    }
}
