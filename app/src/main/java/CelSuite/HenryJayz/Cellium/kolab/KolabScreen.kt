package CelSuite.HenryJayz.Cellium.kolab

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.HttpAuthHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Launch
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import CelSuite.HenryJayz.Cellium.ui.components.GlassCard
import CelSuite.HenryJayz.Cellium.ui.theme.CelAmber
import CelSuite.HenryJayz.Cellium.ui.theme.CelCyanTear
import CelSuite.HenryJayz.Cellium.ui.theme.CelDangerRed
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelMagenta
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextMuted
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.CelViolet
import CelSuite.HenryJayz.Cellium.ui.theme.CelVoid
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals

/**
 * Kolab — the phone-side KCT companion. Launch or attach to a Kaggle box and
 * open the real OpenCode TUI through the box's token-protected web bridge.
 */
@Composable
fun KolabScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val controller = remember { KolabController(context) }
    val state = controller.state
    var showCredentials by rememberSaveable { mutableStateOf(false) }
    var showProviders by rememberSaveable { mutableStateOf(false) }

    if (state.terminalOpen && state.bridgeUrl.isNotBlank()) {
        KolabTerminal(
            url = state.bridgeUrl,
            user = state.bridgeUser,
            password = controller.bridgePassword(),
            onClose = { controller.closeTerminal() },
        )
        return
    }

    LaunchedEffect(Unit) { controller.refresh() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KolabHeader(state)
        if (!state.configured) {
            SetupCard(onOpenCredentials = { showCredentials = true })
        } else {
            AccountCard(
                state = state,
                onRefresh = { controller.refresh() },
                onSignOut = { controller.signOut() },
            )
            BoxCard(
                state = state,
                controller = controller,
                onOpenCredentials = { showCredentials = true },
                onOpenProviders = { showProviders = true },
            )
            if (state.bridgeUrl.isNotBlank()) {
                TerminalCard(
                    state = state,
                    onOpen = { controller.openTerminal() },
                )
            }
        }
        Spacer(Modifier.height(18.dp))
    }

    if (showCredentials) {
        CredentialsDialog(
            onDismiss = { showCredentials = false },
            onSave = { raw ->
                controller.importCredentials(raw) { result ->
                    if (result.isSuccess) showCredentials = false
                }
            },
        )
    }

    if (showProviders) {
        ProvidersDialog(
            onDismiss = { showProviders = false },
            onSave = { config, auth, cli ->
                controller.saveProviderConfig(config, auth, cli)
                showProviders = false
            },
        )
    }
}

@Composable
private fun KolabHeader(state: KolabUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = "Kolab",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = CelTextPrimary,
            )
            Text(
                text = "Kaggle → OpenCode, straight from your phone.",
                style = MaterialTheme.typography.bodySmall,
                color = CelTextMuted,
            )
        }
        StatusPill(
            text = when {
                state.busy -> "WORKING"
                state.bridgeUrl.isNotBlank() -> "LIVE"
                state.configured -> "READY"
                else -> "OFFLINE"
            },
            color = when {
                state.busy -> CelAmber
                state.bridgeUrl.isNotBlank() -> CelEmeraldThought
                state.configured -> CelCyanTear
                else -> CelTextMuted
            },
        )
    }
}

@Composable
private fun SetupCard(onOpenCredentials: () -> Unit) {
    GlassCard(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(CelViolet.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = CelLavender)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Link your Kaggle box", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                Text(
                    "Paste the KCT credentials JSON once. Kolab keeps the refresh token in Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextMuted,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onOpenCredentials,
            modifier = Modifier.fillMaxWidth().testTag("kolab_link_account"),
            colors = ButtonDefaults.buttonColors(containerColor = CelViolet, contentColor = Color.White),
        ) {
            Text("Paste Kaggle credentials")
        }
    }
}

@Composable
private fun AccountCard(
    state: KolabUiState,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Kaggle account", style = MaterialTheme.typography.labelMedium, color = CelTextMuted)
                Text(
                    state.username.ifBlank { "Linked account" },
                    style = MaterialTheme.typography.titleMedium,
                    color = CelTextPrimary,
                )
                if (state.quota.isNotBlank()) {
                    Text(state.quota, style = MaterialTheme.typography.bodySmall, color = CelCyanTear)
                }
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh quota", tint = CelLavender)
            }
            TextButton(onClick = onSignOut) {
                Text("Sign out", color = CelDangerRed)
            }
        }
        if (state.error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(state.error, style = MaterialTheme.typography.bodySmall, color = CelDangerRed)
        }
    }
}

@Composable
private fun BoxCard(
    state: KolabUiState,
    controller: KolabController,
    onOpenCredentials: () -> Unit,
    onOpenProviders: () -> Unit,
) {
    var slug by remember(state.notebookSlug) { mutableStateOf(state.notebookSlug) }
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Box", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
            Spacer(Modifier.width(8.dp))
            if (state.kernelStatus.isNotBlank()) {
                Text(
                    text = listOf(state.kernelStatus, state.kernelVersion).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.kernelStatus == "RUNNING") CelEmeraldThought else CelTextMuted,
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onOpenProviders) {
                Text(
                    if (state.providersReady) "Providers ✓" else "Providers",
                    color = if (state.providersReady) CelEmeraldThought else CelLavender,
                )
            }
            TextButton(onClick = onOpenCredentials) {
                Text("Credentials", color = CelLavender)
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = slug,
            onValueChange = {
                slug = it
                controller.setNotebookSlug(it)
            },
            label = { Text("Notebook slug") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Text("Accelerator", style = MaterialTheme.typography.labelSmall, color = CelTextMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AcceleratorChip("CPU", "", state.accelerator) { controller.setAccelerator(it) }
            AcceleratorChip("T4", "NvidiaTeslaT4", state.accelerator) { controller.setAccelerator(it) }
            AcceleratorChip("P100", "NvidiaTeslaP100", state.accelerator) { controller.setAccelerator(it) }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Session", style = MaterialTheme.typography.labelSmall, color = CelTextMuted)
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { controller.setHours(state.hours - 1) }) { Text("−") }
            Text(
                "  ${state.hours}h  ",
                style = MaterialTheme.typography.titleMedium,
                color = CelTextPrimary,
            )
            OutlinedButton(onClick = { controller.setHours(state.hours + 1) }) { Text("+") }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { controller.launch() },
                enabled = !state.busy,
                modifier = Modifier.weight(1f).testTag("kolab_launch"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.bridgeUrl.isBlank()) CelViolet else CelEmeraldThought,
                    contentColor = if (state.bridgeUrl.isBlank()) Color.White else CelVoid,
                ),
            ) {
                Icon(
                    if (state.bridgeUrl.isBlank()) Icons.Rounded.Launch else Icons.Rounded.Terminal,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (state.bridgeUrl.isBlank()) "Launch box" else "Open terminal")
            }
            OutlinedButton(
                onClick = { controller.stop() },
                enabled = !state.busy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CelDangerRed),
            ) {
                Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Stop")
            }
        }
        if (state.busy || state.logs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC080512))
                    .border(1.dp, CelViolet.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                Column {
                    Text(
                        text = state.stage.ifBlank { if (state.busy) "working" else "idle" },
                        style = MaterialTheme.typography.labelSmall,
                        color = CelCyanTear,
                    )
                    state.logs.takeLast(6).forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.labelSmall,
                            color = CelTextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalCard(state: KolabUiState, onOpen: () -> Unit) {
    GlassCard(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Terminal, contentDescription = null, tint = CelEmeraldThought)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("OpenCode is live", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                Text(
                    state.bridgeUrl.removePrefix("https://").removePrefix("http://"),
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onOpen,
                colors = ButtonDefaults.buttonColors(containerColor = CelEmeraldThought, contentColor = CelVoid),
            ) { Text("Open TUI") }
        }
    }
}

@Composable
private fun AcceleratorChip(
    label: String,
    value: String,
    selected: String,
    onSelect: (String) -> Unit,
) {
    FilterChip(
        selected = selected == value,
        onClick = { onSelect(value) },
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = CelViolet.copy(alpha = 0.35f),
            selectedLabelColor = CelTextPrimary,
            labelColor = CelTextMuted,
        ),
    )
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun CredentialsDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var raw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kaggle credentials") },
        text = {
            Column {
                Text(
                    "Paste the contents of KCT's kaggle_creds.json (or just the refresh token JSON).",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextMuted,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                    label = { Text("Credentials JSON") },
                    maxLines = 8,
                )
                TextButton(
                    onClick = {
                        clipboard.getText()?.text?.let { raw = it }
                    },
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste from clipboard")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(raw) },
                enabled = raw.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ProvidersDialog(
    onDismiss: () -> Unit,
    onSave: (config: String, auth: String, cli: String) -> Unit,
) {
    var config by remember { mutableStateOf("") }
    var auth by remember { mutableStateOf("") }
    var cli by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OpenCode providers") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Paste the JSON from your PC's KCT setup. They are encrypted on this phone and seeded into each new box.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextMuted,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = config,
                    onValueChange = { config = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("opencode.json") },
                    maxLines = 6,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = auth,
                    onValueChange = { auth = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("auth.json (provider keys)") },
                    maxLines = 6,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cli,
                    onValueChange = { cli = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("cli.json (optional)") },
                    maxLines = 4,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(config, auth, cli) },
                enabled = config.isNotBlank() || auth.isNotBlank() || cli.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun KolabTerminal(
    url: String,
    user: String,
    password: String,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050711)),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(AndroidColor.rgb(5, 7, 17))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            loading = false
                            view?.requestFocus()
                        }

                        override fun onReceivedHttpAuthRequest(
                            view: WebView?,
                            handler: HttpAuthHandler?,
                            host: String?,
                            realm: String?,
                        ) {
                            handler?.proceed(user, password)
                        }
                    }
                    loadUrl(url)
                }
            },
        )
        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xDD050711)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Connecting to Kolab…", color = CelTextPrimary)
                    Text("OpenCode is waking up.", color = CelTextMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(CircleShape)
                .background(Color(0xAA0A0716)),
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "Close terminal", tint = CelTextPrimary)
        }
    }
}
