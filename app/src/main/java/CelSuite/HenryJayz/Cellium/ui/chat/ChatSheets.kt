package CelSuite.HenryJayz.Cellium.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalog
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalogEntry
import CelSuite.HenryJayz.Cellium.ai.ProviderPresets
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.StarredModelEntry
import CelSuite.HenryJayz.Cellium.data.BuiltInPersonas
import CelSuite.HenryJayz.Cellium.data.local.CustomPersonaEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.data.local.SessionEntity
import CelSuite.HenryJayz.Cellium.ui.components.VectorBadgeIcon
import CelSuite.HenryJayz.Cellium.ui.components.CelliumIcons
import CelSuite.HenryJayz.Cellium.ui.theme.CelAmber
import CelSuite.HenryJayz.Cellium.ui.theme.CelDangerRed
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextMuted
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTerminalBg
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Searchable 200+ AI Provider Dropdown Sheet with:
 * - Starred favorite models pinned at the top for 1-tap switching
 * - Usage-frequency sorting (most used providers rise automatically)
 * - Hide / Unhide providers toggle (hidden providers stay searchable)
 * - Instant API Key popup callback when selecting a keyed provider without a key
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSearchDropdownSheet(
    savedProviders: List<ProviderProfileEntity>,
    activeProviderId: String?,
    onSelectCatalogProvider: (ProviderCatalogEntry) -> Unit,
    onSelectSavedProviderModel: (String, String) -> Unit,
    onOpenSettingsProviders: () -> Unit,
    onDismiss: () -> Unit,
    onFetchActiveModels: (suspend (ProviderProfileEntity) -> Result<List<String>>)? = null,
    hiddenProviderIds: Set<String> = emptySet(),
    starredModels: List<StarredModelEntry> = emptyList(),
    onToggleHideProvider: ((String) -> Unit)? = null,
    onToggleStarModel: ((String, String, String) -> Unit)? = null,
    onRequestConfigureKey: ((ProviderProfileEntity) -> Unit)? = null,
    dismissOnProviderPick: Boolean = true,
) {
    val visuals = LocalCelliumVisuals.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var modelQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showHidden by remember { mutableStateOf(false) }
    var showActiveModels by remember { mutableStateOf(false) }
    var fetchingModels by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var liveFetchedModels by remember(activeProviderId) { mutableStateOf<List<String>?>(null) }
    val categories = remember {
        listOf("All", "Popular", "Free", "Frontier", "Fast", "Aggregator", "Regional", "Enterprise", "Local", "Offline")
    }
    val savedById = remember(savedProviders) { savedProviders.associateBy { it.id } }
    val activeSaved = savedById[activeProviderId]
    val starredKeys = remember(starredModels) {
        starredModels.map { "${it.providerId}::${it.modelName}" }.toSet()
    }

    LaunchedEffect(activeSaved?.id, activeSaved?.apiKey) {
        val target = activeSaved ?: return@LaunchedEffect
        val cached = ProviderPresets.decodeModels(target.cachedModelsJson)
        if (target.protocol != "on_device" &&
            target.requiresKey &&
            target.apiKey.isNotBlank() &&
            cached.isEmpty() &&
            onFetchActiveModels != null &&
            !fetchingModels
        ) {
            fetchingModels = true
            fetchError = null
            val res = onFetchActiveModels(target)
            fetchingModels = false
            res.onSuccess { list -> liveFetchedModels = list }
                .onFailure { err -> fetchError = err.localizedMessage ?: "Failed to load models" }
        }
    }

    val filtered = remember(query, selectedCategory, hiddenProviderIds, showHidden, savedById) {
        val base = ProviderCatalog.search(query)
        val catFiltered = when (selectedCategory) {
            "All" -> base
            "Popular" -> base.filter { it.popular }
            else -> base.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
        val visibilityFiltered = if (query.isNotBlank() || showHidden) {
            catFiltered
        } else {
            catFiltered.filter { it.id !in hiddenProviderIds || it.id == activeProviderId }
        }
        visibilityFiltered.sortedWith(
            compareByDescending<ProviderCatalogEntry> { savedById[it.id]?.usageCount ?: 0 }
                .thenByDescending { it.popular }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF120B21),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Slim header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Providers",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = CelTextPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = "${ProviderCatalog.ALL.size} providers · tap a row to connect",
                        style = MaterialTheme.typography.labelSmall,
                        color = CelTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = { onDismiss(); onOpenSettingsProviders() },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Keys", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search providers or models", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = CelLavender, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("provider_search_input"),
            )

            // Compact category pills
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                categories.forEach { cat ->
                    val sel = selectedCategory == cat
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = if (sel) visuals.primary.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.055f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (sel) visuals.activeBorder else Color.White.copy(alpha = 0.10f)),
                        modifier = Modifier.clickable { selectedCategory = cat },
                    ) {
                        Text(
                            text = cat,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sel) CelTextPrimary else CelTextSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                if (hiddenProviderIds.isNotEmpty()) {
                    val sel = showHidden
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = if (sel) CelAmber.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.055f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (sel) CelAmber.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.10f)),
                        modifier = Modifier.clickable { showHidden = !showHidden },
                    ) {
                        Text(
                            text = if (showHidden) "Hidden ON (${hiddenProviderIds.size})" else "Hidden (${hiddenProviderIds.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sel) CelAmber else CelTextSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            // Active provider compact model switcher (collapsed by default so it never eats the sheet)
            if (activeSaved != null && query.isBlank() && activeSaved.protocol != "on_device") {
                val allModels = remember(activeSaved.cachedModelsJson, activeSaved.selectedModel, liveFetchedModels) {
                    val base = liveFetchedModels ?: ProviderPresets.decodeModels(activeSaved.cachedModelsJson)
                    (base + activeSaved.selectedModel).filter { it.isNotBlank() }.distinct()
                }
                val filteredModels = remember(allModels, modelQuery) {
                    val mq = modelQuery.trim().lowercase()
                    if (mq.isEmpty()) allModels else allModels.filter { it.lowercase().contains(mq) }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(visuals.primary.copy(alpha = 0.10f))
                        .border(1.dp, visuals.primary.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VectorBadgeIcon(
                            iconKey = activeSaved.badge,
                            contentDescription = null,
                            tint = visuals.primary,
                            containerSize = 26.dp,
                            iconSize = 14.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Active · ${activeSaved.name}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CelTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = activeSaved.selectedModel.ifBlank { "No model selected" },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = CelLavender,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (onFetchActiveModels != null) {
                            TextButton(
                                onClick = {
                                    fetchingModels = true
                                    fetchError = null
                                    scope.launch {
                                        val res = onFetchActiveModels(activeSaved)
                                        fetchingModels = false
                                        res.onSuccess { list ->
                                            liveFetchedModels = list
                                            if (list.isNotEmpty()) showActiveModels = true
                                        }.onFailure { err ->
                                            fetchError = err.localizedMessage ?: "Failed to ping key"
                                        }
                                    }
                                },
                                enabled = !fetchingModels,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                if (fetchingModels) {
                                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.size(4.dp))
                                Text("Ping", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (showActiveModels) visuals.primary.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.clickable { showActiveModels = !showActiveModels },
                        ) {
                            Text(
                                text = if (showActiveModels) "Hide" else "Models (${allModels.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = CelTextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }
                    if (fetchError != null) {
                        Text(fetchError!!, style = MaterialTheme.typography.labelSmall, color = CelDangerRed, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (showActiveModels) {
                        if (allModels.size > 6) {
                            OutlinedTextField(
                                value = modelQuery,
                                onValueChange = { modelQuery = it },
                                placeholder = { Text("Search ${allModels.size} models", style = MaterialTheme.typography.labelSmall) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(14.dp), tint = CelLavender) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().testTag("active_model_search_input"),
                            )
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 132.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            items(filteredModels.take(60), key = { "active_model_$it" }) { m ->
                                val isSel = m == activeSaved.selectedModel
                                val isStarred = "${activeSaved.id}::$m" in starredKeys
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSel) visuals.primary.copy(alpha = 0.24f) else CelTerminalBg.copy(alpha = 0.55f))
                                        .clickable {
                                            onSelectSavedProviderModel(activeSaved.id, m)
                                            onDismiss()
                                        }
                                        .padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = m.removePrefix("models/"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = if (isSel) CelTextPrimary else CelTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (onToggleStarModel != null) {
                                        IconButton(
                                            onClick = { onToggleStarModel(activeSaved.id, activeSaved.name, m) },
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                                contentDescription = if (isStarred) "Unstar model" else "Star model",
                                                tint = if (isStarred) CelAmber else CelTextMuted,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                    if (isSel) {
                                        Icon(Icons.Rounded.Check, contentDescription = "Selected model", tint = visuals.primary, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Starred favorites compact strip
            if (starredModels.isNotEmpty() && query.isBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("★", style = MaterialTheme.typography.labelSmall, color = CelAmber)
                    starredModels.take(12).forEach { star ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CelAmber.copy(alpha = 0.10f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, CelAmber.copy(alpha = 0.32f)),
                            modifier = Modifier.clickable {
                                onSelectSavedProviderModel(star.providerId, star.modelName)
                                onDismiss()
                            },
                        ) {
                            Text(
                                text = "${star.providerName.substringBefore(" ").take(10)} · ${star.modelName.removePrefix("models/").take(16)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = CelTextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Main provider list: slim, grouped visually by category order, scannable
            if (filtered.isEmpty()) {
                Text(
                    text = "No providers match \"$query\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextMuted,
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 430.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filtered, key = { it.id }) { entry ->
                        val saved = savedById[entry.id]
                        val isActive = entry.id == activeProviderId
                        val isHidden = entry.id in hiddenProviderIds
                        val hasKey = !saved?.apiKey.isNullOrBlank()
                        val catColor = CelliumIcons.accentForCategory(entry.category)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (isActive) visuals.primary.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.035f))
                                .border(
                                    width = 1.dp,
                                    color = if (isActive) visuals.activeBorder else Color.White.copy(alpha = 0.075f),
                                    shape = RoundedCornerShape(11.dp),
                                )
                                .clickable {
                                    if (entry.requiresKey && !hasKey && onRequestConfigureKey != null) {
                                        onDismiss()
                                        onRequestConfigureKey(saved ?: entry.toEntity())
                                    } else {
                                        onSelectCatalogProvider(entry)
                                        val needsExplicitModelPick = !dismissOnProviderPick ||
                                            (entry.requiresKey && saved?.selectedModel.isNullOrBlank())
                                        if (needsExplicitModelPick) {
                                            query = ""
                                            modelQuery = ""
                                        } else {
                                            onDismiss()
                                        }
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VectorBadgeIcon(
                                iconKey = entry.iconKey,
                                contentDescription = entry.name,
                                tint = catColor,
                                containerSize = 27.dp,
                                iconSize = 14.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isHidden) CelTextMuted else CelTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subtitle = buildString {
                                    append(if (!entry.requiresKey) "Ready · no key" else if (hasKey) "Key saved" else "Needs API key")
                                    append(" · ")
                                    append(saved?.selectedModel?.ifBlank { null } ?: entry.defaultModel.ifBlank { ProviderCatalog.methodLabel(entry) })
                                    if ((saved?.usageCount ?: 0) > 0) append(" · ${saved!!.usageCount} uses")
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = CelTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = if (!entry.requiresKey) "FREE" else entry.category.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontSize = 9.sp),
                                color = catColor,
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (hasKey) {
                                Icon(Icons.Rounded.Key, contentDescription = "Key saved", tint = CelEmeraldThought, modifier = Modifier.size(13.dp))
                            }
                            if (onToggleHideProvider != null && !isActive) {
                                IconButton(
                                    onClick = { onToggleHideProvider(entry.id) },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                        contentDescription = if (isHidden) "Unhide provider" else "Hide provider",
                                        tint = CelTextMuted,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            if (isActive) {
                                Icon(Icons.Rounded.Check, contentDescription = "Active", tint = visuals.primary, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SessionsDrawerSheet(
    sessions: List<SessionEntity>,
    activeSessionId: String?,
    onSearchContent: suspend (String) -> Set<String>,
    onSelect: (String) -> Unit,
    onNewChat: () -> Unit,
    onOpenArena: () -> Unit,
    onOpenArenaSession: (String) -> Unit,
    onTogglePin: (SessionEntity) -> Unit,
    onToggleArchive: (SessionEntity) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (SessionEntity, String) -> Unit = { _, _ -> },
    onExportMd: () -> Unit,
    onExportJson: () -> Unit,
    onDismiss: () -> Unit,
    hasVaultPin: Boolean = false,
    onVerifyVaultPin: (String) -> Boolean = { false },
    onSetVaultPin: (String) -> Unit = {},
    onToggleLock: (SessionEntity) -> Unit = {},
    onWipeLockedChats: () -> Unit = {},
    sendingSessions: Set<String> = emptySet(),
    offlineQueuedSessions: Set<String> = emptySet(),
    pendingActionSessions: Set<String> = emptySet(),
    unreadReplySessions: Set<String> = emptySet(),
) {
    val visuals = LocalCelliumVisuals.current
    var search by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var contentMatchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showVaultDialog by remember { mutableStateOf(false) }
    var vaultCreatePinMode by remember { mutableStateOf(false) }
    var pendingSessionToLock by remember { mutableStateOf<SessionEntity?>(null) }
    var renameTarget by remember { mutableStateOf<SessionEntity?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    LaunchedEffect(search) {
        contentMatchIds = if (search.trim().length >= 2) onSearchContent(search) else emptySet()
    }

    val visiblePublicSessions = remember(sessions) { sessions.filter { !it.isLocked } }
    val lockedSessions = remember(sessions) { sessions.filter { it.isLocked } }

    val filtered = remember(visiblePublicSessions, search, showArchived, contentMatchIds) {
        val q = search.trim().lowercase()
        visiblePublicSessions.filter { s ->
            val archiveOk = if (showArchived) s.archived else !s.archived
            val queryOk = q.isEmpty() ||
                s.title.lowercase().contains(q) ||
                s.lastMessagePreview.lowercase().contains(q) ||
                s.id in contentMatchIds
            archiveOk && queryOk
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF130B24)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Sessions & Arena",
                    style = MaterialTheme.typography.titleMedium,
                    color = CelTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = {
                            vaultCreatePinMode = !hasVaultPin
                            pendingSessionToLock = null
                            showVaultDialog = true
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(visuals.primary.copy(alpha = 0.16f))
                            .border(1.dp, visuals.activeBorder, RoundedCornerShape(10.dp))
                            .testTag("drawer_vault_button"),
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = "Locked Chats Vault", tint = CelLavender, modifier = Modifier.size(18.dp))
                    }
                    OutlinedButton(
                        onClick = { onDismiss(); onOpenArena() },
                        modifier = Modifier.testTag("drawer_arena_button"),
                    ) {
                        Icon(Icons.Rounded.Forum, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Arena", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = { onNewChat(); onDismiss() },
                        colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("New", maxLines = 1, softWrap = false)
                    }
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search titles & message contents...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = CelLavender) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("sessions_search_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showArchived,
                        onClick = { showArchived = false },
                        label = { Text("Active (${visiblePublicSessions.count { !it.archived }})", maxLines = 1, softWrap = false) },
                    )
                    FilterChip(
                        selected = showArchived,
                        onClick = { showArchived = true },
                        label = { Text("Archived (${visiblePublicSessions.count { it.archived }})", maxLines = 1, softWrap = false) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onExportMd, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Download, contentDescription = "Export Markdown", tint = CelLavender, modifier = Modifier.size(18.dp))
                    }
                    OutlinedButton(onClick = onExportJson) {
                        Text("JSON", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.id }) { s ->
                    val active = s.id == activeSessionId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) visuals.primary.copy(alpha = 0.22f) else visuals.glassSurface)
                            .border(1.dp, if (active) visuals.activeBorder else visuals.subtleBorder, RoundedCornerShape(14.dp))
                            .combinedClickable(
                                onClick = {
                                    onDismiss()
                                    if (s.isArena) onOpenArenaSession(s.id) else onSelect(s.id)
                                },
                                onLongClick = {
                                    renameTarget = s
                                    renameDraft = s.title
                                },
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (s.isArena) {
                            VectorBadgeIcon(
                                iconKey = "forum",
                                contentDescription = "Arena session",
                                tint = Color(0xFF38BDF8),
                                containerSize = 28.dp,
                                iconSize = 15.dp,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                        val statusDotColor = when {
                            s.id in sendingSessions || s.id in offlineQueuedSessions -> Color(0xFFEF4444)
                            s.id in pendingActionSessions -> Color(0xFFA855F7)
                            s.id in unreadReplySessions -> Color(0xFF3B82F6)
                            else -> null
                        }
                        val isOfflineQueued = s.id in offlineQueuedSessions
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (statusDotColor != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(statusDotColor),
                                    )
                                }
                                if (s.pinned) {
                                    Icon(Icons.Rounded.PushPin, contentDescription = "Pinned", tint = CelLavender, modifier = Modifier.size(13.dp))
                                }
                                Text(
                                    text = s.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CelTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = buildString {
                                    if (isOfflineQueued) append("Offline, sending later · ")
                                    append("${s.messageCount} msgs · ${s.modelName.removePrefix("models/").ifBlank { "default" }}")
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = if (isOfflineQueued) CelAmber else CelTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
                                if (hasVaultPin) {
                                    onToggleLock(s)
                                } else {
                                    pendingSessionToLock = s
                                    vaultCreatePinMode = true
                                    showVaultDialog = true
                                }
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = "Lock chat in Vault", tint = CelTextMuted, modifier = Modifier.size(15.dp))
                        }
                        IconButton(onClick = { onTogglePin(s) }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                Icons.Rounded.PushPin,
                                contentDescription = "Pin",
                                tint = if (s.pinned) visuals.primary else CelTextMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        IconButton(onClick = { onToggleArchive(s) }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                if (s.archived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                contentDescription = if (s.archived) "Unarchive" else "Archive",
                                tint = CelTextMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        IconButton(onClick = { onDelete(s.id) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = CelTextMuted, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = Color(0xFF130B24),
            title = {
                Text("Rename chat", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
            },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it.take(120) },
                    label = { Text("Chat name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("rename_chat_field"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newTitle = renameDraft.trim()
                        if (newTitle.isNotEmpty()) {
                            onRename(target, newTitle)
                        }
                        renameTarget = null
                    },
                ) {
                    Text("Save", color = CelLavender, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = CelTextSecondary)
                }
            },
        )
    }

    if (showVaultDialog) {
        LockedChatsVaultDialog(
            lockedSessions = lockedSessions,
            hasVaultPin = hasVaultPin,
            startInCreatePinMode = vaultCreatePinMode,
            onVerifyPin = onVerifyVaultPin,
            onSetPin = { digits ->
                onSetVaultPin(digits)
                pendingSessionToLock?.let { toLock ->
                    onToggleLock(toLock)
                    pendingSessionToLock = null
                }
            },
            onOpenSession = { s ->
                showVaultDialog = false
                onDismiss()
                if (s.isArena) onOpenArenaSession(s.id) else onSelect(s.id)
            },
            onUnlockSession = onToggleLock,
            onDeleteSession = onDelete,
            onWipeLockedChats = {
                onWipeLockedChats()
                showVaultDialog = false
            },
            onDismiss = {
                showVaultDialog = false
                pendingSessionToLock = null
            },
        )
    }
}

/**
 * Locked Chats Vault with floating circular translucent number keypad:
 * - Zero PIN length leak (no fixed dots or length hints!)
 * - Auto-unlocks the instant entered digits match the stored hash (no Enter key!)
 * - Supports any custom PIN length chosen by the user
 * - Forgot PIN permanently wipes all locked chats & resets the PIN upon confirmation
 */
@Composable
private fun LockedChatsVaultDialog(
    lockedSessions: List<SessionEntity>,
    hasVaultPin: Boolean,
    startInCreatePinMode: Boolean,
    onVerifyPin: (String) -> Boolean,
    onSetPin: (String) -> Unit,
    onOpenSession: (SessionEntity) -> Unit,
    onUnlockSession: (SessionEntity) -> Unit,
    onDeleteSession: (String) -> Unit,
    onWipeLockedChats: () -> Unit,
    onDismiss: () -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    var isUnlocked by remember { mutableStateOf(false) }
    var isCreatingPin by remember(startInCreatePinMode, hasVaultPin) {
        mutableStateOf(startInCreatePinMode || !hasVaultPin)
    }
    var enteredDigits by remember { mutableStateOf("") }
    var showForgotConfirm by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xEE0B0714))
                .border(1.dp, visuals.activeBorder, RoundedCornerShape(26.dp))
                .padding(20.dp),
        ) {
            if (isUnlocked && !isCreatingPin) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.LockOpen, contentDescription = null, tint = CelEmeraldThought)
                            Text("Locked Chats Vault", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close Vault", tint = CelTextMuted)
                        }
                    }

                    if (lockedSessions.isEmpty()) {
                        Text(
                            text = "No locked chats yet. Tap the lock icon on any chat in Sessions to move it privately into your Vault.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CelTextSecondary,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(lockedSessions, key = { it.id }) { s ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(visuals.glassSurface)
                                        .border(1.dp, visuals.subtleBorder, RoundedCornerShape(14.dp))
                                        .clickable { onOpenSession(s) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = s.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = CelTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${s.messageCount} msgs · Private",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = CelTextMuted,
                                        )
                                    }
                                    IconButton(onClick = { onUnlockSession(s) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.LockOpen, contentDescription = "Unlock chat", tint = CelEmeraldThought, modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(onClick = { onDeleteSession(s.id) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete chat", tint = CelDangerRed, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OutlinedButton(onClick = {
                            enteredDigits = ""
                            isCreatingPin = true
                        }) {
                            Text("Change PIN", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                        ) {
                            Text("Lock & Close", maxLines = 1, softWrap = false)
                        }
                    }
                }
            } else {
                // Floating Number Keypad (Create PIN or Instant Auto-Unlock)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = visuals.primary)
                            Text(
                                text = if (isCreatingPin) "Set Vault PIN" else "Enter Vault PIN",
                                style = MaterialTheme.typography.titleMedium,
                                color = CelTextPrimary,
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = CelTextMuted)
                        }
                    }

                    Text(
                        text = if (isCreatingPin) {
                            "Choose any PIN length you like. Your vault unlocks automatically without revealing length."
                        } else {
                            "Unlocks automatically once matched."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = CelTextSecondary,
                    )

                    // Dynamic entered dots ONLY - zero fixed slots, zero length hint!
                    Row(
                        modifier = Modifier.height(26.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (enteredDigits.isEmpty()) {
                            Text(
                                text = "· · ·",
                                style = MaterialTheme.typography.titleMedium,
                                color = CelTextMuted.copy(alpha = 0.45f),
                            )
                        } else {
                            val visibleCount = enteredDigits.length.coerceAtMost(14)
                            repeat(visibleCount) {
                                Box(
                                    modifier = Modifier
                                        .size(11.dp)
                                        .clip(CircleShape)
                                        .background(visuals.primary),
                                )
                            }
                        }
                    }

                    val appendDigit: (String) -> Unit = { d ->
                        if (enteredDigits.length < 24) {
                            val next = enteredDigits + d
                            enteredDigits = next
                            if (!isCreatingPin && onVerifyPin(next)) {
                                enteredDigits = ""
                                isUnlocked = true
                            }
                        }
                    }

                    val keypadRows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        keypadRows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                row.forEach { digit ->
                                    VaultFloatingKey(label = digit, onClick = { appendDigit(digit) })
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(modifier = Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                                if (!isCreatingPin) {
                                    TextButton(
                                        onClick = { enteredDigits = "" },
                                        enabled = enteredDigits.isNotEmpty(),
                                    ) {
                                        Text("CLR", style = MaterialTheme.typography.labelSmall, color = CelTextMuted)
                                    }
                                }
                            }
                            VaultFloatingKey(label = "0", onClick = { appendDigit("0") })
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x22FFFFFF))
                                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
                                    .clickable {
                                        if (enteredDigits.isNotEmpty()) {
                                            enteredDigits = enteredDigits.dropLast(1)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Backspace,
                                    contentDescription = "Backspace",
                                    tint = CelTextPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }

                    if (isCreatingPin) {
                        Button(
                            onClick = {
                                if (enteredDigits.isNotEmpty()) {
                                    onSetPin(enteredDigits)
                                    enteredDigits = ""
                                    isCreatingPin = false
                                    isUnlocked = true
                                }
                            },
                            enabled = enteredDigits.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Save PIN (${enteredDigits.length} digits)", maxLines = 1, softWrap = false)
                        }
                    } else {
                        TextButton(onClick = { showForgotConfirm = true }) {
                            Text("Forgot PIN?", color = CelDangerRed, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }

    if (showForgotConfirm) {
        AlertDialog(
            onDismissRequest = { showForgotConfirm = false },
            containerColor = Color(0xFF140D26),
            title = { Text("Erase All Locked Chats?", color = CelDangerRed) },
            text = {
                Text(
                    text = "Resetting your Vault PIN will permanently delete ALL locked chats (${lockedSessions.size}) so nobody can bypass your privacy lock. Continue?",
                    style = MaterialTheme.typography.bodySmall,
                    color = CelTextSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showForgotConfirm = false
                        onWipeLockedChats()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CelDangerRed),
                ) {
                    Text("Erase & Reset PIN", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgotConfirm = false }) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            },
        )
    }
}

@Composable
private fun VaultFloatingKey(
    label: String,
    onClick: () -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(Color(0x28FFFFFF))
            .border(1.dp, visuals.activeBorder.copy(alpha = 0.55f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.SemiBold,
                fontSize = 22.sp,
            ),
            color = CelTextPrimary,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonaPickerSheet(
    activePersonaId: String,
    customPersonas: List<CustomPersonaEntity>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    val itemsToDisplay = remember(customPersonas) {
        if (customPersonas.isNotEmpty()) {
            customPersonas
        } else {
            BuiltInPersonas.ALL.map { p ->
                CustomPersonaEntity(
                    id = p.id,
                    name = p.name,
                    iconKey = p.iconKey,
                    tagline = p.tagline,
                    systemPrompt = p.systemPrompt,
                    accentHex = p.accentHex,
                )
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF130B24)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Switch Persona", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(itemsToDisplay, key = { it.id }) { p ->
                    val sel = p.id == activePersonaId
                    val accent = runCatching { Color(android.graphics.Color.parseColor(p.accentHex)) }.getOrDefault(visuals.primary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) visuals.primary.copy(alpha = 0.22f) else visuals.glassSurface)
                            .border(1.dp, if (sel) visuals.activeBorder else visuals.subtleBorder, RoundedCornerShape(14.dp))
                            .clickable { onSelect(p.id); onDismiss() }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        VectorBadgeIcon(
                            iconKey = p.iconKey.ifBlank { "sparkle" },
                            contentDescription = p.name,
                            tint = accent,
                            containerSize = 34.dp,
                            iconSize = 18.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall, color = CelTextPrimary)
                            Text(
                                text = p.tagline.ifBlank { p.systemPrompt.take(64) },
                                style = MaterialTheme.typography.labelSmall,
                                color = CelTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (sel) Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = visuals.primary)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/**
 * Context & Offline GGUF Modify Menu:
 * Lets the user trim system prompt injections (Persona, Memories, Illume, Agent, Mood, History turns)
 * to save tokens on tiny models, and tune every llama.cpp .gguf parameter (ctx, max tokens, temp,
 * top-p, top-k, repeat penalty, threads, mmap, flash attention, GPU layers).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextModifySheet(
    config: ContextModifyConfig,
    isOfflineProvider: Boolean,
    onSave: (ContextModifyConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    var draft by remember(config) { mutableStateOf(config) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF130B24)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = visuals.primary)
                    Column {
                        Text("Modify Context & Engine", style = MaterialTheme.typography.titleMedium, color = CelTextPrimary)
                        Text(
                            text = if (isOfflineProvider) "Trim system prompts & tune offline .gguf knobs" else "Control what context is sent to your AI",
                            style = MaterialTheme.typography.labelSmall,
                            color = CelTextMuted,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { draft = ContextModifyConfig() },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Reset", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                }
            }

            ContextSwitchRow("Include Active Persona Prompt", draft.includePersona) {
                draft = draft.copy(includePersona = it)
            }
            ContextSwitchRow("Include Persistent Memories", draft.includeMemories) {
                draft = draft.copy(includeMemories = it)
            }
            ContextSwitchRow("Include Illume Auto-Art Instructions", draft.includeIllumeInstructions) {
                draft = draft.copy(includeIllumeInstructions = it)
            }
            ContextSwitchRow("Include Agent / Shizuku Instructions", draft.includeAgentInstructions) {
                draft = draft.copy(includeAgentInstructions = it)
            }
            ContextSwitchRow("Include Inline Mood Tag Instructions", draft.includeMoodInstructions) {
                draft = draft.copy(includeMoodInstructions = it)
            }

            Text(
                text = if (draft.historyLimit >= 200) "History Messages Sent: Full History (up to 400)" else "History Messages Sent: ${draft.historyLimit}",
                style = MaterialTheme.typography.labelSmall,
                color = CelLavender,
            )
            Slider(
                value = draft.historyLimit.coerceIn(4, 200).toFloat(),
                onValueChange = { draft = draft.copy(historyLimit = it.toInt()) },
                valueRange = 4f..200f,
            )

            HorizontalDivider(color = visuals.subtleBorder)
            Text("Offline GGUF Engine Parameters (llama.cpp)", style = MaterialTheme.typography.titleSmall, color = visuals.primary)

            Text("Context Length (n_ctx): ${draft.ggufContextLength}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufContextLength.toFloat(),
                onValueChange = { draft = draft.copy(ggufContextLength = (it.toInt() / 256) * 256) },
                valueRange = 512f..32768f,
            )

            Text("Max Output Tokens: ${draft.ggufMaxTokens}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufMaxTokens.toFloat(),
                onValueChange = { draft = draft.copy(ggufMaxTokens = (it.toInt() / 64) * 64) },
                valueRange = 128f..16384f,
            )

            Text("Temperature: ${String.format(Locale.US, "%.2f", draft.ggufTemperature)}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufTemperature,
                onValueChange = { draft = draft.copy(ggufTemperature = it) },
                valueRange = 0.0f..1.8f,
            )

            Text("Top-P: ${String.format(Locale.US, "%.2f", draft.ggufTopP)}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufTopP,
                onValueChange = { draft = draft.copy(ggufTopP = it) },
                valueRange = 0.10f..1.0f,
            )

            Text("Top-K: ${draft.ggufTopK}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufTopK.toFloat(),
                onValueChange = { draft = draft.copy(ggufTopK = it.toInt()) },
                valueRange = 1f..128f,
            )

            Text("Repeat Penalty: ${String.format(Locale.US, "%.2f", draft.ggufRepeatPenalty)}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufRepeatPenalty,
                onValueChange = { draft = draft.copy(ggufRepeatPenalty = it) },
                valueRange = 1.0f..1.45f,
            )

            Text("CPU Threads: ${draft.ggufThreads}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufThreads.toFloat(),
                onValueChange = { draft = draft.copy(ggufThreads = it.toInt()) },
                valueRange = 1f..16f,
            )

            Text("GPU Offload Layers: ${draft.ggufGpuLayers}", style = MaterialTheme.typography.labelSmall, color = CelTextSecondary)
            Slider(
                value = draft.ggufGpuLayers.toFloat(),
                onValueChange = { draft = draft.copy(ggufGpuLayers = it.toInt()) },
                valueRange = 0f..99f,
            )

            ContextSwitchRow("Use Memory Mapping (mmap · Saves RAM)", draft.ggufUseMmap) {
                draft = draft.copy(ggufUseMmap = it)
            }
            ContextSwitchRow("Flash Attention (Lower KV-Cache RAM)", draft.ggufFlashAttention) {
                draft = draft.copy(ggufFlashAttention = it)
            }

            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    onSave(draft)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = visuals.primary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Apply Context & Engine Settings", maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ContextSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = CelTextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
