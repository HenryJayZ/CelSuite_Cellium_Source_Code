package CelSuite.HenryJayz.Cellium.ui.chat

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import CelSuite.HenryJayz.Cellium.ui.components.copyTextToClipboard
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextMuted
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import java.io.ByteArrayInputStream
import java.io.File

// ---------------------------------------------------------------------------
// Streamed <live_visual type="svg|html">…</live_visual> support
// ---------------------------------------------------------------------------

sealed interface LiveMessageChunk {
    data class Text(val text: String) : LiveMessageChunk
    data class Visual(
        val type: String,
        val content: String,
        val complete: Boolean,
        val key: String,
    ) : LiveMessageChunk
}

private val LIVE_VISUAL_OPEN = Regex(
    """<live_visual\s+type\s*=\s*["']?(svg|html)["']?\s*>""",
    RegexOption.IGNORE_CASE,
)
private const val LIVE_VISUAL_CLOSE = "</live_visual>"

/**
 * Splits a message into normal markdown chunks and live visual blocks. While the
 * model is still streaming, an unclosed <live_visual> tag becomes a live block
 * whose `complete` flag is false so the preview keeps updating progressively.
 */
fun splitLiveVisuals(raw: String): List<LiveMessageChunk> {
    if (!raw.contains("<live_visual", ignoreCase = true)) {
        return listOf(LiveMessageChunk.Text(raw))
    }
    val out = mutableListOf<LiveMessageChunk>()
    var cursor = 0
    var index = 0
    while (cursor < raw.length) {
        val match = LIVE_VISUAL_OPEN.find(raw, cursor) ?: break
        if (match.range.first > cursor) {
            out.add(LiveMessageChunk.Text(raw.substring(cursor, match.range.first)))
        }
        val type = match.groupValues[1].lowercase()
        val bodyStart = match.range.last + 1
        val closeAt = raw.indexOf(LIVE_VISUAL_CLOSE, bodyStart, ignoreCase = true)
        if (closeAt >= 0) {
            out.add(
                LiveMessageChunk.Visual(
                    type = type,
                    content = raw.substring(bodyStart, closeAt).trim('\n', '\r'),
                    complete = true,
                    key = "lv-$index-${match.range.first}",
                )
            )
            cursor = closeAt + LIVE_VISUAL_CLOSE.length
            index++
        } else {
            out.add(
                LiveMessageChunk.Visual(
                    type = type,
                    content = raw.substring(bodyStart).trim('\n', '\r'),
                    complete = false,
                    key = "lv-live-$index-${match.range.first}",
                )
            )
            cursor = raw.length
            index++
        }
    }
    if (cursor < raw.length) {
        val tail = raw.substring(cursor)
        if (tail.isNotEmpty()) out.add(LiveMessageChunk.Text(tail))
    }
    return out.filterNot { it is LiveMessageChunk.Text && it.text.isBlank() }
}

private fun liveVisualHtml(type: String, content: String): String {
    val safeContent = content.ifBlank {
        if (type == "svg") {
            """<svg xmlns="http://www.w3.org/2000/svg" width="320" height="180" viewBox="0 0 320 180"><rect width="320" height="180" fill="#0b0714"/><text x="160" y="96" fill="#C9A7FF" font-family="monospace" font-size="13" text-anchor="middle">Drawing SVG…</text></svg>"""
        } else {
            "<div class='hint'>Building preview…</div>"
        }
    }
    if (type == "svg") {
        val svg = if (safeContent.trimStart().startsWith("<svg", ignoreCase = true)) {
            safeContent
        } else {
            "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 400 240\">$safeContent</svg>"
        }
        return """
            <!doctype html><html><head><meta charset="utf-8"/>
            <meta name="viewport" content="width=device-width,initial-scale=1"/>
            <style>
              html,body{margin:0;padding:10px;background:#080611;height:100%;box-sizing:border-box;
                display:flex;align-items:center;justify-content:center;overflow:hidden;}
              svg{max-width:100%;max-height:100%;height:auto;width:auto;display:block;}
            </style></head><body>$svg</body></html>
        """.trimIndent()
    }
    val hasHtmlTag = safeContent.contains("<html", ignoreCase = true)
    if (hasHtmlTag) return safeContent
    return """
        <!doctype html><html><head><meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width,initial-scale=1"/>
        <style>
          :root{color-scheme:dark}
          html,body{margin:0;padding:12px;background:#080611;color:#F4ECFF;
            font-family:system-ui,-apple-system,sans-serif;font-size:13px;line-height:1.4;}
          .hint{color:#9B8AB8;font-family:monospace;font-size:12px}
          button{background:#7C3AED;color:white;border:0;border-radius:8px;padding:7px 12px;font-weight:600}
          input,select{background:#161029;color:#F4ECFF;border:1px solid #3B1D6E;border-radius:8px;padding:6px 8px}
        </style></head><body>$safeContent</body></html>
    """.trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SandboxedWebView(
    html: String,
    modifier: Modifier = Modifier,
    tagKey: String = "live",
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.rgb(8, 6, 17))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.setSupportZoom(true)
                // Sandbox: never let generated HTML/SVG touch the network.
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?,
                    ): WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        if (scheme == "http" || scheme == "https") {
                            return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                ByteArrayInputStream(ByteArray(0)),
                            )
                        }
                        return null
                    }
                }
                tag = tagKey
                loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
        update = { webView ->
            val nextTag = "$tagKey:${html.hashCode()}"
            if (webView.tag != nextTag) {
                webView.tag = nextTag
                webView.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
    )
}

private fun exportRawCanvas(context: Context, type: String, content: String): String {
    return runCatching {
        val ext = if (type == "svg") "svg" else "html"
        val mime = if (type == "svg") "image/svg+xml" else "text/html"
        val fileName = "Cellium_Canvas_${System.currentTimeMillis()}.$ext"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Cellium")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create Downloads entry")
            resolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: error("Could not open Downloads stream")
            "Exported to Downloads/Cellium/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Cellium",
            ).apply { mkdirs() }
            File(dir, fileName).writeText(content)
            "Exported to Downloads/Cellium/$fileName"
        }
    }.getOrElse { "Export failed: ${it.message ?: "unknown"}" }
}

@Composable
fun LiveVisualCard(
    type: String,
    content: String,
    complete: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val visuals = LocalCelliumVisuals.current
    var fullscreen by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val html = remember(type, content) { liveVisualHtml(type, content) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF080611))
            .border(1.dp, visuals.activeBorder, RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF100B1E))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Rounded.Apps,
                contentDescription = null,
                tint = visuals.primary,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = if (type == "svg") "Live SVG" else "Live HTML",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = CelLavender,
                modifier = Modifier.weight(1f),
            )
            if (!complete) {
                Text(
                    text = "drawing…",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = CelTextMuted,
                )
            }
            IconButton(
                onClick = {
                    copyTextToClipboard(context, content)
                    notice = "Raw source copied"
                },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy raw", tint = CelLavender, modifier = Modifier.size(16.dp))
            }
            IconButton(
                onClick = { notice = exportRawCanvas(context, type, content) },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = "Export raw", tint = CelLavender, modifier = Modifier.size(16.dp))
            }
            IconButton(
                onClick = { fullscreen = true },
                modifier = Modifier
                    .size(30.dp)
                    .testTag("live_visual_fullscreen"),
            ) {
                Icon(Icons.Rounded.Fullscreen, contentDescription = "Canvas full screen", tint = visuals.primary, modifier = Modifier.size(17.dp))
            }
        }
        SandboxedWebView(
            html = html,
            tagKey = "inline-${type}",
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
        )
        if (notice.isNotBlank()) {
            Text(
                text = notice,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                color = CelTextSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }

    if (fullscreen) {
        LiveVisualCanvasDialog(
            type = type,
            content = content,
            onDismiss = { fullscreen = false },
        )
    }
}

@Composable
fun LiveVisualCanvasDialog(
    type: String,
    content: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val visuals = LocalCelliumVisuals.current
    val html = remember(type, content) { liveVisualHtml(type, content) }
    var notice by remember { mutableStateOf("") }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF05040B)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF100B1E))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (type == "svg") "Canvas · SVG" else "Canvas · HTML",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                    color = CelTextPrimary,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        copyTextToClipboard(context, content)
                        notice = "Raw copied"
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text("Copy raw", style = MaterialTheme.typography.labelSmall, color = CelLavender)
                }
                OutlinedButton(
                    onClick = { notice = exportRawCanvas(context, type, content) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Text("Export", style = MaterialTheme.typography.labelSmall, color = CelLavender)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close canvas", tint = CelTextPrimary)
                }
            }
            if (notice.isNotBlank()) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = visuals.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            SandboxedWebView(
                html = html,
                tagKey = "canvas-$type",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Rich link previews + Google Play / app / settings / quick-launch blocks
// ---------------------------------------------------------------------------

fun openExternalUrl(context: Context, rawUrl: String) {
    val target = when {
        rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true) -> rawUrl
        rawUrl.startsWith("www.", true) -> "https://$rawUrl"
        else -> rawUrl
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}

private fun playPackageFromUrl(url: String): String? {
    val idIndex = url.indexOf("id=")
    if (idIndex >= 0) {
        return url.substring(idIndex + 3).substringBefore('&').substringBefore('#').takeIf { it.isNotBlank() }
    }
    return null
}

@Composable
fun LinkPreviewCard(
    url: String,
    label: String = "",
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val visuals = LocalCelliumVisuals.current
    val normalized = when {
        url.startsWith("www.", true) -> "https://$url"
        else -> url
    }
    val isMarket = normalized.startsWith("market://", true) || normalized.startsWith("intent:", true)
    val isPlayStore = normalized.contains("play.google.com/store/apps", true) ||
        normalized.startsWith("market://details", true)
    val playPackage = if (isPlayStore) {
        playPackageFromUrl(normalized) ?: playPackageFromUrl(url)
    } else null
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(visuals.primary.copy(alpha = 0.08f))
            .border(1.dp, visuals.subtleBorder, RoundedCornerShape(13.dp))
            .clickable {
                if (isMarket) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }.onFailure {
                        val fallback = if (playPackage != null) {
                            "https://play.google.com/store/apps/details?id=$playPackage"
                        } else url
                        openExternalUrl(context, fallback)
                    }
                } else {
                    openExternalUrl(context, normalized)
                }
            }
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                imageVector = if (isPlayStore) Icons.Rounded.Apps else Icons.Rounded.Language,
                contentDescription = null,
                tint = visuals.primary,
                modifier = Modifier.size(18.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = label.ifBlank {
                        if (isPlayStore) {
                            playPackage?.let { "$it · Google Play" } ?: "Google Play link"
                        } else {
                            runCatching { Uri.parse(normalized).host }.getOrNull()?.removePrefix("www.") ?: normalized
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = CelTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                SelectionContainer {
                    Text(
                        text = normalized,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontSize = 10.sp),
                        color = CelTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = {
                    copyTextToClipboard(context, normalized)
                    copied = true
                },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = "Copy raw link",
                    tint = if (copied) visuals.secondary else CelLavender,
                    modifier = Modifier.size(15.dp),
                )
            }
            Icon(
                Icons.Rounded.OpenInNew,
                contentDescription = "Open link",
                tint = visuals.primary,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
fun RichActionBlock(
    language: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val visuals = LocalCelliumVisuals.current
    val clean = body.trim()
    when (language.lowercase()) {
        "play", "app" -> {
            val packageName = Regex("""id=([A-Za-z0-9_.]+)""").find(clean)?.groupValues?.getOrNull(1)
                ?: clean.lines().firstOrNull()?.trim()?.takeIf { it.matches(Regex("""[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+""")) }
                ?: ""
            val url = if (clean.startsWith("http") || clean.startsWith("market://")) {
                clean
            } else {
                "https://play.google.com/store/apps/details?id=$packageName"
            }
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(visuals.primary.copy(alpha = 0.10f))
                    .border(1.dp, visuals.activeBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Apps, contentDescription = null, tint = visuals.primary, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = packageName.ifBlank { "Android app" },
                            style = MaterialTheme.typography.labelMedium,
                            color = CelTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Google Play / app card",
                            style = MaterialTheme.typography.labelSmall,
                            color = CelTextMuted,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.packageManager.getLaunchIntentForPackage(packageName)?.let {
                                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(it)
                                } ?: openExternalUrl(context, url)
                            }.onFailure { openExternalUrl(context, url) }
                        },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text("Open", style = MaterialTheme.typography.labelSmall, color = CelLavender)
                    }
                }
                LinkPreviewCard(url = url, label = packageName)
            }
        }
        "settings" -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(visuals.primary.copy(alpha = 0.08f))
                    .border(1.dp, visuals.subtleBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = visuals.primary, modifier = Modifier.size(18.dp))
                    Text("Device settings", style = MaterialTheme.typography.labelMedium, color = CelTextPrimary, modifier = Modifier.weight(1f))
                }
                clean.lines().filter { it.isNotBlank() }.forEach { line ->
                    val parts = line.split("=", limit = 2)
                    val label = if (parts.size == 2) parts[0].trim() else line.trim()
                    val action = if (parts.size == 2) parts[1].trim() else line.trim()
                    OutlinedButton(
                        onClick = {
                            val intent = when {
                                action.startsWith("android.settings.") -> Intent(action)
                                action.equals("wifi", true) -> Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                                action.equals("bluetooth", true) -> Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                                action.equals("display", true) -> Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)
                                action.equals("sound", true) -> Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)
                                action.equals("battery", true) -> Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS)
                                action.equals("apps", true) -> Intent(android.provider.Settings.ACTION_APPLICATION_SETTINGS)
                                action.equals("location", true) -> Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                action.startsWith("package:") -> Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${action.removePrefix("package:")}"),
                                )
                                else -> Intent(android.provider.Settings.ACTION_SETTINGS)
                            }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            runCatching { context.startActivity(intent) }
                                .onFailure { openExternalUrl(context, "https://www.google.com/search?q=${Uri.encode("$label Android settings")}") }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = CelLavender, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = CelLavender, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
        "quicklaunch", "quick_launch", "apps" -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(visuals.primary.copy(alpha = 0.08f))
                    .border(1.dp, visuals.subtleBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text("Quick launch apps", style = MaterialTheme.typography.labelMedium, color = CelTextPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    clean.lines().filter { it.isNotBlank() }.forEach { line ->
                        val parts = line.split("=", limit = 2)
                        val label = if (parts.size == 2) parts[0].trim() else line.trim()
                        val pkg = if (parts.size == 2) parts[1].trim() else line.trim()
                        OutlinedButton(
                            onClick = {
                                val launched = runCatching {
                                    context.packageManager.getLaunchIntentForPackage(pkg)?.let {
                                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(it)
                                        true
                                    } ?: false
                                }.getOrDefault(false)
                                if (!launched) openExternalUrl(context, "https://play.google.com/store/apps/details?id=$pkg")
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 11.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = CelLavender, maxLines = 1)
                        }
                    }
                }
            }
        }
        else -> {}
    }
}
