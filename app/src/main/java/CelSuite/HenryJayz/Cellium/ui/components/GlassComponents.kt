package CelSuite.HenryJayz.Cellium.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalScrollCaptureInProgress
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import CelSuite.HenryJayz.Cellium.R
import CelSuite.HenryJayz.Cellium.ui.chat.LinkPreviewCard
import CelSuite.HenryJayz.Cellium.ui.chat.RichActionBlock
import CelSuite.HenryJayz.Cellium.ui.theme.CelBorderSubtle
import CelSuite.HenryJayz.Cellium.ui.theme.CelEmeraldThought
import CelSuite.HenryJayz.Cellium.ui.theme.CelLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelPanelGlass
import CelSuite.HenryJayz.Cellium.ui.theme.CelSoftLavender
import CelSuite.HenryJayz.Cellium.ui.theme.CelTerminalBg
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextPrimary
import CelSuite.HenryJayz.Cellium.ui.theme.CelTextSecondary
import CelSuite.HenryJayz.Cellium.ui.theme.CelViolet
import CelSuite.HenryJayz.Cellium.ui.theme.JetBrainsMono
import CelSuite.HenryJayz.Cellium.ui.theme.LocalCelliumVisuals
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin
import kotlin.random.Random

private data class AmbientMote(
    val xFrac: Float,
    val yFrac: Float,
    val radius: Float,
    val speed: Float,
    val phase: Float,
    val magenta: Boolean,
)

/**
 * Cellium signature backdrop: authentic cel_wallpaper.webp + configurable obsidian dim scrim +
 * neon-violet top aurora + optional gentle floating ambient particles.
 */
@Composable
fun CelliumBackground(
    dimAlpha: Float? = null,
    particlesEnabled: Boolean? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    if (visuals.isNormalTheme) {
        // Flat, modern Gemini/Claude surface with zero particles or wallpaper overhead (battery optimal!)
        Box(modifier = modifier.fillMaxSize().background(visuals.voidBg)) {
            content()
        }
        return
    }
    val effectiveDim = dimAlpha ?: visuals.wallpaperDim
    val effectiveParticles = particlesEnabled ?: visuals.particlesEnabled
    val densityCount = visuals.particleDensity.coerceIn(0, 60)
    val context = LocalContext.current

    val wallpaperRequest = remember(visuals.customWallpaperUri) {
        val data: Any = if (visuals.customWallpaperUri.isNotBlank()) {
            visuals.customWallpaperUri
        } else {
            R.drawable.cel_wallpaper
        }
        coil.request.ImageRequest.Builder(context)
            .data(data)
            .size(720, 1280)
            .allowHardware(true)
            .build()
    }

    val neutralScrim = Color(0xFF06060A)
    val scrimBrush = remember(effectiveDim) {
        Brush.verticalGradient(
            colors = listOf(
                neutralScrim.copy(alpha = (effectiveDim + 0.14f).coerceIn(0.18f, 0.92f)),
                neutralScrim.copy(alpha = effectiveDim.coerceIn(0.10f, 0.86f)),
                neutralScrim.copy(alpha = (effectiveDim + 0.20f).coerceIn(0.24f, 0.94f)),
            )
        )
    }

    Box(modifier = modifier.fillMaxSize().background(neutralScrim)) {
        AsyncImage(
            model = wallpaperRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush)
        )
        val scrollCaptureActive = LocalScrollCaptureInProgress.current
        if (effectiveParticles && densityCount > 0 && !scrollCaptureActive) {
            AmbientParticlesOverlay(
                densityCount = densityCount,
                highFpsMode = visuals.highFpsMode,
                primary = visuals.primary,
                secondary = visuals.secondary,
            )
        }
        content()
    }
}

/**
 * Isolated ambient particle layer so frame ticks ONLY invalidate this lightweight Canvas draw phase
 * and NEVER trigger recomposition of CelliumBackground or any foreground UI screens.
 */
@Composable
private fun AmbientParticlesOverlay(
    densityCount: Int,
    highFpsMode: Boolean,
    primary: Color,
    secondary: Color,
) {
    val motes = remember(densityCount) {
        val rng = Random(422026)
        List(densityCount) {
            AmbientMote(
                xFrac = rng.nextFloat(),
                yFrac = rng.nextFloat(),
                radius = 2.0f + rng.nextFloat() * 4.2f,
                speed = 0.012f + rng.nextFloat() * 0.025f,
                phase = rng.nextFloat() * 6.28f,
                magenta = rng.nextBoolean(),
            )
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> isResumed = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val tickState = remember { mutableLongStateOf(0L) }
    val frameStepMs = if (highFpsMode) 42L else 66L
    LaunchedEffect(frameStepMs, isResumed) {
        if (!isResumed) return@LaunchedEffect
        while (true) {
            delay(frameStepMs)
            withFrameMillis { now ->
                tickState.longValue = now
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val t = tickState.longValue * 0.001f
                for (m in motes) {
                    val y = ((m.yFrac - t * m.speed) % 1f + 1f) % 1f
                    val x = m.xFrac + sin(t * 0.7f + m.phase) * 0.025f
                    val alpha = (0.16f + 0.22f * (0.5f + 0.5f * sin(t * 1.4f + m.phase))).coerceIn(0.06f, 0.45f)
                    val color = if (m.magenta) secondary else primary
                    drawCircle(
                        color = color.copy(alpha = alpha),
                        radius = m.radius * density,
                        center = Offset(x * size.width, y * size.height),
                    )
                }
            },
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    highlighted: Boolean = false,
    backgroundColor: Color? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    val bg = backgroundColor ?: visuals.glassSurface
    if (visuals.isNormalTheme) {
        Column(
            modifier = modifier
                .clip(shape)
                .background(bg)
                .border(
                    width = 1.dp,
                    color = if (highlighted) visuals.primary.copy(alpha = 0.55f) else visuals.dividerColor,
                    shape = shape,
                )
                .padding(contentPadding),
            content = content,
        )
        return
    }
    val borderBrush = remember(highlighted, visuals.activeBorder, visuals.secondary, visuals.subtleBorder) {
        if (highlighted) {
            Brush.linearGradient(listOf(visuals.activeBorder, visuals.secondary.copy(alpha = 0.75f)))
        } else {
            Brush.linearGradient(listOf(visuals.activeBorder.copy(alpha = 0.55f), visuals.subtleBorder))
        }
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(width = if (highlighted) 1.3.dp else 1.dp, brush = borderBrush, shape = shape)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Velocity-modulated rotating glowing border for thinking pills, active status chips, and
 * jump-to-bottom buttons (#12, #16, #22). Automatically pauses when lifecycle pauses.
 */
@Composable
fun VelocityGlowBox(
    active: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(999.dp),
    glowColor: Color = Color(0xFFA855F7),
    highlightColor: Color = Color(0xFFE9D5FF),
    backgroundColor: Color = Color(0xE0140E26),
    borderWidth: Dp = 1.6.dp,
    content: @Composable () -> Unit,
) {
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> isResumed = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val phaseState = remember { mutableLongStateOf(0L) }
    LaunchedEffect(active, isResumed) {
        if (!active || !isResumed) return@LaunchedEffect
        while (true) {
            delay(28L)
            withFrameMillis { now -> phaseState.longValue = now }
        }
    }

    val tSec = phaseState.longValue * 0.001f
    val velocitySweep = if (active) {
        // Velocity-accelerated orbital gradient sweep
        val angle = (tSec * 2.8f + sin(tSec * 2.4f) * 0.65f)
        val cx = 0.5f + 0.5f * kotlin.math.cos(angle)
        val cy = 0.5f + 0.5f * sin(angle)
        Brush.linearGradient(
            colors = listOf(
                glowColor.copy(alpha = 0.22f),
                glowColor.copy(alpha = 0.85f),
                highlightColor,
                glowColor.copy(alpha = 0.40f),
            ),
            start = Offset(cx * 320f, cy * 120f),
            end = Offset((1f - cx) * 320f, (1f - cy) * 120f),
        )
    } else {
        Brush.linearGradient(listOf(glowColor.copy(alpha = 0.35f), glowColor.copy(alpha = 0.20f)))
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor)
            .border(width = borderWidth, brush = velocitySweep, shape = shape),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
fun GlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val visuals = LocalCelliumVisuals.current
    val shape = RoundedCornerShape(999.dp)
    val bgColor = when {
        selected -> visuals.primary.copy(alpha = if (visuals.isLightTheme) 0.16f else 0.28f)
        visuals.isNormalTheme -> visuals.cardBg
        else -> CelPanelGlass
    }
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = shape,
        color = bgColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) visuals.activeBorder else visuals.subtleBorder,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
fun ThoughtAccordion(
    thought: String,
    modifier: Modifier = Modifier,
) {
    if (thought.isBlank()) return
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CelTerminalBg.copy(alpha = 0.85f))
            .border(1.dp, CelEmeraldThought.copy(alpha = 0.30f), RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = "Reasoning trace",
                    tint = CelEmeraldThought,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (expanded) "Hide Thought Process" else "View Thought Process",
                    style = MaterialTheme.typography.labelMedium,
                    color = CelEmeraldThought,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse thought" else "Expand thought",
                tint = CelEmeraldThought,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Text(
                text = thought,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = JetBrainsMono,
                    lineHeight = 18.sp,
                ),
                color = CelEmeraldThought.copy(alpha = 0.90f),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            )
        }
    }
}

private sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Code(val language: String, val code: String) : MdBlock
    data class Link(val url: String, val label: String) : MdBlock
}

private fun parseStandaloneLink(rawLine: String): MdBlock.Link? {
    val line = rawLine.trim()
    if (line.isEmpty() || line.contains(' ')) return null
    val md = Regex("""^\[([^\]]+)\]\(([^)]+)\)$""").matchEntire(line)
    if (md != null) {
        val label = md.groupValues[1].trim()
        val url = md.groupValues[2].trim()
        if (url.startsWith("http://", true) || url.startsWith("https://", true) ||
            url.startsWith("www.", true) || url.startsWith("market://", true)
        ) return MdBlock.Link(url, label)
    }
    if (line.startsWith("http://", true) || line.startsWith("https://", true) ||
        line.startsWith("www.", true) || line.startsWith("market://", true)
    ) return MdBlock.Link(line, "")
    return null
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val lines = raw.replace("\r\n", "\n").split('\n')
    var i = 0
    val para = StringBuilder()

    fun flushPara() {
        val text = para.toString().trim()
        if (text.isNotEmpty()) blocks.add(MdBlock.Paragraph(text))
        para.clear()
    }

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            flushPara()
            val lang = trimmed.removePrefix("```").trim()
            val codeSb = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                if (codeSb.isNotEmpty()) codeSb.append('\n')
                codeSb.append(lines[i])
                i++
            }
            blocks.add(MdBlock.Code(lang.ifEmpty { "code" }, codeSb.toString()))
            i++
            continue
        }
        parseStandaloneLink(trimmed)?.let { link ->
            flushPara()
            blocks.add(link)
            i++
            continue
        }
        when {
            trimmed.startsWith("### ") -> {
                flushPara()
                blocks.add(MdBlock.Heading(3, trimmed.removePrefix("### ").trim()))
            }
            trimmed.startsWith("## ") -> {
                flushPara()
                blocks.add(MdBlock.Heading(2, trimmed.removePrefix("## ").trim()))
            }
            trimmed.startsWith("# ") -> {
                flushPara()
                blocks.add(MdBlock.Heading(1, trimmed.removePrefix("# ").trim()))
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                flushPara()
                blocks.add(MdBlock.Bullet(trimmed.drop(2).trim()))
            }
            trimmed.isEmpty() -> flushPara()
            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(line)
            }
        }
        i++
    }
    flushPara()
    return blocks
}

private val LINK_COLOR = Color(0xFF7DD3FC)
private val LINK_PRESSED_BG = Color(0x337DD3FC)
private val LINK_TEXT_STYLES = TextLinkStyles(
    style = SpanStyle(
        color = LINK_COLOR,
        fontWeight = FontWeight.Medium,
        textDecoration = TextDecoration.Underline,
    ),
    pressedStyle = SpanStyle(
        color = Color(0xFFBAE6FD),
        background = LINK_PRESSED_BG,
        fontWeight = FontWeight.Medium,
        textDecoration = TextDecoration.Underline,
    ),
)

private fun normalizeClickableUrl(raw: String): String {
    val trimmed = raw.trim()
    return when {
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("www.", ignoreCase = true) -> "https://$trimmed"
        else -> trimmed
    }
}

private fun formatCleanLinkLabel(label: String, url: String): String {
    val trimmedLabel = label.trim()
    val looksRawUrl = trimmedLabel.isEmpty() ||
        trimmedLabel.equals(url.trim(), ignoreCase = true) ||
        trimmedLabel.startsWith("http://", ignoreCase = true) ||
        trimmedLabel.startsWith("https://", ignoreCase = true) ||
        trimmedLabel.startsWith("www.", ignoreCase = true)
    if (!looksRawUrl) return trimmedLabel
    val stripped = url.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .trimEnd('/')
    return if (stripped.length > 46) {
        stripped.take(43) + "…"
    } else {
        stripped.ifBlank { url.trim() }
    }
}

private fun openUrlWithNativeBrowserPicker(context: Context, rawUrl: String) {
    val target = normalizeClickableUrl(rawUrl)
    if (target.isBlank()) return
    // Intentionally launch plain ACTION_VIEW (not Intent.createChooser) so Android shows
    // the native browser resolver with "Just once / Always" support.
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        runCatching {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }
}

private fun formatInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    val n = text.length
    while (i < n) {
        // Markdown links: [label](https://...)
        if (text[i] == '[') {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                var depth = 1
                var p = closeBracket + 2
                while (p < n && depth > 0) {
                    when (text[p]) {
                        '(' -> depth++
                        ')' -> depth--
                    }
                    if (depth > 0) p++
                }
                if (depth == 0 && p > closeBracket + 2) {
                    val rawLabel = text.substring(i + 1, closeBracket)
                    val rawUrl = text.substring(closeBracket + 2, p).trim()
                    if (rawUrl.startsWith("http://", ignoreCase = true) ||
                        rawUrl.startsWith("https://", ignoreCase = true) ||
                        rawUrl.startsWith("www.", ignoreCase = true)
                    ) {
                        val targetUrl = normalizeClickableUrl(rawUrl)
                        val displayLabel = formatCleanLinkLabel(rawLabel, targetUrl)
                        withLink(LinkAnnotation.Url(url = targetUrl, styles = LINK_TEXT_STYLES)) {
                            append(displayLabel)
                        }
                        i = p + 1
                        continue
                    }
                }
            }
        }
        // Bare URLs: https://... or http://...
        val isHttp = text.regionMatches(i, "https://", 0, 8, ignoreCase = true) ||
            text.regionMatches(i, "http://", 0, 7, ignoreCase = true)
        if (isHttp) {
            var end = i
            while (end < n && !text[end].isWhitespace() && text[end] !in charArrayOf('<', '>', '"', '\'')) {
                end++
            }
            var rawUrl = text.substring(i, end)
            var trailingTrim = 0
            while (rawUrl.isNotEmpty() && rawUrl.last() in charArrayOf('.', ',', '!', '?', ';', ':', ')', ']')) {
                if (rawUrl.last() == ')' && rawUrl.count { it == '(' } >= rawUrl.count { it == ')' }) break
                rawUrl = rawUrl.dropLast(1)
                trailingTrim++
            }
            if (rawUrl.length > 8) {
                val targetUrl = normalizeClickableUrl(rawUrl)
                val displayLabel = formatCleanLinkLabel(rawUrl, targetUrl)
                withLink(LinkAnnotation.Url(url = targetUrl, styles = LINK_TEXT_STYLES)) {
                    append(displayLabel)
                }
                i = end - trailingTrim
                continue
            }
        }
        if (i + 1 < n && text[i] == '*' && text[i + 1] == '*') {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = CelTextPrimary)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMono,
                        color = CelSoftLavender,
                        background = Color(0x553B1A6E),
                    )
                ) {
                    append(" ${text.substring(i + 1, end)} ")
                }
                i = end + 1
                continue
            }
        }
        if (text[i] == '*' && (i + 1 < n && text[i + 1] != ' ')) {
            val end = text.indexOf('*', i + 1)
            if (end > i + 1) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = CelTextSecondary)) {
                    append(text.substring(i + 1, end))
                }
                // Prevent italic right-slant overhang from visually colliding with the following word ("thenyour" -> "then your")
                if (end + 1 < n && text[end + 1] == ' ') {
                    append("\u2009")
                }
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

private sealed interface CompiledMdBlock {
    data class Paragraph(val formatted: AnnotatedString) : CompiledMdBlock
    data class Heading(val level: Int, val formatted: AnnotatedString) : CompiledMdBlock
    data class Bullet(val formatted: AnnotatedString) : CompiledMdBlock
    data class Code(val language: String, val code: String) : CompiledMdBlock
    data class Link(val url: String, val label: String) : CompiledMdBlock
}

private val MARKDOWN_BLOCK_CACHE = object : LruCache<String, List<CompiledMdBlock>>(256) {}

private fun getCachedMarkdownBlocks(text: String): List<CompiledMdBlock> {
    if (text.length <= 24_000) {
        MARKDOWN_BLOCK_CACHE.get(text)?.let { return it }
    }
    val compiled = parseMarkdownBlocks(text).map { block ->
        when (block) {
            is MdBlock.Heading -> CompiledMdBlock.Heading(block.level, formatInlineMarkdown(block.text))
            is MdBlock.Bullet -> CompiledMdBlock.Bullet(formatInlineMarkdown(block.text))
            is MdBlock.Paragraph -> CompiledMdBlock.Paragraph(formatInlineMarkdown(block.text))
            is MdBlock.Code -> CompiledMdBlock.Code(block.language, block.code)
            is MdBlock.Link -> CompiledMdBlock.Link(block.url, block.label)
        }
    }
    if (text.length <= 24_000) {
        MARKDOWN_BLOCK_CACHE.put(text, compiled)
    }
    return compiled
}

@Composable
fun MarkdownMessageContent(
    text: String,
    defaultWordWrap: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val browserUriHandler = remember(context) {
        object : UriHandler {
            override fun openUri(uri: String) {
                openUrlWithNativeBrowserPicker(context, uri)
            }
        }
    }
    val compiledBlocks = remember(text) { getCachedMarkdownBlocks(text) }
    CompositionLocalProvider(LocalUriHandler provides browserUriHandler) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (block in compiledBlocks) {
                when (block) {
                    is CompiledMdBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = block.formatted,
                            style = style,
                            color = CelSoftLavender,
                        )
                    }
                    is CompiledMdBlock.Bullet -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.bodyLarge,
                                color = CelViolet,
                            )
                            Text(
                                text = block.formatted,
                                style = MaterialTheme.typography.bodyMedium,
                                color = CelTextPrimary,
                            )
                        }
                    }
                    is CompiledMdBlock.Paragraph -> {
                        Text(
                            text = block.formatted,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CelTextPrimary,
                        )
                    }
                    is CompiledMdBlock.Code -> {
                        val lang = block.language.lowercase()
                        if (lang in setOf("play", "app", "settings", "quicklaunch", "quick_launch", "apps")) {
                            RichActionBlock(language = lang, body = block.code)
                        } else {
                            CodeCard(
                                language = block.language,
                                code = block.code,
                                defaultWordWrap = defaultWordWrap,
                            )
                        }
                    }
                    is CompiledMdBlock.Link -> LinkPreviewCard(url = block.url, label = block.label)
                }
            }
        }
    }
}

@Composable
fun CodeCard(
    language: String,
    code: String,
    defaultWordWrap: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visuals = LocalCelliumVisuals.current
    var copied by remember { mutableStateOf(false) }
    var wrapEnabled by remember(defaultWordWrap) { mutableStateOf(defaultWordWrap) }
    val lineCount = remember(code) { code.count { it == '\n' } + 1 }
    val isCollapsible = lineCount > 5
    var collapsed by remember(code) { mutableStateOf(false) }

    val cardBg = if (visuals.isLightTheme) Color(0xFFF3F4F6) else CelTerminalBg
    val headerBg = if (visuals.isLightTheme) Color(0xFFE5E7EB) else Color(0xFF161029)
    val codeTextColor = if (visuals.isLightTheme) Color(0xFF111827) else CelTextPrimary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(1.dp, visuals.subtleBorder, RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBg)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = language.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = visuals.primary,
                    maxLines = 1,
                    softWrap = false,
                )
                if (isCollapsible) {
                    Text(
                        text = "$lineCount lines",
                        style = MaterialTheme.typography.labelSmall,
                        color = visuals.textMuted,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isCollapsible) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { collapsed = !collapsed }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = if (collapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                            contentDescription = if (collapsed) "Expand code block" else "Collapse code block",
                            tint = visuals.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = if (wrapEnabled) "Wrap" else "Scroll",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (wrapEnabled) visuals.primary else visuals.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { wrapEnabled = !wrapEnabled }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            copyTextToClipboard(context, code)
                            copied = true
                            scope.launch {
                                delay(1500)
                                copied = false
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy code",
                        tint = if (copied) CelEmeraldThought else visuals.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copied) CelEmeraldThought else visuals.textSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        val codeBoxModifier = if (collapsed) {
            Modifier
                .fillMaxWidth()
                .heightIn(max = 116.dp) // ~5 visible lines while remaining scrollable!
                .verticalScroll(rememberScrollState())
        } else {
            Modifier.fillMaxWidth()
        }
        Box(modifier = codeBoxModifier) {
            Text(
                text = code,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = JetBrainsMono,
                    lineHeight = 18.sp,
                ),
                color = codeTextColor,
                softWrap = wrapEnabled,
                modifier = if (wrapEnabled) {
                    Modifier.fillMaxWidth().padding(12.dp)
                } else {
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp)
                },
            )
        }
    }
}

fun copyTextToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("Cel.Cellium", text))
}
