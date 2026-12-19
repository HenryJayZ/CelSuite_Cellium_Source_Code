package CelSuite.HenryJayz.Cellium.kolab

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.ViewGroup
import android.webkit.HttpAuthHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.core.content.ContextCompat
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
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import org.json.JSONObject

/**
 * Kolab - the phone-side KCT companion. Launch or attach to a Kaggle box and
 * open the real OpenCode TUI through the box's token-protected web bridge.
 */
@Composable
fun KolabScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val controller = remember { KolabController(context) }
    val state = controller.state
    var showCredentials by rememberSaveable { mutableStateOf(false) }
    var showProviders by rememberSaveable { mutableStateOf(false) }
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) controller.setWatchNotify(false)
    }
    val toggleWatch: (Boolean) -> Unit = { enabled ->
        controller.setWatchNotify(enabled)
        if (
            enabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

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
            SetupCard(
                busy = state.busy && state.stage == "signin",
                onSignIn = { controller.signInWithKaggle(context) },
                onOpenPaste = { showCredentials = true },
            )
        } else {
            AccountCard(
                state = state,
                onRefresh = { controller.refresh() },
                onSignOut = { controller.signOut() },
            )
            BoxCard(
                state = state,
                controller = controller,
                onOpenProviders = { showProviders = true },
                onToggleWatch = toggleWatch,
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
private fun SetupCard(
    busy: Boolean,
    onSignIn: () -> Unit,
    onOpenPaste: () -> Unit,
) {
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
                Text("Sign in with Kaggle", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                Text(
                    "One tap opens Kaggle in your browser. No JSON file needed. Kolab keeps your encrypted refresh token in Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextMuted,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onSignIn,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag("kolab_link_account"),
            colors = ButtonDefaults.buttonColors(containerColor = CelViolet, contentColor = Color.White),
        ) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Waiting for Kaggle…")
            } else {
                Text("Sign in with Kaggle")
            }
        }
        Spacer(Modifier.height(6.dp))
        TextButton(
            onClick = onOpenPaste,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Paste credentials JSON instead", color = CelLavender)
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
    onOpenProviders: () -> Unit,
    onToggleWatch: (Boolean) -> Unit,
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
        Text("Tunnel", style = MaterialTheme.typography.labelSmall, color = CelTextMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AcceleratorChip("Cloudflare", "cloudflare", state.tunnel) { controller.setTunnel(it) }
            AcceleratorChip("Tailscale", "tailscale", state.tunnel) { controller.setTunnel(it) }
        }
        Text(
            text = "Cloudflare needs no account. Tailscale signs in with your account in the browser and exposes the password-protected bridge through Tailscale Funnel.",
            style = MaterialTheme.typography.labelSmall,
            color = CelTextMuted,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Vibrate when OpenCode stops or asks",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextPrimary,
                )
                Text(
                    text = "Tiny low-data Kaggle log stream · no PC needed",
                    style = MaterialTheme.typography.labelSmall,
                    color = CelTextMuted,
                )
            }
            Switch(
                checked = state.watchNotify,
                onCheckedChange = onToggleWatch,
                modifier = Modifier.testTag("kolab_watch_notify"),
            )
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

private data class TerminalQuickKey(
    val label: String,
    val key: String,
    val code: String,
    val keyCode: Int,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
)

private val TERMINAL_QUICK_KEYS = listOf(
    TerminalQuickKey("Esc", "Escape", "Escape", 27),
    TerminalQuickKey("Tab", "Tab", "Tab", 9),
    TerminalQuickKey("Ctrl+←", "ArrowLeft", "ArrowLeft", 37, ctrl = true),
    TerminalQuickKey("Ctrl+→", "ArrowRight", "ArrowRight", 39, ctrl = true),
    TerminalQuickKey("Del", "Delete", "Delete", 46),
    TerminalQuickKey("Home", "Home", "Home", 36),
    TerminalQuickKey("End", "End", "End", 35),
    TerminalQuickKey("↑", "ArrowUp", "ArrowUp", 38),
    TerminalQuickKey("↓", "ArrowDown", "ArrowDown", 40),
    TerminalQuickKey("←", "ArrowLeft", "ArrowLeft", 37),
    TerminalQuickKey("→", "ArrowRight", "ArrowRight", 39),
    TerminalQuickKey("Ctrl+C", "c", "KeyC", 67, ctrl = true),
)

private fun injectTerminalText(webView: WebView?, raw: String, submit: Boolean) {
    if (webView == null) return
    if (raw.isEmpty() && !submit) return
    val payload = JSONObject.quote(raw)
    val submitFlag = if (submit) "true" else "false"
    val js = """
        (function(txt, submit){
          function pressEnter(ta) {
            var init = {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true, cancelable:true};
            ta.dispatchEvent(new KeyboardEvent('keydown', init));
            ta.dispatchEvent(new KeyboardEvent('keyup', init));
          }
          try {
            var ta = document.querySelector('.xterm-helper-textarea');
            if (!ta) return 'no-textarea';
            ta.focus();
            if (txt.length > 0) {
              try {
                var dt = new DataTransfer();
                dt.setData('text/plain', txt);
                ta.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles:true, cancelable:true}));
              } catch (pasteErr) {
                try {
                  ta.value = txt;
                  ta.dispatchEvent(new InputEvent('input', {data: txt, inputType: 'insertText', bubbles:true}));
                } catch (inputErr) {}
              }
            }
            if (submit) setTimeout(function(){ pressEnter(ta); }, 80);
            return 'ok';
          } catch (err) { return 'err:' + err; }
        })($payload, $submitFlag);
    """.trimIndent()
    webView.evaluateJavascript(js, null)
}

private fun injectTerminalKey(webView: WebView?, key: TerminalQuickKey) {
    if (webView == null) return
    val keyLit = JSONObject.quote(key.key)
    val codeLit = JSONObject.quote(key.code)
    val js = """
        (function(){
          try {
            var ta = document.querySelector('.xterm-helper-textarea') || document.activeElement;
            if (!ta) return 'no-target';
            ta.focus();
            var init = {
              key: $keyLit, code: $codeLit, keyCode: ${key.keyCode}, which: ${key.keyCode},
              ctrlKey: ${key.ctrl}, shiftKey: ${key.shift}, altKey: ${key.alt}, metaKey: false,
              bubbles: true, cancelable: true
            };
            ta.dispatchEvent(new KeyboardEvent('keydown', init));
            ta.dispatchEvent(new KeyboardEvent('keyup', init));
            return 'ok';
          } catch (err) { return 'err:' + err; }
        })();
    """.trimIndent()
    webView.evaluateJavascript(js, null)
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
    var helperOpen by rememberSaveable { mutableStateOf(true) }
    var helperText by rememberSaveable { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050711)),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                WebView(context).apply {
                    webViewRef = this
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
            update = { webViewRef = it },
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
        if (!loading) {
            if (helperOpen) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xEE080D1A))
                        .border(1.dp, CelViolet.copy(alpha = 0.48f), RoundedCornerShape(18.dp))
                        .padding(10.dp)
                        .testTag("kolab_terminal_helper"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Terminal helper",
                            color = CelLavender,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Type here, then Insert or Send. Quick keys fix mobile Ctrl/Delete shortcuts.",
                            color = CelTextMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { helperOpen = false },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) {
                            Text("Hide", color = CelTextMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TERMINAL_QUICK_KEYS.forEach { qk ->
                            OutlinedButton(
                                onClick = { injectTerminalKey(webViewRef, qk) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = qk.label,
                                    color = CelLavender,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = helperText,
                            onValueChange = { helperText = it },
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text(
                                    text = "Mini text box for fast typing...",
                                    color = CelTextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMono,
                                color = CelTextPrimary,
                            ),
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            TextButton(
                                onClick = { injectTerminalText(webViewRef, helperText, submit = false) },
                                enabled = helperText.isNotEmpty(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            ) {
                                Text("Insert", color = CelLavender, style = MaterialTheme.typography.labelMedium)
                            }
                            Button(
                                onClick = {
                                    val text = helperText
                                    helperText = ""
                                    injectTerminalText(webViewRef, text, submit = true)
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Send", color = Color.White, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            } else {
                TextButton(
                    onClick = { helperOpen = true },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xDD080D1A))
                        .border(1.dp, CelViolet.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                        .testTag("kolab_terminal_helper_open"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Keyboard helper", color = CelLavender, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
