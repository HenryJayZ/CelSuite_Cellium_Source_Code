package CelSuite.HenryJayz.Cellium.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assistant
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import CelSuite.HenryJayz.Cellium.BuildConfig
import CelSuite.HenryJayz.Cellium.ai.KaggleImageEngine
import CelSuite.HenryJayz.Cellium.core.CelliumTtsEngine
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.apkSigningFingerprints
import CelSuite.HenryJayz.Cellium.core.UserProfile
import CelSuite.HenryJayz.Cellium.data.local.CustomPersonaEntity
import CelSuite.HenryJayz.Cellium.data.local.PromptTemplateEntity
import CelSuite.HenryJayz.Cellium.data.sync.CloudSyncManager
import CelSuite.HenryJayz.Cellium.shizuku.ShizukuStatus
import CelSuite.HenryJayz.Cellium.ui.chat.CelliumViewModel
import CelSuite.HenryJayz.Cellium.ui.components.CelliumIcons
import CelSuite.HenryJayz.Cellium.ui.components.GlassCard
import CelSuite.HenryJayz.Cellium.ui.components.VectorBadgeIcon
import CelSuite.HenryJayz.Cellium.ui.theme.CelAmber
import CelSuite.HenryJayz.Cellium.ui.theme.CelDangerRed
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTerminalBg
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextMuted
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

private enum class SettingsCategory(
    val title: String,
    val keywords: String,
    val icon: ImageVector,
    val accentHex: Long,
) {
    PROVIDERS("AI Providers & Keys", "providers keys models openrouter gemini pollinations starred hidden retry", Icons.Rounded.Key, 0xFFA855F7),
    APPEARANCE("Appearance & Floating Cel", "theme normal cellium wallpaper glass opacity glow particles fps word wrap floating cel idle peek", Icons.Rounded.Palette, 0xFFF472B6),
    VOICE("Voice & Audio", "voice tts pitch rate mood engine animalese typing sound stt whisper", Icons.Rounded.RecordVoiceOver, 0xFF34D399),
    ASSISTANT("Assistant & Wake Word", "assistant default wake word okay cel startup sound shuffle screenshot app scanner", Icons.Rounded.Assistant, 0xFF22D3EE),
    PERSONAS("Personas & Memories", "persona edit delete restore memories prompt", Icons.Rounded.Psychology, 0xFFC084FC),
    IMAGINE_GPU("Image Gen & Kaggle GPU", "kaggle image gen sdxl gpu cache checkpoint preset lora civitai huggingface illume", Icons.Rounded.Brush, 0xFFF59E0B),
    CLOUD("Cloud Sync & Storage", "cloud sync google firestore quota zip storage delete backup account no limit", Icons.Rounded.CloudSync, 0xFF60A5FA),
    OFFLINE("Offline AI & RAM", "offline local gguf task mediapipe llama ram memory free mount", Icons.Rounded.Memory, 0xFF38BDF8),
    CONTEXT("Context & Engine Modify", "context modify system prompt history gguf temperature top-p mmap flash attention", Icons.Rounded.Tune, 0xFFFBBF24),
    AGENT("Agent & Shizuku", "agent shizuku shell workspace folder directory anti-kill ram guard", Icons.Rounded.Shield, 0xFF10B981),
    SYSTEM("System, Commands & Backup", "battery optimization permissions notifications slash compact template json export import", Icons.Rounded.SettingsApplications, 0xFFFB7185),
}

@SuppressLint("BatteryLife")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: CelliumViewModel,
    user: UserProfile?,
    googleAuthBusy: Boolean,
    initialCategoryKey: String? = null,
    initialCategoryNonce: Long = 0L,
    onSignInWithGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onOpenAvatarStudio: () -> Unit,
    onOpenStats: () -> Unit,
    onJumpToChat: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val visuals = LocalCelliumVisuals.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val processRamMb by viewModel.processRamMb.collectAsStateWithLifecycle()
    val signingSha1 by remember { mutableStateOf(apkSigningFingerprints(context).first) }

    // Instant phone-settings layout: persistent slim left icon rail + overlay drawer (#3)
    var activeCategory by remember {
        mutableStateOf(
            initialCategoryKey?.let { key ->
                SettingsCategory.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
            } ?: SettingsCategory.PROVIDERS
        )
    }
    var drawerExpanded by remember { mutableStateOf(false) }
    var drawerSearch by remember { mutableStateOf("") }

    fun selectCategory(cat: SettingsCategory) {
        viewModel.soundEngine.playTabSwitch()
        activeCategory = cat
        drawerExpanded = false
    }

    LaunchedEffect(initialCategoryKey, initialCategoryNonce) {
        if (initialCategoryNonce > 0L && !initialCategoryKey.isNullOrBlank()) {
            val match = SettingsCategory.entries.firstOrNull { it.name.equals(initialCategoryKey, ignoreCase = true) }
            if (match != null) {
                activeCategory = match
                drawerExpanded = false
            }
        }
    }

    // Persona / Memory / Template dialogs
    var editingPersona by remember { mutableStateOf<CustomPersonaEntity?>(null) }
    var showPersonaDialog by remember { mutableStateOf(false) }
    var showAddMemory by remember { mutableStateOf(false) }
    var editingTemplate by remember { mutableStateOf<PromptTemplateEntity?>(null) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    var backupIncludeKeys by remember { mutableStateOf(false) }

    BackHandler(enabled = drawerExpanded) {
        drawerExpanded = false
    }

    LaunchedEffect(activeCategory, user) {
        if (activeCategory == SettingsCategory.CLOUD && user != null) {
            viewModel.refreshCloudStorage()
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.showSettingsFeedback(if (granted) "Notifications enabled." else "Notification permission denied.", isError = !granted)
    }
    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.showSettingsFeedback(if (granted) "Microphone ready for Live Voice." else "Microphone permission denied.", isError = !granted)
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportFullBackupToUri(uri, includeApiKeys = backupIncludeKeys)
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importFullBackupFromUri(uri)
    }

    fun checkNotifGranted(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true
    fun checkMicGranted(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    fun checkBatteryUnrestricted(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        return pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }

    var notifGranted by remember { mutableStateOf(checkNotifGranted()) }
    var micGranted by remember { mutableStateOf(checkMicGranted()) }
    var batteryUnrestricted by remember { mutableStateOf(checkBatteryUnrestricted()) }

    // Fix #4: Re-check battery optimization & runtime permissions immediately on ON_RESUME
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifGranted = checkNotifGranted()
                micGranted = checkMicGranted()
                batteryUnrestricted = checkBatteryUnrestricted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val kaggleJsonImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val obj = JSONObject(raw)
                val u = obj.optString("username").trim()
                val k = obj.optString("key").trim()
                if (u.isNotBlank() && k.isNotBlank()) {
                    viewModel.saveKaggleCredentials(u, k)
                    viewModel.showSettingsFeedback("Imported Kaggle credentials for $u (encrypted in Keystore).")
                } else {
                    viewModel.showSettingsFeedback("kaggle.json must contain 'username' and 'key'.", isError = true)
                }
            }.onFailure { err ->
                viewModel.showSettingsFeedback("Failed to import kaggle.json: ${err.localizedMessage}", isError = true)
            }
        }
    }

    LaunchedEffect(activeCategory) {
        if (activeCategory == SettingsCategory.IMAGINE_GPU) {
            val (u, k) = viewModel.kaggleEngine.getCredentials(prefs)
            if (u.isNotBlank() && k.isNotBlank() && uiState.kaggleCacheStatusMap.isEmpty()) {
                viewModel.refreshKaggleCache()
            }
        }
    }

    val filteredDrawerCategories = remember(drawerSearch) {
        val q = drawerSearch.trim().lowercase()
        if (q.isEmpty()) SettingsCategory.entries
        else SettingsCategory.entries.filter {
            it.title.lowercase().contains(q) || it.keywords.contains(q)
        }
    }

    // ── PERSISTENT SLIM ICON RAIL + FLOATING OVERLAY DRAWER + FLAT RIGHT CONTENT PANE (#3) ──
    Box(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Left slim icon-only sidebar rail (54dp) - never reflows the right-hand settings pane!
            Column(
                modifier = Modifier
                    .width(54.dp)
                    .fillMaxHeight()
                    .background(visuals.surfaceBg.copy(alpha = if (visuals.isNormalTheme) 1f else 0.88f))
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = {
                        viewModel.soundEngine.playOpen()
                        drawerExpanded = !drawerExpanded
                    },
                    modifier = Modifier.size(40.dp).testTag("settings_drawer_toggle"),
                ) {
                    Icon(
                        imageVector = if (drawerExpanded) Icons.Rounded.Close else Icons.Rounded.Menu,
                        contentDescription = "Toggle Settings Menu",
                        tint = visuals.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }

                HorizontalDivider(
                    color = visuals.dividerColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SettingsCategory.entries.forEach { cat ->
                        val selected = activeCategory == cat
                        val accent = Color(cat.accentHex)
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) accent.copy(alpha = 0.65f) else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { selectCategory(cat) }
                                .testTag("settings_rail_${cat.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = cat.icon,
                                contentDescription = cat.title,
                                tint = if (selected) accent else visuals.textMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = visuals.dividerColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                )

                // Quick Studios icons (Avatar Studio & Stats/Logs)
                IconButton(
                    onClick = {
                        viewModel.soundEngine.playPop()
                        onOpenAvatarStudio()
                    },
                    modifier = Modifier.size(38.dp).testTag("settings_open_avatar_studio"),
                ) {
                    Icon(Icons.Rounded.Face, contentDescription = "Avatar Studio", tint = visuals.primary, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = {
                        viewModel.soundEngine.playPop()
                        onOpenStats()
                    },
                    modifier = Modifier.size(38.dp).testTag("settings_open_stats"),
                ) {
                    Icon(Icons.Rounded.BarChart, contentDescription = "Stats & Logs", tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                }
            }

            // Subtle vertical hairline divider between rail and content pane
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(visuals.dividerColor)
            )

            // Right-hand active category pane (lazy single-category composition = instant open!)
            val cat = activeCategory
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                // Clean flat phone-settings top header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(cat.icon, contentDescription = null, tint = Color(cat.accentHex), modifier = Modifier.size(21.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cat.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = visuals.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${BuildConfig.VERSION_NAME} · Cel.Cellium",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = visuals.textMuted,
                            maxLines = 1,
                        )
                    }
                }
                HorizontalDivider(color = visuals.dividerColor)

                uiState.settingsFeedbackMessage?.let { msg ->
                    SettingsFeedbackBanner(
                        message = msg,
                        isError = uiState.settingsFeedbackIsError,
                        onDismiss = { viewModel.clearSettingsFeedback() },
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (cat) {
                        SettingsCategory.PROVIDERS -> {
                            item(key = "cat_providers") { ProvidersHubCard(uiState = uiState, prefs = prefs, viewModel = viewModel) }
                        }

                        SettingsCategory.OFFLINE -> {
                            item(key = "cat_offline") {
                                OnDeviceModelManagerCard(
                                    uiState = uiState,
                                    prefs = prefs,
                                    processRamMb = processRamMb,
                                    viewModel = viewModel,
                                    onJumpToChat = onJumpToChat,
                                )
                            }
                        }

                        SettingsCategory.APPEARANCE -> {
                            item(key = "cat_appearance") { ThemeWallpaperStudioCard(prefs = prefs, viewModel = viewModel) }
                        }

                        SettingsCategory.VOICE -> {
                            item(key = "cat_voice") { VoiceAndAudioLabCard(prefs = prefs, viewModel = viewModel) }
                        }

                        SettingsCategory.ASSISTANT -> {
                            item(key = "cat_assistant") { AssistantAndWakeWordCard(prefs = prefs, viewModel = viewModel) }
                        }

                    SettingsCategory.IMAGINE_GPU -> {
                        item {
                            val initCreds = remember(prefs.kaggleUsername, prefs.kaggleKey) {
                                viewModel.kaggleEngine.getCredentials(prefs)
                            }
                            var kaggleUser by remember(initCreds.first) { mutableStateOf(initCreds.first) }
                            var kaggleKey by remember(initCreds.second) { mutableStateOf(initCreds.second) }
                            var hfToken by remember { mutableStateOf(viewModel.secureKaggleStore.getHfToken()) }
                            var civitaiToken by remember { mutableStateOf(viewModel.secureKaggleStore.getCivitaiToken()) }

                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                // 1. Chat Tool & General Switch
                                GlassCard(highlighted = prefs.imageGenEnabled, shape = RoundedCornerShape(22.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.Brush, contentDescription = null, tint = Color(0xFFF59E0B))
                                        Column {
                                            Text("AI Image Generation & Kaggle Cloud GPU", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                            Text("PC-parity SDXL GPU pipeline (30h/week free T4 x2 / P100)", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    SettingSwitchRow("Enable AI Image Generation in Chat (/imagine & tool)", prefs.imageGenEnabled) { enabled ->
                                        scope.launch {
                                            viewModel.prefsStore.updateImageGenEnabled(enabled)
                                            viewModel.notifyPrefsChangedForSync()
                                        }
                                    }
                                    SettingSwitchRow("Ask Which Image Engine in Chat", prefs.imagineAskEngineInChat) { ask ->
                                        scope.launch {
                                            viewModel.prefsStore.updateImagineAskEngineInChat(ask)
                                            viewModel.notifyPrefsChangedForSync()
                                        }
                                    }
                                    Text(
                                        text = "Default Chat Image Engine",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CelLavender,
                                        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(bottom = 6.dp),
                                    ) {
                                        CelSuite.HenryJayz.Cellium.ai.MultiImagineClient.PROVIDERS.forEach { opt ->
                                            FilterChip(
                                                selected = prefs.imagineProvider == opt.id,
                                                onClick = {
                                                    val defaultModel = if (opt.id == "kaggle") prefs.kagglePreset else opt.defaultModels.first()
                                                    scope.launch {
                                                        viewModel.prefsStore.updateImagineConfig(
                                                            provider = opt.id,
                                                            model = defaultModel,
                                                            apiKey = prefs.imagineApiKey,
                                                            customUrl = prefs.imagineCustomUrl,
                                                        )
                                                        viewModel.notifyPrefsChangedForSync()
                                                    }
                                                },
                                                label = { Text(opt.label.substringBefore(" ("), maxLines = 1, softWrap = false) },
                                            )
                                        }
                                    }
                                    SettingSwitchRow("Stealth Auto-Wipe Notebook After Render", prefs.kaggleAutoClean) { clean ->
                                        scope.launch {
                                            viewModel.prefsStore.updateKaggleFullSettings(autoClean = clean)
                                            viewModel.notifyPrefsChangedForSync()
                                        }
                                    }
                                    Text(
                                        text = "Stealth Auto-Wipe pushes a tiny CPU-only placeholder after downloading your JPEGs so no prompts or outputs remain on Kaggle.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CelTextMuted,
                                    )
                                }

                                // 2. Encrypted Kaggle Credentials (Android Keystore AES-256-GCM)
                                GlassCard(shape = RoundedCornerShape(22.dp)) {
                                    Text("Kaggle API Credentials (Encrypted)", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                    Text(
                                        text = "Stored in hardware-backed Android Keystore (AES-256-GCM). Use your Kaggle username & Legacy API Key from kaggle.com/settings.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CelTextSecondary,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    OutlinedTextField(
                                        value = kaggleUser,
                                        onValueChange = { kaggleUser = it },
                                        label = { Text("Kaggle Username") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = kaggleKey,
                                        onValueChange = { kaggleKey = it },
                                        label = { Text("Kaggle Legacy API Key") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = {
                                                viewModel.saveKaggleCredentials(
                                                    username = kaggleUser,
                                                    apiKey = kaggleKey,
                                                    hfToken = hfToken,
                                                    civitaiToken = civitaiToken,
                                                )
                                                viewModel.showSettingsFeedback("Kaggle credentials saved to Android Keystore.")
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("Save", maxLines = 1, softWrap = false)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.saveKaggleCredentials(
                                                    username = kaggleUser,
                                                    apiKey = kaggleKey,
                                                    hfToken = hfToken,
                                                    civitaiToken = civitaiToken,
                                                )
                                                viewModel.testKaggleConnection()
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text("Test API", maxLines = 1, softWrap = false)
                                        }
                                        OutlinedButton(
                                            onClick = { kaggleJsonImportLauncher.launch(arrayOf("application/json", "*/*")) },
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text("JSON", maxLines = 1, softWrap = false)
                                        }
                                    }
                                    uiState.kaggleTestResult?.let { msg ->
                                        Spacer(Modifier.height(8.dp))
                                        val isOk = msg.startsWith("Connected", ignoreCase = true) || msg.contains("verified", ignoreCase = true)
                                        Text(
                                            text = msg,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isOk) CelEmeraldThought else CelAmber,
                                        )
                                    }
                                }

                                // 3. Active SDXL Preset & Optional Tokens
                                GlassCard(shape = RoundedCornerShape(22.dp)) {
                                    Text("Default Checkpoint Preset", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                    Spacer(Modifier.height(8.dp))
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        KaggleImageEngine.MODEL_PRESETS.forEach { preset ->
                                            FilterChip(
                                                selected = prefs.kagglePreset == preset.label,
                                                onClick = {
                                                    scope.launch {
                                                        viewModel.prefsStore.updateKaggleFullSettings(
                                                            preset = preset.label,
                                                            modelMode = if (preset.mode == "custom") prefs.kaggleModelMode else preset.mode,
                                                            hfModel = preset.hfModel.ifBlank { null },
                                                            civitaiUrl = if (preset.mode == "civitai") preset.civitaiUrl else null,
                                                            loraUrl = if (preset.mode == "civitai") preset.loraUrl else null,
                                                            steps = preset.steps,
                                                            guidance = preset.guidance,
                                                        )
                                                        viewModel.notifyPrefsChangedForSync()
                                                    }
                                                },
                                                label = { Text(preset.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    OutlinedTextField(
                                        value = hfToken,
                                        onValueChange = { hfToken = it },
                                        label = { Text("Optional HuggingFace Token (gated models)") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = civitaiToken,
                                        onValueChange = { civitaiToken = it },
                                        label = { Text("Optional Civitai API Token (gated checkpoints/LoRAs)") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.secureKaggleStore.saveHfToken(hfToken)
                                            viewModel.secureKaggleStore.saveCivitaiToken(civitaiToken)
                                            viewModel.showSettingsFeedback("Optional HF & Civitai tokens encrypted & saved.")
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text("Save Optional Tokens", maxLines = 1, softWrap = false)
                                    }
                                }

                                // 4. Phase-5 Cloud Model Cache Manager (Zero GPU Quota)
                                GlassCard(shape = RoundedCornerShape(22.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Phase-5 Cloud Model Cache", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                            Text(
                                                text = "Pre-caches Civitai checkpoints into private Kaggle Datasets (CPU-only, 0 GPU quota) so renders load in ~10s!",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = CelTextSecondary,
                                            )
                                        }
                                        IconButton(onClick = { viewModel.refreshKaggleCache() }) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh cache", tint = CelLavender)
                                        }
                                    }
                                    if (uiState.kaggleCacheStatusText.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = uiState.kaggleCacheStatusText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = CelLavender,
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    listOf(KaggleImageEngine.PRESET_NOVA_CARTOON, KaggleImageEngine.PRESET_JUGGERNAUT).forEach { presetLabel ->
                                        val entry = uiState.kaggleCacheStatusMap[presetLabel]
                                        val isBusy = uiState.kaggleCacheBusyPreset == presetLabel
                                        val isHealthy = entry?.healthy == true
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(CelTerminalBg.copy(alpha = 0.72f))
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (isHealthy) Icons.Rounded.CheckCircle else Icons.Rounded.CloudSync,
                                                contentDescription = null,
                                                tint = if (isHealthy) CelEmeraldThought else CelTextMuted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(presetLabel, style = MaterialTheme.typography.labelMedium, color = CelTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    text = if (isHealthy) {
                                                        "Cached · ${String.format(Locale.US, "%.2f", (entry?.bytes ?: 0L) / 1_073_741_824.0)} GB ready"
                                                    } else if (isBusy) {
                                                        "Building cloud dataset (CPU-only)..."
                                                    } else {
                                                        "Not cached (downloads per run)"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isHealthy) CelEmeraldThought else CelTextMuted,
                                                )
                                            }
                                            if (isHealthy) {
                                                IconButton(
                                                    onClick = { viewModel.deleteKaggleCache(presetLabel) },
                                                    enabled = uiState.kaggleCacheBusyPreset == null,
                                                    modifier = Modifier.size(30.dp),
                                                ) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete cache", tint = CelDangerRed, modifier = Modifier.size(16.dp))
                                                }
                                            } else {
                                                OutlinedButton(
                                                    onClick = { viewModel.buildKaggleCache(presetLabel) },
                                                    enabled = uiState.kaggleCacheBusyPreset == null,
                                                    shape = RoundedCornerShape(10.dp),
                                                ) {
                                                    if (isBusy) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                                    else Text("Cache", maxLines = 1, softWrap = false)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsCategory.PERSONAS -> {
                        // All Personas (Built-ins + Custom, all editable & deletable + Restore Defaults!)
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = visuals.primary)
                                        Text("All Personas (${uiState.customPersonas.size})", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                    }
                                    Row {
                                        IconButton(onClick = { viewModel.restoreDefaultPersonas() }) {
                                            Icon(Icons.Rounded.Restore, contentDescription = "Restore default personas", tint = CelLavender)
                                        }
                                        IconButton(
                                            onClick = {
                                                editingPersona = null
                                                showPersonaDialog = true
                                            },
                                            modifier = Modifier.testTag("settings_add_persona"),
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = "Add persona", tint = visuals.primary)
                                        }
                                    }
                                }
                                Text(
                                    text = "Edit or remove any persona (including Cel's defaults). Tap Restore anytime to bring defaults back.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CelTextSecondary,
                                )
                                Spacer(Modifier.height(8.dp))
                                uiState.customPersonas.forEach { p ->
                                    val accent = runCatching { Color(android.graphics.Color.parseColor(p.accentHex)) }.getOrDefault(visuals.primary)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(CelTerminalBg.copy(alpha = 0.72f))
                                            .clickable {
                                                editingPersona = p
                                                showPersonaDialog = true
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        VectorBadgeIcon(iconKey = p.iconKey, contentDescription = p.name, tint = accent, containerSize = 30.dp, iconSize = 16.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(p.name, style = MaterialTheme.typography.titleSmall, color = CelTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (p.tagline.isNotBlank()) {
                                                Text(p.tagline, style = MaterialTheme.typography.labelSmall, color = CelTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                editingPersona = p
                                                showPersonaDialog = true
                                            },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit persona", tint = CelLavender, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(
                                            onClick = { viewModel.deleteCustomPersona(p.id) },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete persona", tint = CelDangerRed, modifier = Modifier.size(17.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // Persistent Memories
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.Psychology, contentDescription = null, tint = visuals.tertiary)
                                        Text("Persistent Memories (${uiState.memories.size})", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                    }
                                    IconButton(onClick = { showAddMemory = true }, modifier = Modifier.testTag("settings_add_memory")) {
                                        Icon(Icons.Rounded.Add, contentDescription = "Add memory", tint = visuals.tertiary)
                                    }
                                }
                                if (uiState.memories.isEmpty()) {
                                    Text("Injected into every prompt across all providers.", style = MaterialTheme.typography.bodySmall, color = CelTextSecondary)
                                } else {
                                    uiState.memories.forEach { m ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(checked = m.enabled, onCheckedChange = { viewModel.toggleMemory(m) })
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(m.title, style = MaterialTheme.typography.labelLarge, color = CelTextPrimary)
                                                Text(m.content, style = MaterialTheme.typography.bodySmall, color = CelTextSecondary, maxLines = 2)
                                            }
                                            IconButton(onClick = { viewModel.deleteMemory(m.id) }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Delete memory", tint = CelDangerRed, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsCategory.CONTEXT -> {
                        item {
                            val cfg = prefs.contextModify
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Context & GGUF Modify", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                        Text("Controls both API & Offline system injections + llama.cpp params", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                    }
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            viewModel.prefsStore.updateContextModify(ContextModifyConfig())
                                            viewModel.notifyPrefsChangedForSync()
                                        }
                                    }) {
                                        Text("Reset", maxLines = 1, softWrap = false)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                SettingSwitchRow("Include Active Persona Prompt", cfg.includePersona) {
                                    scope.launch {
                                        viewModel.prefsStore.updateContextModify(cfg.copy(includePersona = it))
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                SettingSwitchRow("Include Persistent Memories", cfg.includeMemories) {
                                    scope.launch {
                                        viewModel.prefsStore.updateContextModify(cfg.copy(includeMemories = it))
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                SettingSwitchRow("Include Illume Auto-Art Instructions", cfg.includeIllumeInstructions) {
                                    scope.launch {
                                        viewModel.prefsStore.updateContextModify(cfg.copy(includeIllumeInstructions = it))
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                SettingSwitchRow("Ask Which Image Engine in Chat", prefs.imagineAskEngineInChat) {
                                    scope.launch {
                                        viewModel.prefsStore.updateImagineAskEngineInChat(it)
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                Text(
                                    text = "Default Image Generation Engine",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CelLavender,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(bottom = 6.dp),
                                ) {
                                    CelSuite.HenryJayz.Cellium.ai.MultiImagineClient.PROVIDERS.forEach { opt ->
                                        FilterChip(
                                            selected = prefs.imagineProvider == opt.id,
                                            onClick = {
                                                val defaultModel = if (opt.id == "kaggle") prefs.kagglePreset else opt.defaultModels.first()
                                                scope.launch {
                                                    viewModel.prefsStore.updateImagineConfig(
                                                        provider = opt.id,
                                                        model = defaultModel,
                                                        apiKey = prefs.imagineApiKey,
                                                        customUrl = prefs.imagineCustomUrl,
                                                    )
                                                    viewModel.notifyPrefsChangedForSync()
                                                }
                                            },
                                            label = { Text(opt.label.substringBefore(" ("), maxLines = 1, softWrap = false) },
                                        )
                                    }
                                }
                                SettingSwitchRow("Include Agent / Shizuku Instructions", cfg.includeAgentInstructions) {
                                    scope.launch {
                                        viewModel.prefsStore.updateContextModify(cfg.copy(includeAgentInstructions = it))
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                SettingSwitchRow("Include Inline Mood Tag Instructions", cfg.includeMoodInstructions) {
                                    scope.launch {
                                        viewModel.prefsStore.updateContextModify(cfg.copy(includeMoodInstructions = it))
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }

                                var histDraft by remember(cfg.historyLimit) { mutableFloatStateOf(cfg.historyLimit.toFloat()) }
                                var ctxDraft by remember(cfg.ggufContextLength) { mutableFloatStateOf(cfg.ggufContextLength.toFloat()) }
                                var maxTokDraft by remember(cfg.ggufMaxTokens) { mutableFloatStateOf(cfg.ggufMaxTokens.toFloat()) }
                                var tempDraft by remember(cfg.ggufTemperature) { mutableFloatStateOf(cfg.ggufTemperature) }
                                var topPDraft by remember(cfg.ggufTopP) { mutableFloatStateOf(cfg.ggufTopP) }
                                var repDraft by remember(cfg.ggufRepeatPenalty) { mutableFloatStateOf(cfg.ggufRepeatPenalty) }
                                var threadsDraft by remember(cfg.ggufThreads) { mutableFloatStateOf(cfg.ggufThreads.toFloat()) }
                                var gpuLayersDraft by remember(cfg.ggufGpuLayers) { mutableFloatStateOf(cfg.ggufGpuLayers.toFloat()) }

                                Text(
                                    text = if (histDraft.toInt() >= 200) "History Turns Sent: Full History (up to 400)" else "History Turns Sent: ${histDraft.toInt()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CelLavender,
                                )
                                Slider(
                                    value = histDraft.coerceIn(4f, 200f),
                                    onValueChange = { histDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(historyLimit = histDraft.toInt())) } },
                                    valueRange = 4f..200f,
                                )

                                SettingSwitchRow("Smart Auto-Compact at 90% Context", prefs.autoCompactEnabled) {
                                    scope.launch {
                                        viewModel.prefsStore.updateAutoCompact(it)
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                Text(
                                    "Off: the chat suggests Compact now at 90% usage. On: it compacts automatically and keeps the last 7 messages verbatim.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CelTextSecondary,
                                )

                                HorizontalDivider(color = visuals.subtleBorder, modifier = Modifier.padding(vertical = 8.dp))
                                Text("Offline .gguf llama.cpp Knobs (No Caps)", style = MaterialTheme.typography.titleSmall, color = visuals.primary)
                                Spacer(Modifier.height(6.dp))

                                Text("Context Length (n_ctx): ${(ctxDraft.toInt() / 256) * 256}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                Slider(
                                    value = ctxDraft,
                                    onValueChange = { ctxDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufContextLength = (ctxDraft.toInt() / 256) * 256)) } },
                                    valueRange = 512f..32768f,
                                )
                                Text("Max Output Tokens: ${(maxTokDraft.toInt() / 64) * 64}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                Slider(
                                    value = maxTokDraft,
                                    onValueChange = { maxTokDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufMaxTokens = (maxTokDraft.toInt() / 64) * 64)) } },
                                    valueRange = 128f..16384f,
                                )
                                Text("Temperature: ${String.format(Locale.US, "%.2f", tempDraft)}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                Slider(
                                    value = tempDraft,
                                    onValueChange = { tempDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufTemperature = tempDraft)) } },
                                    valueRange = 0f..1.8f,
                                )
                                Text("Top-P: ${String.format(Locale.US, "%.2f", topPDraft)} · Top-K: ${cfg.ggufTopK}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                Slider(
                                    value = topPDraft,
                                    onValueChange = { topPDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufTopP = topPDraft)) } },
                                    valueRange = 0.1f..1.0f,
                                )
                                Text("Repeat Penalty: ${String.format(Locale.US, "%.2f", repDraft)}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                Slider(
                                    value = repDraft,
                                    onValueChange = { repDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufRepeatPenalty = repDraft)) } },
                                    valueRange = 1.0f..1.45f,
                                )
                                Text("CPU Threads: ${threadsDraft.toInt()}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                Slider(
                                    value = threadsDraft,
                                    onValueChange = { threadsDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufThreads = threadsDraft.toInt())) } },
                                    valueRange = 1f..16f,
                                )
                                Text("GPU Offload Layers: ${gpuLayersDraft.toInt()}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                Slider(
                                    value = gpuLayersDraft,
                                    onValueChange = { gpuLayersDraft = it },
                                    onValueChangeFinished = { scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufGpuLayers = gpuLayersDraft.toInt())) } },
                                    valueRange = 0f..99f,
                                )
                                SettingSwitchRow("Memory-Map Weights (mmap · Saves RAM)", cfg.ggufUseMmap) {
                                    scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufUseMmap = it)) }
                                }
                                SettingSwitchRow("Flash Attention (Lower KV-Cache RAM)", cfg.ggufFlashAttention) {
                                    scope.launch { viewModel.prefsStore.updateContextModify(cfg.copy(ggufFlashAttention = it)) }
                                }
                            }
                        }
                    }

                    SettingsCategory.AGENT -> {
                        item {
                            val shizukuColor = when (uiState.shizukuStatus) {
                                ShizukuStatus.CONNECTED_ROOT, ShizukuStatus.CONNECTED_SHELL -> CelEmeraldThought
                                ShizukuStatus.PERMISSION_REQUIRED, ShizukuStatus.BINDING -> CelAmber
                                ShizukuStatus.NOT_RUNNING -> CelDangerRed
                            }
                            val ramProgress = (processRamMb.toFloat() / prefs.ramGuardThresholdMb.coerceAtLeast(256).toFloat()).coerceIn(0f, 1f)
                            var workspaceDraft by remember(prefs.agentWorkspacePath) { mutableStateOf(prefs.agentWorkspacePath) }

                            GlassCard(highlighted = uiState.shizukuAntiKill, shape = RoundedCornerShape(22.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = shizukuColor)
                                    Column {
                                        Text("Shizuku, Agent & RAM Watchdog", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                        Text(
                                            text = "${uiState.shizukuStatus.name} · Live RAM $processRamMb / ${prefs.ramGuardThresholdMb} MB",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = shizukuColor,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { ramProgress },
                                    color = if (ramProgress > 0.85f) CelDangerRed else visuals.primary,
                                    trackColor = CelTerminalBg,
                                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(uiState.shizukuReport, style = MaterialTheme.typography.bodySmall, color = CelTextSecondary)
                                Spacer(Modifier.height(10.dp))

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { viewModel.shizukuBridge.requestPermission() },
                                        colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f).testTag("settings_shizuku_auth_button"),
                                    ) {
                                        Text("Authorize", maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.testShizukuCommand() },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f).testTag("settings_shizuku_test_button"),
                                    ) {
                                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Test Shell", maxLines = 1, softWrap = false)
                                    }
                                }

                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { viewModel.triggerManualShizukuAntiKill() },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("settings_shizuku_antikill_button"),
                                ) {
                                    Text("Apply Anti-Kill Protection Now", maxLines = 1, softWrap = false)
                                }

                                Spacer(Modifier.height(10.dp))
                                HorizontalDivider(color = visuals.subtleBorder)
                                Spacer(Modifier.height(10.dp))

                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.Folder, contentDescription = null, tint = CelEmeraldThought, modifier = Modifier.size(18.dp))
                                    Text("Agent Project Workspace Folder", style = MaterialTheme.typography.titleSmall, color = CelTextPrimary)
                                }
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = workspaceDraft,
                                    onValueChange = { workspaceDraft = it },
                                    label = { Text("Workspace Directory") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            viewModel.prefsStore.updateAgentWorkspace(workspaceDraft, prompted = true)
                                            viewModel.notifyPrefsChangedForSync()
                                            viewModel.showSettingsFeedback("Agent workspace path saved.")
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("Save Workspace Path", maxLines = 1, softWrap = false)
                                }

                                Spacer(Modifier.height(10.dp))
                                SettingSwitchRow("Auto-Protect When RAM Crosses Threshold", prefs.shizukuAutoGuard) {
                                    scope.launch {
                                        viewModel.prefsStore.updateShizukuSettings(it, prefs.ramGuardThresholdMb, prefs.agentAutoApproveSafe)
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                var ramGuardDraft by remember(prefs.ramGuardThresholdMb) { mutableFloatStateOf(prefs.ramGuardThresholdMb.toFloat()) }
                                Text(
                                    "RAM Guard Trigger: ${ramGuardDraft.toInt()} MB (${"%.1f".format(ramGuardDraft / 1024f)} GB)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CelTextSecondary,
                                )
                                Slider(
                                    value = ramGuardDraft,
                                    onValueChange = { ramGuardDraft = it },
                                    onValueChangeFinished = {
                                        scope.launch {
                                            viewModel.prefsStore.updateShizukuSettings(prefs.shizukuAutoGuard, ramGuardDraft.toInt(), prefs.agentAutoApproveSafe)
                                            viewModel.notifyPrefsChangedForSync()
                                        }
                                    },
                                    valueRange = 512f..16384f,
                                )
                                SettingSwitchRow("Enable AI Agent Mode (Shizuku Shell Calls)", prefs.agentModeEnabled) {
                                    scope.launch {
                                        viewModel.prefsStore.updateAgentMode(it)
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                SettingSwitchRow("Auto-Run Shizuku & Shell Commands", prefs.agentAutoApproveSafe) {
                                    scope.launch {
                                        viewModel.prefsStore.updateShizukuSettings(prefs.shizukuAutoGuard, prefs.ramGuardThresholdMb, it)
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                                Text(
                                    text = "Automatically executes agent shell & file commands without per-step confirmation (catastrophic wipes remain guarded).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CelTextMuted,
                                )
                            }
                        }
                    }

                    SettingsCategory.CLOUD -> {
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.CloudSync, contentDescription = null, tint = visuals.tertiary)
                                    Column {
                                        Text("Optional Google Cloud Sync", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                        Text(
                                            text = if (user != null) "Signed in: ${user.email ?: user.displayName}" else "Guest Mode Active (100% Local Room SQLite)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (user != null) CelEmeraldThought else CelLavender,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Privately syncs your API keys, starred models, hidden providers, settings, chats, templates, personas, and memories to your Google account (strictly private to your UID).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CelTextSecondary,
                                )
                                Spacer(Modifier.height(10.dp))
                                if (user != null) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { viewModel.syncWithGoogleCloud() },
                                            enabled = !uiState.isSyncingCloud,
                                            colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f).testTag("settings_sync_now_button"),
                                        ) {
                                            if (uiState.isSyncingCloud) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            else Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Sync Now", maxLines = 1, softWrap = false)
                                        }
                                        OutlinedButton(
                                            onClick = onSignOutGoogle,
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Guest", maxLines = 1, softWrap = false)
                                        }
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = onSignInWithGoogle,
                                        enabled = !googleAuthBusy,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().testTag("settings_google_signin_button"),
                                    ) {
                                        if (googleAuthBusy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Sign in with Google for Sync", maxLines = 1, softWrap = false)
                                    }
                                    if (signingSha1.isNotBlank()) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = "If Google sign-in was cancelled, register this APK signing SHA-1 in Firebase project gen-lang-client-0800491668 -> Project Settings -> CelSuite.HenryJayz.Cellium. Your synced chats stay safe in Firestore under your Google account.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CelTextSecondary,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = signingSha1,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = CelLavender,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    cm?.setPrimaryClip(ClipData.newPlainText("Cellium signing SHA-1", signingSha1))
                                                    viewModel.showSettingsFeedback("SHA-1 fingerprint copied. Add it to Firebase -> Project Settings -> Android app.", isError = false)
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text("Copy SHA-1", maxLines = 1, softWrap = false)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(
                                                                Intent.ACTION_VIEW,
                                                                Uri.parse("https://console.firebase.google.com/project/gen-lang-client-0800491668/settings/general/android:CelSuite.HenryJayz.Cellium"),
                                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        )
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Firebase", maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Cloud Storage Quota (ZIP Compressed) & Per-Item Manager (#1, #40)
                        if (user != null) {
                            item {
                                val summary = uiState.cloudStorageSummary
                                val isOwner = CloudSyncManager.isOwnerAccount(user.email)
                                val isUnlimited = summary?.isUnlimited == true || (isOwner && prefs.ownerUnlimitedStorage)
                                val usedBytes = summary?.usedBytes ?: 0L
                                val rawBytes = summary?.rawBytes ?: usedBytes
                                val quotaBytes = summary?.quotaBytes ?: CloudSyncManager.USER_QUOTA_BYTES
                                val pct = if (isUnlimited) 0f else (usedBytes.toFloat() / quotaBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                                val savedPct = if (rawBytes > usedBytes && rawBytes > 0L) {
                                    (((rawBytes - usedBytes) * 100L) / rawBytes).toInt()
                                } else 0

                                GlassCard(shape = RoundedCornerShape(22.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                            Icon(Icons.Rounded.Storage, contentDescription = null, tint = Color(0xFF60A5FA))
                                            Column {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text("Cloud Storage (ZIP)", style = MaterialTheme.typography.titleMedium, color = visuals.textPrimary)
                                                    Surface(
                                                        color = (if (isUnlimited) CelEmeraldThought else visuals.primary).copy(alpha = 0.18f),
                                                        shape = RoundedCornerShape(6.dp),
                                                    ) {
                                                        Text(
                                                            text = summary?.tierLabel ?: if (isUnlimited) "Owner · No Limit" else "Free",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                            color = if (isUnlimited) CelEmeraldThought else visuals.primary,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                }
                                                val usedFormatted = if (usedBytes >= 1024L * 1024L) {
                                                    "${String.format(Locale.US, "%.2f", usedBytes / (1024.0 * 1024.0))} MB"
                                                } else {
                                                    "${String.format(Locale.US, "%.1f", usedBytes / 1024.0)} KB"
                                                }
                                                val quotaFormatted = if (quotaBytes >= 1024L * 1024L) {
                                                    "${String.format(Locale.US, "%.2f", quotaBytes / (1024.0 * 1024.0))} MB"
                                                } else {
                                                    "${String.format(Locale.US, "%.1f", quotaBytes / 1024.0)} KB"
                                                }
                                                val usageLine = if (isUnlimited) {
                                                    "$usedFormatted ZIP · No Limit"
                                                } else {
                                                    "$usedFormatted / $quotaFormatted (${String.format(Locale.US, "%.1f", pct * 100f)}%)"
                                                }
                                                Text(
                                                    text = usageLine,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                    color = if (!isUnlimited && pct > 0.85f) CelDangerRed else CelEmeraldThought,
                                                )
                                                if (savedPct > 0) {
                                                    Text(
                                                        text = "Compressed from ${String.format(Locale.US, "%.1f", rawBytes / 1024.0)} KB raw (-$savedPct% smaller)",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = visuals.textSecondary,
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = { viewModel.refreshCloudStorage() },
                                            enabled = !uiState.cloudStorageLoading,
                                        ) {
                                            if (uiState.cloudStorageLoading) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            else Icon(Icons.Rounded.Refresh, contentDescription = "Refresh cloud storage", tint = CelLavender)
                                        }
                                    }

                                    // Owner-only No Limit Cloud Storage toggle (#40) - strictly hidden for guests and all other emails!
                                    if (isOwner) {
                                        Spacer(Modifier.height(8.dp))
                                        HorizontalDivider(color = visuals.dividerColor)
                                        Spacer(Modifier.height(4.dp))
                                        SettingSwitchRow("No Limit Cloud Storage (Owner)", prefs.ownerUnlimitedStorage) { unlimited ->
                                            viewModel.soundEngine.playToggle(unlimited)
                                            scope.launch {
                                                viewModel.prefsStore.updateOwnerUnlimitedStorage(unlimited)
                                                viewModel.refreshCloudStorage()
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        progress = { if (isUnlimited) 0.08f else pct },
                                        color = if (!isUnlimited && pct > 0.85f) CelDangerRed else visuals.primary,
                                        trackColor = visuals.cardBg,
                                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)),
                                    )
                                    Spacer(Modifier.height(8.dp))

                                    val cloudItems = summary?.items.orEmpty()
                                    val storageErr = uiState.cloudStorageError
                                    if (!storageErr.isNullOrBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = CelDangerRed.copy(alpha = 0.14f),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, CelDangerRed.copy(alpha = 0.55f)),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = CelDangerRed, modifier = Modifier.size(17.dp))
                                                    Text("Cloud Inspection Error", style = MaterialTheme.typography.labelLarge, color = CelDangerRed)
                                                }
                                                Text(
                                                    text = storageErr,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = visuals.textPrimary,
                                                )
                                                OutlinedButton(
                                                    onClick = { viewModel.refreshCloudStorage() },
                                                    enabled = !uiState.cloudStorageLoading,
                                                    shape = RoundedCornerShape(10.dp),
                                                ) {
                                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(5.dp))
                                                    Text("Retry Inspection", maxLines = 1, softWrap = false)
                                                }
                                            }
                                        }
                                    } else if (cloudItems.isEmpty()) {
                                        Text(
                                            text = if (uiState.cloudStorageLoading) "Inspecting your compressed cloud archives..." else "No cloud items yet. Tap Sync Now above to back up.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = visuals.textSecondary,
                                        )
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            cloudItems.forEach { item ->
                                                val isChatItem = item.collection == "archive_session" || item.collection == "sessions"
                                                val isExcluded = item.isExcludedFromSync || item.docId in prefs.excludedSyncSessionIds
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(visuals.cardBg)
                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = item.title,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = if (isExcluded) visuals.textMuted else visuals.textPrimary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        Text(
                                                            text = "${item.subtitle} · ${String.format(Locale.US, "%.1f", item.sizeBytes / 1024.0)} KB",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                            color = visuals.textMuted,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                    if (isChatItem) {
                                                        IconButton(
                                                            onClick = { viewModel.toggleExcludeChatFromCloudSync(item.docId) },
                                                            modifier = Modifier.size(30.dp),
                                                        ) {
                                                            Icon(
                                                                imageVector = if (isExcluded) Icons.Rounded.CloudOff else Icons.Rounded.CloudSync,
                                                                contentDescription = if (isExcluded) "Re-enable sync" else "Don't Sync",
                                                                tint = if (isExcluded) CelAmber else CelEmeraldThought,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                        }
                                                    }
                                                    if (item.collection != "account") {
                                                        IconButton(
                                                            onClick = { viewModel.deleteCloudStorageItem(item.collection, item.docId) },
                                                            modifier = Modifier.size(30.dp),
                                                        ) {
                                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete from cloud", tint = CelDangerRed, modifier = Modifier.size(16.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Permanently Locked Sync Images toggle (Cellium+)
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(CelAmber.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = CelAmber, modifier = Modifier.size(18.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text("Sync Images", style = MaterialTheme.typography.titleSmall, color = CelTextPrimary)
                                            Surface(
                                                color = CelAmber.copy(alpha = 0.18f),
                                                shape = RoundedCornerShape(6.dp),
                                            ) {
                                                Text(
                                                    text = "Cellium+",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                    color = CelAmber,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = "Images stay local on your phone to protect cloud space. Coming soon with Cellium+.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CelTextMuted,
                                        )
                                    }
                                    Switch(
                                        checked = false,
                                        onCheckedChange = null,
                                        enabled = false,
                                    )
                                }
                            }
                        }
                    }

                    SettingsCategory.SYSTEM -> {
                        // Replay the setup wizard without wiping chats or credentials
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, tint = CelLavender)
                                    Column {
                                        Text("Setup Wizard", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                        Text("Run the welcome, avatar and provider setup screens again. Your chats and keys stay safe.", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        viewModel.soundEngine.playClick()
                                        scope.launch { viewModel.prefsStore.restartSetupWizard() }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("settings_redo_setup_button"),
                                ) {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Redo Setup Screen", maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        // Kolab (KCT) tab visibility toggle for non-Kaggle users
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Terminal, contentDescription = null, tint = CelLavender)
                                    Column {
                                        Text("Kolab (KCT) Tab", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                        Text("Show or hide the Kaggle cloud box + OpenCode tab. Turn off if you don't use Kaggle.", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                SettingSwitchRow("Show Kolab (KCT) Tab", prefs.showKolabTab) { enabled ->
                                    scope.launch {
                                        viewModel.prefsStore.updateShowKolabTab(enabled)
                                        viewModel.notifyPrefsChangedForSync()
                                    }
                                }
                            }
                        }

                        // System Permissions & Direct Battery Optimization Popup (#10)
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Security, contentDescription = null, tint = Color(0xFF38BDF8))
                                    Column {
                                        Text("System Permissions & Power", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                        Text("Direct battery exemption popup, notifications & mic", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PermissionShortcutRow(
                                        icon = Icons.Rounded.BatteryChargingFull,
                                        label = "Battery Optimization Exemption",
                                        status = if (batteryUnrestricted) "Granted" else "Tap to Grant",
                                        granted = batteryUnrestricted,
                                        onClick = {
                                            viewModel.soundEngine.playClick()
                                            if (batteryUnrestricted) {
                                                // Already granted: open App Info > Battery cleanly so user can inspect without dead dialog
                                                val info = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                    data = Uri.fromParts("package", context.packageName, null)
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                runCatching { context.startActivity(info) }
                                            } else {
                                                val direct = Intent(
                                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                    Uri.parse("package:${context.packageName}"),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                runCatching { context.startActivity(direct) }.onFailure {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        testTag = "perm_battery_btn",
                                    )
                                    PermissionShortcutRow(
                                        icon = Icons.Rounded.NotificationsActive,
                                        label = "Bundled Chat Notifications",
                                        status = if (notifGranted) "Granted" else "Tap to Grant",
                                        granted = notifGranted,
                                        onClick = {
                                            if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                }
                                                runCatching { context.startActivity(intent) }
                                            }
                                        },
                                        testTag = "perm_notifications_btn",
                                    )
                                    PermissionShortcutRow(
                                        icon = Icons.Rounded.Mic,
                                        label = "Microphone (Live Voice & Wake Word)",
                                        status = if (micGranted) "Granted" else "Tap to Grant",
                                        granted = micGranted,
                                        onClick = {
                                            if (!micGranted) micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            else viewModel.showSettingsFeedback("Microphone permission already granted.")
                                        },
                                        testTag = "perm_mic_btn",
                                    )
                                    PermissionShortcutRow(
                                        icon = Icons.Rounded.SettingsApplications,
                                        label = "Android App Info & Storage Access",
                                        status = "System Info",
                                        granted = true,
                                        onClick = {
                                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.fromParts("package", context.packageName, null)
                                            }
                                            runCatching { context.startActivity(intent) }
                                        },
                                        testTag = "perm_app_info_btn",
                                    )
                                }
                            }
                        }

                        // Slash Prompt Templates (including editable unremovable /compact #14)
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = visuals.primary)
                                        Text("Slash Prompt Templates (${uiState.promptTemplates.size})", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                    }
                                    IconButton(
                                        onClick = {
                                            editingTemplate = null
                                            showTemplateDialog = true
                                        },
                                        modifier = Modifier.testTag("settings_add_template"),
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = "Add slash template", tint = visuals.primary)
                                    }
                                }
                                Text("Type / in Chat to trigger /compact, /illume, /web, /url, /agent, or custom templates. Tap any template to edit.", style = MaterialTheme.typography.bodySmall, color = CelTextSecondary)
                                Spacer(Modifier.height(6.dp))
                                uiState.promptTemplates.forEach { tpl ->
                                    val isCompact = tpl.id == "tpl_compact" || tpl.slashKey.trim().lowercase().removePrefix("/") == "compact"
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(CelTerminalBg.copy(alpha = 0.65f))
                                            .clickable {
                                                editingTemplate = tpl
                                                showTemplateDialog = true
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${tpl.slashKey} · ${tpl.title}${if (isCompact) " (Core)" else ""}",
                                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                                                color = CelLavender,
                                            )
                                            Text(tpl.promptBody, style = MaterialTheme.typography.bodySmall, color = CelTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        IconButton(
                                            onClick = {
                                                editingTemplate = tpl
                                                showTemplateDialog = true
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit template", tint = CelLavender, modifier = Modifier.size(16.dp))
                                        }
                                        if (!isCompact) {
                                            IconButton(
                                                onClick = { viewModel.deletePromptTemplate(tpl.id) },
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Delete template", tint = CelDangerRed, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Full JSON Backup
                        item {
                            GlassCard(shape = RoundedCornerShape(22.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Backup, contentDescription = null, tint = CelEmeraldThought)
                                    Column {
                                        Text("Full App Backup (.json)", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                        Text("Export or restore all chats, branches, personas, memories & templates", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                SettingSwitchRow("Include Local API Keys in Exported JSON", backupIncludeKeys) {
                                    backupIncludeKeys = it
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { exportBackupLauncher.launch("cellium_backup_v2612.json") },
                                        colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f).testTag("settings_export_backup_btn"),
                                    ) {
                                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Export JSON", maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(
                                        onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f).testTag("settings_import_backup_btn"),
                                    ) {
                                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Import JSON", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }

                        // About & Internal Crash / Runtime Logs (#5)
                        item {
                            var showLogsPreview by remember { mutableStateOf(false) }
                            var logRefreshKey by remember { mutableStateOf(0) }
                            val hasCrash = remember(logRefreshKey) {
                                CelSuite.HenryJayz.Cellium.core.CelliumCrashLogger.hasCrashLog(context)
                            }
                            val combinedLogs = remember(showLogsPreview, logRefreshKey) {
                                if (showLogsPreview) CelSuite.HenryJayz.Cellium.core.CelliumCrashLogger.readCombinedLogs(context) else ""
                            }

                            GlassCard(highlighted = hasCrash, shape = RoundedCornerShape(22.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(
                                            Icons.Rounded.Terminal,
                                            contentDescription = null,
                                            tint = if (hasCrash) CelDangerRed else CelLavender,
                                        )
                                        Column {
                                            Text("About & Internal Crash Logs", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                                            Text(
                                                text = "Cel.Cellium ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) · ${if (hasCrash) "Crash report saved" else "No crash recorded"}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                                color = if (hasCrash) CelDangerRed else CelTextSecondary,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Runtime errors and uncaught crash traces are automatically saved on-device so you can inspect or copy them anytime.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CelTextSecondary,
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            viewModel.soundEngine.playClick()
                                            val text = CelSuite.HenryJayz.Cellium.core.CelliumCrashLogger.readCombinedLogs(context)
                                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Cellium Logs", text))
                                            viewModel.showSettingsFeedback("Copied runtime & crash logs to clipboard.")
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("Copy Logs", maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            logRefreshKey++
                                            showLogsPreview = !showLogsPreview
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(if (showLogsPreview) "Hide Logs" else "View Logs", maxLines = 1, softWrap = false)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            CelSuite.HenryJayz.Cellium.core.CelliumCrashLogger.clearAllLogs(context)
                                            logRefreshKey++
                                            showLogsPreview = false
                                            viewModel.showSettingsFeedback("Cleared internal logs.")
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text("Clear", color = CelDangerRed, maxLines = 1, softWrap = false)
                                    }
                                }
                                if (showLogsPreview) {
                                    Spacer(Modifier.height(10.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = CelTerminalBg,
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                                    ) {
                                        Text(
                                            text = combinedLogs.takeLast(6000),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = CelTextSecondary,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        // Translucent scrim when overlay drawer is expanded (tapping outside closes without moving content)
        AnimatedVisibility(
            visible = drawerExpanded,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { drawerExpanded = false },
            )
        }

        // Floating Overlay Sidebar Drawer - displays full category names over the left rail without reflowing the page! (#3)
        AnimatedVisibility(
            visible = drawerExpanded,
            enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
        ) {
            Surface(
                color = visuals.surfaceBg,
                tonalElevation = 8.dp,
                shadowElevation = 14.dp,
                modifier = Modifier
                    .width(264.dp)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("Settings", style = MaterialTheme.typography.titleMedium, color = visuals.textPrimary, fontWeight = FontWeight.SemiBold)
                            Text("${BuildConfig.VERSION_NAME} · Cel.Cellium", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono), color = visuals.textMuted)
                        }
                        IconButton(onClick = { drawerExpanded = false }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close Menu", tint = visuals.textSecondary)
                        }
                    }

                    OutlinedTextField(
                        value = drawerSearch,
                        onValueChange = { drawerSearch = it },
                        placeholder = { Text("Filter settings...", style = MaterialTheme.typography.bodySmall) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp), tint = CelLavender) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    HorizontalDivider(color = visuals.dividerColor)

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(filteredDrawerCategories, key = { it.name }) { catItem ->
                            val selected = activeCategory == catItem
                            val accent = Color(catItem.accentHex)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) accent.copy(alpha = 0.20f) else Color.Transparent)
                                    .clickable { selectCategory(catItem) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(catItem.icon, contentDescription = null, tint = if (selected) accent else visuals.textMuted, modifier = Modifier.size(19.dp))
                                Text(
                                    text = catItem.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) visuals.textPrimary else visuals.textSecondary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = visuals.dividerColor)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                drawerExpanded = false
                                viewModel.soundEngine.playPop()
                                onOpenAvatarStudio()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Face, contentDescription = null, tint = visuals.primary, modifier = Modifier.size(19.dp))
                        Text("Avatar Studio", style = MaterialTheme.typography.bodySmall, color = visuals.textPrimary)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                drawerExpanded = false
                                viewModel.soundEngine.playPop()
                                onOpenStats()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.BarChart, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(19.dp))
                        Text("Stats & Dev Logs", style = MaterialTheme.typography.bodySmall, color = visuals.textPrimary)
                    }
                }
            }
        }
    }

    // Quota Exceeded Interactive Management Dialog (#1)
    if (uiState.cloudQuotaExceededChats.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissCloudQuotaDialog() },
            title = { Text("Cloud Storage Full") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Your compressed chat archive exceeded your cloud storage quota. Mark large chats as 'Don't Sync' (keeps them local) or delete them from the cloud:",
                        style = MaterialTheme.typography.bodySmall,
                        color = visuals.textSecondary,
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(uiState.cloudQuotaExceededChats, key = { it.docId }) { chatItem ->
                            val isExcl = chatItem.docId in prefs.excludedSyncSessionIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(visuals.cardBg)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(chatItem.title, style = MaterialTheme.typography.labelMedium, color = visuals.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${chatItem.subtitle} · ${String.format(Locale.US, "%.1f", chatItem.sizeBytes / 1024.0)} KB",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = visuals.textMuted,
                                    )
                                }
                                TextButton(onClick = { viewModel.toggleExcludeChatFromCloudSync(chatItem.docId) }) {
                                    Text(if (isExcl) "Sync" else "Don't Sync", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.dismissCloudQuotaDialog()
                    viewModel.syncWithGoogleCloud()
                }) {
                    Text("Retry Sync", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissCloudQuotaDialog() }) {
                    Text("Close", maxLines = 1, softWrap = false)
                }
            },
        )
    }

    // Add / Edit Persona Dialog (works for ALL personas including built-ins)
    if (showPersonaDialog) {
        val existing = editingPersona
        var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
        var selectedIconKey by remember(existing?.id) { mutableStateOf(existing?.iconKey?.ifBlank { "sparkle" } ?: "sparkle") }
        var tagline by remember(existing?.id) { mutableStateOf(existing?.tagline.orEmpty()) }
        var prompt by remember(existing?.id) { mutableStateOf(existing?.systemPrompt.orEmpty()) }
        val accentHex = existing?.accentHex?.ifBlank { "#A855F7" } ?: "#A855F7"

        AlertDialog(
            onDismissRequest = { showPersonaDialog = false },
            title = { Text(if (existing == null) "New Persona" else "Edit Persona") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    Text("Icon Badge", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CelliumIcons.SELECTABLE_PERSONA_KEYS.forEach { (key, label) ->
                            val active = key == selectedIconKey
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) visuals.primary.copy(alpha = 0.28f) else CelTerminalBg)
                                    .border(1.dp, if (active) visuals.primary else visuals.subtleBorder, RoundedCornerShape(10.dp))
                                    .clickable { selectedIconKey = key },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = CelliumIcons.resolve(key),
                                    contentDescription = label,
                                    tint = if (active) visuals.primary else CelTextSecondary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = tagline, onValueChange = { tagline = it }, label = { Text("Tagline") }, singleLine = true)
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text("System Prompt") }, minLines = 3)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.savePersona(existing?.id, name, selectedIconKey, tagline, prompt, accentHex)
                        showPersonaDialog = false
                    },
                    enabled = name.isNotBlank() && prompt.isNotBlank(),
                ) { Text("Save", maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { showPersonaDialog = false }) { Text("Cancel", maxLines = 1, softWrap = false) } },
        )
    }

    if (showAddMemory) {
        var title by remember { mutableStateOf("") }
        var content by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddMemory = false },
            title = { Text("New Persistent Memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text("Memory Detail") }, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.addMemory(title, content)
                        showAddMemory = false
                    },
                    enabled = title.isNotBlank() && content.isNotBlank(),
                ) { Text("Save", maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { showAddMemory = false }) { Text("Cancel", maxLines = 1, softWrap = false) } },
        )
    }

    // Add / Edit Slash Template Dialog (keeps /compact trigger locked while allowing prompt customization)
    if (showTemplateDialog) {
        val existing = editingTemplate
        val isCompact = existing?.id == "tpl_compact" || existing?.slashKey?.trim()?.lowercase()?.removePrefix("/") == "compact"
        var trigger by remember(existing?.id) { mutableStateOf(existing?.slashKey ?: "/custom") }
        var title by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
        var body by remember(existing?.id) { mutableStateOf(existing?.promptBody.orEmpty()) }

        AlertDialog(
            onDismissRequest = { showTemplateDialog = false },
            title = { Text(if (existing == null) "New Slash Template" else if (isCompact) "Edit /compact Prompt" else "Edit Slash Template") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = trigger,
                        onValueChange = { if (!isCompact) trigger = it },
                        enabled = !isCompact,
                        label = { Text("Trigger (e.g. /eli5)") },
                        singleLine = true,
                    )
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Prompt Body") }, minLines = 4)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.savePromptTemplate(existing?.id, if (isCompact) "/compact" else trigger, title, body)
                        showTemplateDialog = false
                    },
                    enabled = trigger.isNotBlank() && body.isNotBlank(),
                ) { Text("Save", maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { showTemplateDialog = false }) { Text("Cancel", maxLines = 1, softWrap = false) } },
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title.uppercase(Locale.US),
            style = MaterialTheme.typography.labelSmall,
            color = CelLavender,
            modifier = Modifier.padding(start = 6.dp),
        )
        GlassCard(shape = RoundedCornerShape(22.dp), contentPadding = 6.dp) {
            content()
        }
    }
}

@Composable
private fun SettingsGroupRow(
    cat: SettingsCategory,
    subtitle: String,
    onClick: () -> Unit,
) {
    val accent = Color(cat.accentHex)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(cat.icon, contentDescription = cat.title, tint = accent, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(cat.title, style = MaterialTheme.typography.titleSmall, color = CelTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = CelTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = CelTextMuted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsCategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(visuals.glassSurface)
            .border(1.dp, visuals.subtleBorder, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = CelTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = CelTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = CelTextMuted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun StudioQuickTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        color = CelTerminalBg.copy(alpha = 0.72f),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(19.dp))
            }
            Text(title, style = MaterialTheme.typography.titleSmall, color = CelTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = CelTextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PermissionShortcutRow(
    icon: ImageVector,
    label: String,
    status: String,
    granted: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val visuals = LocalCelliumVisuals.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CelTerminalBg.copy(alpha = 0.72f))
            .border(1.dp, visuals.subtleBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (granted) CelEmeraldThought else CelAmber, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = CelTextPrimary, modifier = Modifier.weight(1f))
        Surface(
            color = (if (granted) CelEmeraldThought else CelAmber).copy(alpha = 0.16f),
            shape = RoundedCornerShape(8.dp),
        ) {
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = if (granted) CelEmeraldThought else CelAmber,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun SettingsFeedbackBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    val accent = if (isError) CelDangerRed else CelEmeraldThought
    Surface(
        color = accent.copy(alpha = 0.18f),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = CelTextPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(26.dp),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}
