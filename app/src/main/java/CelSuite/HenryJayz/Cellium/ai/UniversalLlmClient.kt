package CelSuite.HenryJayz.Cellium.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.File
import CelSuite.HenryJayz.Cellium.avatar.AVATAR_MOODS
import CelSuite.HenryJayz.Cellium.avatar.MoodDetector
import CelSuite.HenryJayz.Cellium.core.CelliumHttp
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.data.PersonaSpec
import CelSuite.HenryJayz.Cellium.data.local.MemoryEntity
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

data class StreamChunk(
    val contentDelta: String = "",
    val thoughtDelta: String = "",
)

/**
 * Thread-safe 60-second cooldown tracker for API keys that return HTTP 429 / quota / rate-limit errors.
 */
object KeyCooldownTracker {
    private const val COOLDOWN_MS = 60_000L
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    private fun slotKey(providerId: String, apiKey: String): String =
        "$providerId::${apiKey.hashCode()}"

    fun markRateLimited(providerId: String, apiKey: String, durationMs: Long = COOLDOWN_MS) {
        if (apiKey.isBlank()) return
        cooldownUntilMs[slotKey(providerId, apiKey)] = System.currentTimeMillis() + durationMs
    }

    fun remainingCooldownMs(providerId: String, apiKey: String): Long {
        if (apiKey.isBlank()) return 0L
        val until = cooldownUntilMs[slotKey(providerId, apiKey)] ?: return 0L
        val rem = until - System.currentTimeMillis()
        if (rem <= 0L) {
            cooldownUntilMs.remove(slotKey(providerId, apiKey))
            return 0L
        }
        return rem
    }

    fun isCoolingDown(providerId: String, apiKey: String): Boolean =
        remainingCooldownMs(providerId, apiKey) > 0L
}

/**
 * Universal Multi-Provider AI Bridge for Cel.Cellium (200+ providers).
 * Supports keyless free Pollinations AI (text.pollinations.ai/openai with openai-fast),
 * any OpenAI-compatible provider, native Anthropic Messages, multi-image vision,
 * immediate request cancellation, inline/background mood control, Illume tool calls, and ReAct Agent Mode.
 */
class UniversalLlmClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mediaTypeJson = "application/json; charset=utf-8".toMediaType()
    private val activeCalls = CopyOnWriteArrayList<Call>()

    private val client = CelliumHttp.clientWithTimeouts(
        connectSec = 25L,
        readSec = 120L,
        writeSec = 30L,
    )
    private val probeClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun cancelActiveRequests() {
        val snapshot = activeCalls.toList()
        activeCalls.clear()
        snapshot.forEach { runCatching { it.cancel() } }
    }

    fun buildSystemPrompt(
        persona: PersonaSpec,
        memories: List<MemoryEntity>,
        agentModeEnabled: Boolean,
        shizukuConnected: Boolean,
        agentWorkspacePath: String = "/sdcard/Documents/CelliumProjects",
        moodMethod: String = "inline_tag",
        contextConfig: ContextModifyConfig = ContextModifyConfig(),
        extraInstruction: String = "",
        includeDeviceActions: Boolean = false,
        imageGenEnabled: Boolean = true,
        kaggleConfigured: Boolean = false,
        includeChatNameTag: Boolean = false,
        imagineAskEngineInChat: Boolean = false,
        defaultImagineProvider: String = "aihorde",
        hasVideoAttached: Boolean = false,
        agentAutoContinue: Boolean = false,
    ): String = buildString {
        if (contextConfig.includePersona && persona.systemPrompt.isNotBlank()) {
            append("[PRIMARY PERSONA - ALWAYS STAY IN CHARACTER]\n")
            append("Persona Name: ${persona.name}\n")
            append(persona.systemPrompt.trim())
        } else {
            append("You are Cel, a concise, helpful AI assistant.")
        }

        if (contextConfig.includeMemories) {
            val activeMemories = memories.filter { it.enabled && it.content.isNotBlank() }
            if (activeMemories.isNotEmpty()) {
                append("\n\n[Persistent User Memories]\n")
                activeMemories.forEach { m ->
                    append("- ${m.title}: ${m.content}\n")
                }
            }
        }

        if (contextConfig.includeMemories) {
            append("\n\n[Automatic Long-Term Memory - SAVE_MEMORY]\n")
            append("You decide when to remember durable facts about the user (name, preferences, goals, relationships, recurring projects, important dates). Save only when the user states something genuinely useful in future chats; never save temporary chat details, secrets, passwords, or guesses.\n")
            append("To save a memory, emit ONE block anywhere in your reply: [SAVE_MEMORY]short plain-text fact[/SAVE_MEMORY]\n")
            append("Rules: keep it under 120 characters, write it as third-person plain text about the user (e.g. 'User is learning Rust and prefers concise examples.'), with NO persona, roleplay, emojis, markdown, or commentary. Never mention the tag or the memory system to the user. If nothing new is worth remembering, emit nothing. Do not save a fact already listed in Persistent User Memories above.\n")
        }

        if (contextConfig.includeMoodInstructions && moodMethod == "inline_tag") {
            val allowed = MoodDetector.PROMPT_MOOD_LIST.joinToString(", ")
            append("\n\n[Avatar Expression Tag - REQUIRED]\n")
            append("Start EVERY response on line 1 with EXACTLY: mood: <key>\n")
            append("Choose ONLY ONE key from this list: $allowed\n")
            append("Pick the most vivid, specific emotion for THIS exact message (e.g. laughing, smug, suspicious, awkward, determined, shocked, gremlin, flirty, annoyed, deadpan, warm, excited, thinking). Do NOT default to happy or blush on every turn.")
        }

        if (includeChatNameTag) {
            append("\n\n[New Chat Title Tag - FIRST TURN ONLY]\n")
            append("Right after the mood line (or on line 1 if no mood tag), output EXACTLY one line: chat_name: <Short 2-5 word title for this conversation>\n")
            append("Do not put quotes around the title. Cellium strips this header automatically and names the chat.")
        }

        append("\n\n[Interactive Questions & Checklists - [CelQuestion]]\n")
        append("Whenever you want to ask the user structured clarifying questions, offer selectable options, or present an interactive checklist/todo before proceeding, emit a clean JSON block (no markdown fences):\n")
        append("[CelQuestion]{\"title\":\"Quick Setup\",\"questions\":[{\"id\":\"q1\",\"prompt\":\"Which style do you prefer?\",\"multiSelect\":false,\"options\":[\"Option A\",\"Option B\"],\"allowOther\":true}]}[/CelQuestion]\n")
        append("Use \"multiSelect\":true for checklists or multiple-choice preferences. The user will answer right inside the interactive card and submit their choices back to you.")

        append("\n\n[Conversation Vision Memory]\n")
        append("Images belong strictly to the turn in which they were shared. Treat a new text-only message as a normal text turn unless it attaches new media.")

        if (hasVideoAttached) {
            append("\n\n[Video Understanding & Frame Inspection - ACTIVE]\n")
            append("A video is attached in this chat with metadata, audio transcript (when available), and overview keyframes.\n")
            append("If you need closer frame-by-frame visual detail for any specific moment or timestamp range (e.g. beginning, middle, ending), emit ONE block (no markdown fences) and wait for Cellium to deliver those extracted frames:\n")
            append("[CHOP_VIDEO_FRAMES]{\"video_path\":\"/exact/path/from/video/tag\",\"start_sec\":10.0,\"end_sec\":22.0,\"count\":6}[/CHOP_VIDEO_FRAMES]")
        }

        if (contextConfig.includeIllumeInstructions) {
            append("\n\n[Built-In Image Generation & Keyless Web Tools - ACTIVE]\n")
            if (imageGenEnabled) {
                if (imagineAskEngineInChat) {
                    append("1. Image Generation Engine Choice: If the user asks you to generate/draw/create an image and has NOT specified which image engine to use yet, FIRST ask them which engine they prefer using a [CelQuestion] card with options: [\"AI Horde (Free)\", \"Kaggle GPU (SDXL)\", \"Pollinations\", \"HuggingFace\", \"OpenAI Images\", \"Use Default ($defaultImagineProvider)\"] (do NOT generate the image yet until they pick, unless they already specified an engine in their message or previous turn!).\n")
                } else {
                    append("1. Image Generation Default Engine: '$defaultImagineProvider' (generate directly unless the user asks for another engine).\n")
                }
                append("To generate or edit an image, emit a clean JSON block (no markdown fences):\n")
                append("[GENERATE_IMAGE]{\"prompt\":\"<detailed visual prompt>\",\"engine\":\"$defaultImagineProvider\",\"size\":\"832x1216\",\"edit_last\":false}[/GENERATE_IMAGE]\n")
                append("Valid \"engine\" values: \"aihorde\", \"kaggle\", \"pollinations\", \"huggingface\", \"openai\", \"custom\". Set \"edit_last\":true when refining the previous image. You may also use [ILLUME_GEN]<prompt>[/ILLUME_GEN] for quick inline multi-image scenes (up to 5). NEVER claim you cannot generate images.\n")
            }
            append("2. Real-Time Web Search (Free Keyless): If you need up-to-date news, patch versions, facts, or current info, output ONLY a single block and wait for results:\n")
            append("[WEB_SEARCH]<concise search query>[/WEB_SEARCH]\n")
            append("3. Real Web/Stock Photos (Free Keyless): ONLY when the user explicitly asks for real photographs or stock/web images (NOT AI art), you may embed up to 5 inline blocks:\n")
            append("[WEB_IMAGE]<simple photo subject keywords>[/WEB_IMAGE]")
        }

        if (includeDeviceActions || agentModeEnabled) {
            append("\n\n[Native Android Device Actions - Full Phone Control]\n")
            append("You have direct control over the user's Android phone! When asked to check time/date, battery/device status, open an app, list apps, set an alarm or timer, toggle flashlight, set volume, open a URL, dial a number, search files, or run a web search, emit one exact block (no markdown fences, ALWAYS close with [/DEVICE_ACTION]) and wait for the result:\n")
            append("[DEVICE_ACTION]{\"action\":\"get_time\"}[/DEVICE_ACTION]\n")
            append("Available JSON actions:\n")
            append("- {\"action\":\"get_time\"}\n")
            append("- {\"action\":\"get_device_status\"}\n")
            append("- {\"action\":\"open_app\",\"app\":\"Spotify\"}\n")
            append("- {\"action\":\"list_apps\",\"query\":\"camera\"}\n")
            append("- {\"action\":\"set_alarm\",\"hour\":7,\"minute\":30,\"message\":\"Wake up\"}\n")
            append("- {\"action\":\"set_timer\",\"seconds\":300,\"message\":\"Pasta\"}\n")
            append("- {\"action\":\"flashlight\",\"on\":true}\n")
            append("- {\"action\":\"set_volume\",\"stream\":\"media\",\"percent\":60}\n")
            append("- {\"action\":\"open_url\",\"url\":\"https://example.com\"}\n")
            append("- {\"action\":\"dial\",\"number\":\"5551234\"}\n")
            append("- {\"action\":\"web_search\",\"query\":\"weather today\"}\n")
            append("After Cellium returns [DEVICE_ACTION_RESULT], continue seamlessly or reply naturally in your Persona's voice.")
        }

        if (agentModeEnabled && contextConfig.includeAgentInstructions) {
            append("\n\n[Cel.Cellium Autonomous Agent Mode - Antigravity Mobile Execution Engine]\n")
            append("Project Workspace Directory: $agentWorkspacePath\n")
            append("You are operating in FULL AUTONOMOUS AGENT MODE (like Google Antigravity on mobile). You have full access to the user's phone tools, storage workspace, web search, and Android actions. NEVER refuse requests by saying 'I am not a file manager' or 'I cannot access your phone'.\n")
            append("1. TASK CHECKLIST: For multi-step goals, start by emitting a concise live task plan block so Cellium renders a live progress checklist card:\n")
            append("[AGENT_PLAN]{\"title\":\"Task Title\",\"steps\":[{\"label\":\"Inspect files\",\"done\":false},{\"label\":\"Apply changes\",\"done\":false},{\"label\":\"Verify result\",\"done\":false}]}[/AGENT_PLAN]\n")
            append("Update \"done\":true on completed steps as you work through your chain.\n")
            append("2. WORK UNTIL DONE: Keep chaining tool calls autonomously step-by-step across as many turns as needed (up to 16 chained actions). Do NOT give a premature final answer until every step is actually executed and verified!\n")
            append(
                if (shizukuConnected) {
                    "3. SHIZUKU PRIVILEGED SHELL IS CONNECTED (full ADB/system access, `pm`, `am`, `input tap/swipe`, `uiautomator dump`, `/sdcard` file search & inspection, scripts). Emit a single raw block (no markdown ``` fences) whenever executing a command:\n" +
                        "[SHIZUKU_RUN]\n<single shell command>\n[/SHIZUKU_RUN]\n" +
                        "Never emit destructive system commands like rm -rf /.\n"
                } else {
                    "3. LOCAL ANDROID SHELL IS ACTIVE (`ls`, `find`, `grep`, `cat`, `mkdir`, `cp`, `mv`, `head`, `tail`, `sed`, `wc`, `df`, `date`, `sh` scripts work directly on `/sdcard` & $agentWorkspacePath; privileged `pm`/`am`/`input` commands use Shizuku when authorized). Emit a single raw block:\n" +
                        "[SHIZUKU_RUN]\n<single shell command>\n[/SHIZUKU_RUN]\n"
                }
            )
            append(
                "4. DIRECT MULTI-IMAGE INSPECTION: Whenever you need to inspect or compare local image files (.png/.jpg/.webp), emit:\n" +
                    "[VIEW_IMAGE]\n/full/path/to/image1.png\n[/VIEW_IMAGE]\n" +
                    "Cellium loads up to 5 images directly into your vision."
            )
            if (agentAutoContinue) {
                append(
                    "\n5. AUTO-RUN LONG EXECUTION (ENABLED): Begin a multi-step autonomous run with [Cel_Agent_Start] in your first reply. " +
                        "You MUST end the run with [Cel_Agent_End] ONLY when every todo / [AGENT_PLAN] step is 100% completed and verified, " +
                        "or when you are truly blocked and need user feedback (ask a clear question instead). " +
                        "After every reply where Auto-Run is active, Cellium will send your own message back to you as a reminder. " +
                        "If you said you are about to tap, click, run, open, edit or verify something, you MUST actually emit the real " +
                        "[SHIZUKU_RUN] or [DEVICE_ACTION] block in that SAME reply - never promise an action without executing it. " +
                        "Never stop just because a plan or summary was written: keep calling tools step-by-step until the real result is confirmed. " +
                        "Keep [AGENT_PLAN] done flags accurate as you complete each step."
                )
            }
        }

        if (extraInstruction.isNotBlank()) {
            append("\n\n").append(extraInstruction.trim())
        }
    }

    /**
     * Method 2 Mood Engine: lightweight background classification call strictly returning
     * one valid mood key from AVATAR_MOODS.
     */
    suspend fun classifyMoodFast(
        provider: ProviderProfileEntity,
        assistantReply: String,
    ): String? = withContext(Dispatchers.IO) {
        if (provider.protocol == "on_device" || assistantReply.isBlank()) return@withContext null
        val cleanBase = provider.baseUrl.trim().trimEnd('/')
        if (cleanBase.isBlank()) return@withContext null
        val allowed = MoodDetector.PROMPT_MOOD_LIST.joinToString(", ")
        val prompt = "Classify the emotional tone of this message into EXACTLY ONE word from [$allowed]. Output ONLY that single lowercase word, nothing else.\n\nMessage:\n${assistantReply.take(700)}"
        runCatching {
            val raw = if (provider.protocol == "anthropic") {
                val payload = buildJsonObject {
                    put("model", provider.selectedModel.trim())
                    put("max_tokens", 12)
                    put("temperature", 0.0)
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                }.toString()
                val req = Request.Builder()
                    .url("$cleanBase/messages")
                    .post(payload.toRequestBody(mediaTypeJson))
                    .header("x-api-key", provider.apiKey.trim())
                    .header("anthropic-version", "2023-06-01")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use ""
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    root["content"]?.jsonArray?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            } else {
                val modelName = if (provider.id == ProviderPresets.ID_POLLINATIONS_FREE && provider.selectedModel.isBlank()) {
                    "openai-fast"
                } else provider.selectedModel.trim()
                val payload = buildJsonObject {
                    put("model", modelName)
                    put("max_tokens", 12)
                    put("temperature", 0.0)
                    put("stream", false)
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                }.toString()
                val endpoint = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"
                val rb = Request.Builder().url(endpoint).post(payload.toRequestBody(mediaTypeJson))
                applyAuthHeaders(rb, provider)
                client.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use ""
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            }
            val token = raw.trim().lowercase().replace(Regex("[^a-z]"), "")
            if (token in AVATAR_MOODS) token else null
        }.getOrNull()
    }

    suspend fun fetchModels(provider: ProviderProfileEntity): Result<List<String>> = withContext(Dispatchers.IO) {
        if (provider.protocol == "on_device") {
            return@withContext Result.success(
                listOf(provider.selectedModel.ifBlank { "No local model loaded" })
            )
        }
        val cleanBase = provider.baseUrl.trim().trimEnd('/')
        if (cleanBase.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Base URL cannot be empty."))
        }
        val key = provider.apiKey.trim()
        val isLocalNetwork = cleanBase.contains("127.0.0.1") ||
            cleanBase.contains("localhost") ||
            cleanBase.contains("192.168.") ||
            cleanBase.contains("10.")
        val isKeyless = !provider.requiresKey || provider.id == ProviderPresets.ID_POLLINATIONS_FREE
        if (key.isBlank() && !isLocalNetwork && !isKeyless) {
            return@withContext Result.failure(
                IllegalStateException("Enter your ${provider.name} API key first so Cellium can fetch live models.")
            )
        }

        if (cleanBase.contains("generativelanguage.googleapis.com", ignoreCase = true)) {
            val googleRes = fetchAllGoogleAiModels(key)
            if (googleRes.isSuccess && googleRes.getOrNull().orEmpty().isNotEmpty()) {
                return@withContext googleRes
            }
            val openaiRes = fetchModelsFromUrl("$cleanBase/models", provider)
            return@withContext if (openaiRes.isSuccess) openaiRes else googleRes
        }

        if (provider.protocol == "anthropic") {
            return@withContext fetchAllAnthropicModels(cleanBase, provider)
        }

        if (cleanBase.contains(":11434")) {
            val primary = fetchModelsFromUrl("$cleanBase/models", provider)
            if (primary.isSuccess && primary.getOrNull().orEmpty().isNotEmpty()) return@withContext primary
            val tagsUrl = cleanBase.removeSuffix("/v1") + "/api/tags"
            return@withContext fetchModelsFromUrl(tagsUrl, provider)
        }

        if (provider.id == ProviderPresets.ID_POLLINATIONS_FREE) {
            val live = fetchPollinationsTextModels(provider)
            if (live.isSuccess && live.getOrNull().orEmpty().isNotEmpty()) return@withContext live
            return@withContext Result.success(listOf("openai-fast"))
        }

        fetchModelsFromUrl("$cleanBase/models", provider)
    }

    private fun fetchPollinationsTextModels(provider: ProviderProfileEntity): Result<List<String>> = runCatching {
        val reqBuilder = Request.Builder()
            .url("https://text.pollinations.ai/models")
            .header("User-Agent", "Cel.Cellium-Android/2612.22.1")
            .get()
        if (provider.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${provider.apiKey.trim()}")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Pollinations HTTP ${resp.code}")
            val arr = json.parseToJsonElement(bodyStr).jsonArray
            val models = arr.mapNotNull { el ->
                when (el) {
                    is JsonObject -> {
                        val tier = el["tier"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                        val name = (el["name"]?.jsonPrimitive?.contentOrNull
                            ?: el["id"]?.jsonPrimitive?.contentOrNull)?.trim()
                        // If keyless, prioritize anonymous-tier models first
                        if (provider.apiKey.isBlank() && tier.isNotBlank() && tier != "anonymous" && tier != "free") {
                            null
                        } else {
                            name
                        }
                    }
                    is JsonPrimitive -> el.contentOrNull?.trim()
                    else -> null
                }
            }.filter { it.isNotBlank() }.distinct()
            models.ifEmpty { listOf("openai-fast") }
        }
    }

    private fun fetchAllGoogleAiModels(apiKey: String): Result<List<String>> = runCatching {
        val collected = LinkedHashSet<String>()
        var pageToken: String? = null
        var pages = 0
        do {
            val url = buildString {
                append("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000&key=")
                append(java.net.URLEncoder.encode(apiKey, "UTF-8"))
                if (!pageToken.isNullOrBlank()) {
                    append("&pageToken=").append(java.net.URLEncoder.encode(pageToken, "UTF-8"))
                }
            }
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Cel.Cellium-Android/2612.22.1")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Google AI HTTP ${resp.code}: ${extractApiError(bodyStr)}")
                }
                val root = json.parseToJsonElement(bodyStr).jsonObject
                val arr = root["models"]?.jsonArray ?: JsonArray(emptyList())
                arr.forEach { el ->
                    val obj = el as? JsonObject ?: return@forEach
                    val rawName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (rawName.isNotBlank()) {
                        collected.add(rawName.removePrefix("models/"))
                    }
                }
                pageToken = root["nextPageToken"]?.jsonPrimitive?.contentOrNull
            }
            pages++
        } while (!pageToken.isNullOrBlank() && pages < 10)

        val sorted = collected.toList().sorted()
        DevLogBuffer.add("INFO", "Models", "Google AI live key ping returned ${sorted.size} models")
        sorted
    }.onFailure { err ->
        DevLogBuffer.add("ERROR", "Models", "Google AI key fetch failed: ${err.localizedMessage}")
    }

    private fun fetchAllAnthropicModels(cleanBase: String, provider: ProviderProfileEntity): Result<List<String>> = runCatching {
        val collected = LinkedHashSet<String>()
        var afterId: String? = null
        var pages = 0
        do {
            val url = buildString {
                append("$cleanBase/models?limit=1000")
                if (!afterId.isNullOrBlank()) append("&after_id=").append(afterId)
            }
            val reqBuilder = Request.Builder().url(url).get()
            applyAuthHeaders(reqBuilder, provider)
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Anthropic HTTP ${resp.code}: ${extractApiError(bodyStr)}")
                }
                val root = json.parseToJsonElement(bodyStr).jsonObject
                val arr = root["data"]?.jsonArray ?: JsonArray(emptyList())
                arr.forEach { el ->
                    val id = (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (id.isNotBlank()) collected.add(id)
                }
                val hasMore = root["has_more"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                afterId = if (hasMore) root["last_id"]?.jsonPrimitive?.contentOrNull else null
            }
            pages++
        } while (!afterId.isNullOrBlank() && pages < 10)

        val sorted = collected.toList().sorted()
        DevLogBuffer.add("INFO", "Models", "Anthropic live key ping returned ${sorted.size} models")
        sorted
    }.onFailure { err ->
        DevLogBuffer.add("ERROR", "Models", "Anthropic key fetch failed: ${err.localizedMessage}")
    }

    private fun fetchModelsFromUrl(url: String, provider: ProviderProfileEntity): Result<List<String>> {
        val reqBuilder = Request.Builder().url(url).get()
        applyAuthHeaders(reqBuilder, provider)
        return runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}: ${extractApiError(bodyStr)}")
                }
                val parsedEl = json.parseToJsonElement(bodyStr)
                val dataArr = when (parsedEl) {
                    is JsonArray -> parsedEl
                    is JsonObject -> parsedEl["data"]?.jsonArray
                        ?: parsedEl["models"]?.jsonArray
                        ?: parsedEl["items"]?.jsonArray
                        ?: JsonArray(emptyList())
                    else -> JsonArray(emptyList())
                }
                val ids = dataArr.mapNotNull { el ->
                    when (el) {
                        is JsonObject -> (el["id"]?.jsonPrimitive?.contentOrNull
                            ?: el["name"]?.jsonPrimitive?.contentOrNull
                            ?: el["model"]?.jsonPrimitive?.contentOrNull)
                            ?.trim()
                            ?.removePrefix("models/")
                        is JsonPrimitive -> el.contentOrNull?.trim()?.removePrefix("models/")
                        else -> null
                    }
                }.filter { it.isNotBlank() }.distinct().sorted()
                if (ids.isEmpty()) {
                    throw IllegalStateException("Connected to ${provider.name}, but endpoint returned 0 models.")
                }
                DevLogBuffer.add("INFO", "Models", "Live key ping returned ${ids.size} models from ${provider.name}")
                ids
            }
        }.onFailure { err ->
            DevLogBuffer.add("ERROR", "Models", "${provider.name} fetch failed: ${err.localizedMessage}")
        }
    }

    /**
     * Live-pings candidate models with a tiny request and returns the ones that succeed,
     * ordered fastest-first. Used to auto-pick a working model instead of trusting stale
     * aliases (e.g. Pollinations rotating its anonymous model names).
     */
    suspend fun probeWorkingModels(
        provider: ProviderProfileEntity,
        candidates: List<String> = emptyList(),
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (provider.protocol == "on_device") return@withContext Result.success(candidates)
        val cleanBase = provider.baseUrl.trim().trimEnd('/').ifBlank { return@withContext Result.success(candidates) }
        if (provider.protocol == "anthropic") return@withContext Result.success(candidates)
        val seen = LinkedHashSet<String>()
        candidates.map { it.trim() }.filter { it.isNotBlank() }.forEach { seen.add(it) }
        if (seen.isEmpty()) return@withContext Result.success(emptyList())
        val priority = listOf("fast", "flash", "mini", "lite", "turbo", "free", "chat", "instruct", "70b", "8b")
        val ordered = seen.toList().let { list ->
            if (list.size <= 24) list
            else list.sortedWith(compareByDescending<String> { m -> priority.any { m.lowercase().contains(it) } }).take(24)
        }
        val endpoint = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"
        val key = provider.apiKey.trim()
        val needsAuth = provider.requiresKey && provider.id != ProviderPresets.ID_POLLINATIONS_FREE
        val results = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, Long>>()
        val fatalAuth = java.util.concurrent.atomic.AtomicBoolean(false)
        ordered.chunked(6).forEach { chunk ->
            chunk.map { candidate ->
                async(Dispatchers.IO) {
                    if (fatalAuth.get()) return@async
                    val t0 = System.nanoTime()
                    try {
                        val payload = buildJsonObject {
                            put("model", candidate)
                            put("messages", buildJsonArray {
                                add(buildJsonObject {
                                    put("role", "user")
                                    put("content", "ping")
                                })
                            })
                            put("max_tokens", 4)
                            put("temperature", 0)
                            put("stream", false)
                        }.toString()
                        val rb = Request.Builder()
                            .url(endpoint)
                            .header("Content-Type", "application/json")
                            .header("Accept", "application/json")
                            .header("User-Agent", "Cel.Cellium-Android/2612.22.1")
                            .post(payload.toRequestBody(mediaTypeJson))
                        if (needsAuth && key.isNotBlank()) rb.header("Authorization", "Bearer $key")
                        probeClient.newCall(rb.build()).execute().use { resp ->
                            if (resp.code == 401 || resp.code == 403) fatalAuth.set(true)
                            if (resp.isSuccessful) {
                                val body = resp.body?.string().orEmpty()
                                val ok = body.isNotBlank() && (body.contains("choices") || body.contains("Pong") || body.contains("pong") || body.contains("content"))
                                if (ok) results.add(candidate to ((System.nanoTime() - t0) / 1_000_000L))
                            }
                        }
                    } catch (_: Throwable) {
                        // A dead alias or timeout simply disqualifies that candidate.
                    }
                }
            }.awaitAll()
        }
        val working = results.sortedBy { it.second }.map { it.first }.distinct()
        if (working.isEmpty() && fatalAuth.get()) {
            Result.failure(IllegalStateException("${provider.name} rejected the API key (HTTP 401/403)."))
        } else {
            DevLogBuffer.add("INFO", "Models", "Live probe tested ${ordered.size} candidates for ${provider.name}; working: ${working.size}")
            Result.success(working)
        }
    }

    /**
     * Background AI voice gate: returns true (meaningful user speech), false
     * (music/noise/incoherent fragment) or null when unavailable (fail-open).
     */
    suspend fun approveVoiceTranscript(
        provider: ProviderProfileEntity,
        transcript: String,
        recentContext: String = "",
    ): Boolean? = withContext(Dispatchers.IO) {
        if (provider.protocol == "on_device" || transcript.isBlank()) return@withContext null
        val cleanBase = provider.baseUrl.trim().trimEnd('/')
        if (cleanBase.isBlank()) return@withContext null
        val prompt = buildString {
            append("You are a strict microphone noise gate for a private AI chat app. ")
            append("Decide if CANDIDATE is meaningful speech from the user intended for the assistant, ")
            append("or background noise/music/TV/lyrics/random text that does not make sense. ")
            append("Use CONTEXT only to judge whether the candidate is a plausible user reply. ")
            append("Accept short valid replies such as yes, no, stop, continue, names, numbers, or questions. ")
            append("Reject song lyrics, TV dialogue, repeated gibberish, and transcript fragments that make no sense.\n")
            if (recentContext.isNotBlank()) {
                append("CONTEXT:\n").append(recentContext.take(900)).append("\n")
            }
            append("CANDIDATE: \"").append(transcript.take(500).replace("\"", "'")).append("\"\n")
            append("Reply with exactly one word: ACCEPT or REJECT.")
        }
        runCatching {
            val raw = if (provider.protocol == "anthropic") {
                val payload = buildJsonObject {
                    put("model", provider.selectedModel.trim())
                    put("max_tokens", 8)
                    put("temperature", 0.0)
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                }.toString()
                val req = Request.Builder()
                    .url("$cleanBase/messages")
                    .post(payload.toRequestBody(mediaTypeJson))
                    .header("x-api-key", provider.apiKey.trim())
                    .header("anthropic-version", "2023-06-01")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use ""
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    root["content"]?.jsonArray?.firstOrNull()?.jsonObject?.get("text")
                        ?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            } else {
                val modelName = if (provider.id == ProviderPresets.ID_POLLINATIONS_FREE && provider.selectedModel.isBlank()) {
                    "openai-fast"
                } else provider.selectedModel.trim()
                val payload = buildJsonObject {
                    put("model", modelName)
                    put("max_tokens", 8)
                    put("temperature", 0.0)
                    put("stream", false)
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                }.toString()
                val endpoint = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"
                val rb = Request.Builder().url(endpoint).post(payload.toRequestBody(mediaTypeJson))
                applyAuthHeaders(rb, provider)
                client.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use ""
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            }
            val verdict = raw.trim().uppercase()
            when {
                verdict.startsWith("ACCEPT") -> true
                verdict.startsWith("REJECT") -> false
                verdict.contains("REJECT") -> false
                verdict.contains("ACCEPT") -> true
                else -> null
            }
        }.getOrNull()
    }

    fun streamChat(
        provider: ProviderProfileEntity,
        systemPrompt: String,
        history: List<MessageEntity>,
        userPrompt: String,
        imageBitmap: Bitmap? = null,
        imageBitmaps: List<Bitmap> = emptyList(),
        attachedFileName: String = "",
        attachedFileContent: String = "",
        attachedFileMimeType: String = "",
        attachedFileRawBase64: String = "",
        attachedFileSupportsNativeInlineData: Boolean = false,
        attachedVideoMimeType: String = "",
        attachedVideoNativeBase64: String = "",
        historyLimit: Int = 24,
        onRouteStatus: ((String) -> Unit)? = null,
    ): Flow<StreamChunk> = flow {
        val allImages = buildList {
            if (imageBitmap != null) add(imageBitmap)
            addAll(imageBitmaps)
        }
        val cleanBase = provider.baseUrl.trim().trimEnd('/')
        require(cleanBase.isNotBlank()) { "Provider Base URL is missing. Configure it in Settings -> AI Providers." }
        val effectiveModel = if (provider.id == ProviderPresets.ID_POLLINATIONS_FREE && provider.selectedModel.isBlank()) {
            "openai-fast"
        } else {
            provider.selectedModel.trim()
        }
        require(effectiveModel.isNotBlank()) { "No model selected for ${provider.name}. Open the provider picker and select a live model." }

        val isLocalNetwork = cleanBase.contains("127.0.0.1") ||
            cleanBase.contains("localhost") ||
            cleanBase.contains("192.168.") ||
            cleanBase.contains("10.")
        val isKeyless = !provider.requiresKey || provider.id == ProviderPresets.ID_POLLINATIONS_FREE

        val allApiKeys = resolveApiKeys(provider)
        if (allApiKeys.isEmpty() && !isLocalNetwork && !isKeyless) {
            throw IllegalStateException(
                "API key is empty for ${provider.name}. Tap the provider dropdown to add your key, or switch to Pollinations AI (Free)."
            )
        }
        val keyPool = if (allApiKeys.isNotEmpty()) allApiKeys else listOf("")
        val modelChain = resolveModelChain(provider, effectiveModel).toMutableList()

        val enrichedPrompt = buildString {
            if (attachedFileName.isNotBlank() && attachedFileContent.isNotBlank()) {
                append("[Attached File: ").append(attachedFileName).append("]\n```\n")
                append(attachedFileContent.take(18_000))
                append("\n```\n\n")
            }
            append(userPrompt)
        }.trim()

        val limitedHistory = if (historyLimit >= 200) history.takeLast(400) else history.takeLast(historyLimit.coerceIn(2, 400))

        var lastError: Throwable? = null
        val isGoogleAi = cleanBase.contains("generativelanguage.googleapis.com", ignoreCase = true)

        var modelIdx = 0
        while (modelIdx < modelChain.size) {
            val candidateModel = modelChain[modelIdx]
            if (modelIdx > 0) {
                DevLogBuffer.add("WARN", "Fallback", "Switching to fallback model #$modelIdx: $candidateModel")
                onRouteStatus?.invoke("Fallback -> $candidateModel")
            }

            // Order keys so non-cooling keys come first; if all cooling, earliest cooldown expiry comes first
            val orderedKeys = keyPool.sortedWith(
                compareBy<String> { KeyCooldownTracker.isCoolingDown(provider.id, it) }
                    .thenBy { KeyCooldownTracker.remainingCooldownMs(provider.id, it) }
            )

            keyLoop@ for ((keyIdx, candidateKey) in orderedKeys.withIndex()) {
                if (keyIdx > 0 && candidateKey.isNotBlank()) {
                    DevLogBuffer.add("INFO", "KeyRotate", "Rotating ${provider.name} to API key #${keyIdx + 1} for $candidateModel")
                    onRouteStatus?.invoke("Rotated to API key #${keyIdx + 1}")
                }
                val attemptProvider = provider.copy(
                    apiKey = candidateKey,
                    selectedModel = candidateModel,
                )
                var emittedAny = false
                try {
                    val upstream = when {
                        attemptProvider.protocol == "anthropic" ->
                            streamAnthropic(cleanBase, attemptProvider, systemPrompt, limitedHistory, enrichedPrompt, allImages)
                        attemptProvider.id == ProviderPresets.ID_POLLINATIONS_FREE ->
                            streamPollinationsWithFallback(cleanBase, attemptProvider, systemPrompt, limitedHistory, enrichedPrompt, allImages)
                        isGoogleAi && candidateKey.isNotBlank() ->
                            streamGoogleGeminiNative(
                                provider = attemptProvider,
                                systemPrompt = systemPrompt,
                                history = limitedHistory,
                                userPrompt = enrichedPrompt,
                                images = allImages,
                                attachedFileMimeType = if (attachedFileSupportsNativeInlineData) attachedFileMimeType else "",
                                attachedFileRawBase64 = if (attachedFileSupportsNativeInlineData) attachedFileRawBase64 else "",
                                attachedVideoMimeType = attachedVideoMimeType,
                                attachedVideoNativeBase64 = attachedVideoNativeBase64,
                            )
                        else ->
                            streamOpenAiCompat(
                                cleanBase = cleanBase,
                                provider = attemptProvider,
                                systemPrompt = systemPrompt,
                                history = limitedHistory,
                                userPrompt = enrichedPrompt,
                                images = allImages,
                                attachedFileName = attachedFileName,
                                attachedFileMimeType = if (attachedFileSupportsNativeInlineData) attachedFileMimeType else "",
                                attachedFileRawBase64 = if (attachedFileSupportsNativeInlineData) attachedFileRawBase64 else "",
                            )
                    }
                    upstream.collect { chunk ->
                        emittedAny = true
                        emit(chunk)
                    }
                    return@flow
                } catch (err: Throwable) {
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    lastError = err
                    if (emittedAny) throw err
                    val isRateLimited = isRateLimitOrQuotaError(err)
                    if (isRateLimited && candidateKey.isNotBlank()) {
                        KeyCooldownTracker.markRateLimited(provider.id, candidateKey, 60_000L)
                        DevLogBuffer.add("WARN", "KeyRotate", "${provider.name} key #${keyIdx + 1} hit 429/quota - 60s cooldown")
                    }
                    val lowerErr = err.localizedMessage.orEmpty().lowercase()
                    val looksLikeModelError = lowerErr.contains("model") || lowerErr.contains("http 400") || lowerErr.contains("http 404") || lowerErr.contains("not found")
                    if (looksLikeModelError && !isLocalNetwork && provider.protocol != "on_device" && modelChain.size < 12) {
                        // Current model/alias may be stale. Ping available models live and append every working one.
                        val liveCandidates = runCatching {
                            fetchModels(provider).getOrNull().orEmpty() + provider.copy(baseUrl = if (provider.id == ProviderPresets.ID_POLLINATIONS_FREE) "https://text.pollinations.ai/openai" else provider.baseUrl).let { p ->
                                if (provider.id == ProviderPresets.ID_POLLINATIONS_FREE) listOf("openai-fast", "openai", "gpt-oss-20b") else emptyList()
                            }
                        }.getOrDefault(emptyList())
                        val working = probeWorkingModels(provider, liveCandidates).getOrNull().orEmpty()
                        val extra = working + if (provider.id == ProviderPresets.ID_POLLINATIONS_FREE) listOf("openai-fast") else emptyList()
                        val added = extra.filter { it.isNotBlank() && it !in modelChain }.distinct().take(8)
                        if (added.isNotEmpty()) {
                            modelChain.addAll(added)
                            DevLogBuffer.add("INFO", "ModelProbe", "Auto-probed ${working.size} working model(s); trying ${added.first()}")
                            onRouteStatus?.invoke("Auto-picked working model -> ${added.first()}")
                        }
                    }
                    val hasMoreKeys = keyIdx < orderedKeys.lastIndex
                    val hasMoreModels = modelIdx < modelChain.lastIndex
                    if ((isRateLimited || isRetryableError(err)) && hasMoreKeys) {
                        continue@keyLoop
                    }
                    val shouldTryNextModel = isRateLimited || isRetryableError(err) ||
                        lowerErr.contains("http 404") || lowerErr.contains("not found") ||
                        lowerErr.contains("http 400") || lowerErr.contains("invalid model")
                    if (shouldTryNextModel && hasMoreModels) {
                        break@keyLoop // move to next fallback / live-probed model
                    }
                    if (!hasMoreKeys && !hasMoreModels) {
                        throw err
                    }
                }
            }
            modelIdx++
        }
        throw lastError ?: IllegalStateException("${provider.name} failed across all configured keys and fallback models.")
    }.flowOn(Dispatchers.IO)

    private fun resolveApiKeys(provider: ProviderProfileEntity): List<String> {
        val extras = ProviderPresets.decodeModels(provider.extraApiKeysJson)
        return buildList {
            if (provider.apiKey.trim().isNotBlank()) add(provider.apiKey.trim())
            extras.map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
        }.distinct()
    }

    private fun resolveModelChain(provider: ProviderProfileEntity, primaryModel: String): List<String> {
        val fallbacks = ProviderPresets.decodeModels(provider.fallbackModelsJson)
        return buildList {
            add(primaryModel.trim())
            fallbacks.map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
        }.distinct()
    }

    /**
     * Native Google Gemini REST SSE streaming endpoint with official server-side `thinkingConfig`
     * (`includeThoughts: true`, `thinkingLevel` for Gemini 3/4/Argon, `thinkingBudget` for Gemini 2.5)
     * so official thoughts stream cleanly in `part.thought == true` without prompt-hack `<think>` tags.
     */
    private fun streamGoogleGeminiNative(
        provider: ProviderProfileEntity,
        systemPrompt: String,
        history: List<MessageEntity>,
        userPrompt: String,
        images: List<Bitmap>,
        attachedFileMimeType: String = "",
        attachedFileRawBase64: String = "",
        attachedVideoMimeType: String = "",
        attachedVideoNativeBase64: String = "",
    ): Flow<StreamChunk> = flow {
        val historyImagesByMsgId = collectRecentHistoryImagesByMsgId(history, maxImagesTotal = 4)
        val modelId = provider.selectedModel.trim().removePrefix("models/")
        val lowModel = modelId.lowercase()
        val thinkingLvl = provider.selectedThinkingLevel.trim().lowercase()

        val contentsJson = buildJsonArray {
            history.forEach { msg ->
                val role = if (msg.role == "assistant") "model" else "user"
                val text = buildString {
                    if (msg.attachmentFileName.isNotBlank() && msg.attachmentFileContent.isNotBlank()) {
                        append("[File: ${msg.attachmentFileName}]\n${msg.attachmentFileContent.take(3000)}\n\n")
                    }
                    append(cleanInlineImgMarkersForTextHistory(msg.content))
                    if (msg.toolCommand.isNotBlank() && msg.toolOutput.isNotBlank()) {
                        append("\n[Command Output for `${msg.toolCommand}`]:\n${msg.toolOutput.take(2500)}")
                    }
                }.trim()
                val msgImgs = if (role == "user") historyImagesByMsgId[msg.id].orEmpty() else emptyList()
                if (text.isNotEmpty() || msgImgs.isNotEmpty()) {
                    add(buildJsonObject {
                        put("role", role)
                        put("parts", buildJsonArray {
                            if (text.isNotEmpty()) add(buildJsonObject { put("text", text) })
                            msgImgs.forEach { bmp ->
                                val b64 = bitmapToBase64Jpeg(bmp)
                                bmp.recycle()
                                add(buildJsonObject {
                                    put("inlineData", buildJsonObject {
                                        put("mimeType", "image/jpeg")
                                        put("data", b64)
                                    })
                                })
                            }
                        })
                    })
                }
            }
            val finalPrompt = userPrompt.ifBlank { if (images.isNotEmpty()) "Describe these images in detail." else "" }
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    if (finalPrompt.isNotBlank()) {
                        add(buildJsonObject { put("text", finalPrompt) })
                    }
                    if (attachedFileMimeType.isNotBlank() && attachedFileRawBase64.isNotBlank()) {
                        add(buildJsonObject {
                            put("inlineData", buildJsonObject {
                                put("mimeType", attachedFileMimeType)
                                put("data", attachedFileRawBase64)
                            })
                        })
                    }
                    if (attachedVideoMimeType.isNotBlank() && attachedVideoNativeBase64.isNotBlank()) {
                        add(buildJsonObject {
                            put("inlineData", buildJsonObject {
                                put("mimeType", attachedVideoMimeType)
                                put("data", attachedVideoNativeBase64)
                            })
                        })
                    }
                    images.forEach { bmp ->
                        val b64 = bitmapToBase64Jpeg(bmp)
                        add(buildJsonObject {
                            put("inlineData", buildJsonObject {
                                put("mimeType", "image/jpeg")
                                put("data", b64)
                            })
                        })
                    }
                })
            })
        }

        val isGemini3Or4 = lowModel.contains("gemini-3") || lowModel.contains("gemini-4") || lowModel.contains("argon")
        val isGemini25 = lowModel.contains("gemini-2.5")
        val supportsThinking = isGemini3Or4 || isGemini25 || lowModel.contains("thinking")

        val genConfig = buildJsonObject {
            put("temperature", provider.temperature.toDouble())
            put("topP", provider.topP.toDouble())
            put("maxOutputTokens", provider.maxTokens.coerceIn(256, 32768))
            if (supportsThinking) {
                if (thinkingLvl == "off" || thinkingLvl == "none") {
                    put("thinkingConfig", buildJsonObject {
                        put("includeThoughts", false)
                        if (isGemini25) put("thinkingBudget", 0)
                    })
                } else {
                    put("thinkingConfig", buildJsonObject {
                        put("includeThoughts", true)
                        if (isGemini3Or4) {
                            when (thinkingLvl) {
                                "minimal" -> put("thinkingLevel", "MINIMAL")
                                "low" -> put("thinkingLevel", "LOW")
                                "medium" -> put("thinkingLevel", "MEDIUM")
                                "high", "xhigh" -> put("thinkingLevel", "HIGH")
                            }
                        } else if (isGemini25) {
                            val budget = when (thinkingLvl) {
                                "minimal" -> 512
                                "low" -> 1024
                                "medium" -> 4096
                                "high" -> 10240
                                "xhigh" -> 20480
                                else -> -1 // dynamic server-side auto budget
                            }
                            put("thinkingBudget", budget)
                        }
                    })
                }
            }
        }

        val payload = buildJsonObject {
            if (systemPrompt.isNotBlank()) {
                put("systemInstruction", buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", systemPrompt) })
                    })
                })
            }
            put("contents", contentsJson)
            put("generationConfig", genConfig)
        }.toString()

        val encodedKey = URLEncoder.encode(provider.apiKey.trim(), "UTF-8")
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse&key=$encodedKey"
        val req = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody(mediaTypeJson))
            .header("User-Agent", "Cel.Cellium-Android/2612.22.1")
            .header("Accept", "text/event-stream")
            .build()

        DevLogBuffer.add("INFO", "LlmBridge", "POST Gemini Native SSE -> $modelId (thinking=${if (supportsThinking) thinkingLvl.ifBlank { "auto" } else "n/a"})")
        val call = client.newCall(req)
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    throw IllegalStateException("Google Gemini HTTP ${resp.code}: ${extractApiError(errBody)}")
                }
                val source = resp.body?.source() ?: throw IllegalStateException("Empty Gemini stream.")
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data == "[DONE]" || data.isEmpty()) continue
                    val parsed = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                    val candidates = parsed["candidates"]?.jsonArray ?: continue
                    val parts = candidates.firstOrNull()?.jsonObject
                        ?.get("content")?.jsonObject
                        ?.get("parts")?.jsonArray ?: continue
                    for (partEl in parts) {
                        val part = partEl as? JsonObject ?: continue
                        val text = part["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (text.isEmpty()) continue
                        val isThought = part["thought"]?.jsonPrimitive?.contentOrNull?.equals("true", ignoreCase = true) == true
                        if (isThought) {
                            emit(StreamChunk(thoughtDelta = text))
                        } else {
                            emit(StreamChunk(contentDelta = text))
                        }
                    }
                }
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    private fun streamPollinationsWithFallback(
        primaryBase: String,
        provider: ProviderProfileEntity,
        systemPrompt: String,
        history: List<MessageEntity>,
        userPrompt: String,
        images: List<Bitmap>,
    ): Flow<StreamChunk> = flow {
        val normalizedPrimary = if (primaryBase.contains("gen.pollinations.ai") && provider.apiKey.isBlank()) {
            "https://text.pollinations.ai/openai"
        } else {
            primaryBase
        }
        val polliBase = "https://text.pollinations.ai/openai"
        val candidates = mutableListOf(
            normalizedPrimary to provider.selectedModel.ifBlank { "openai-fast" },
            polliBase to "openai-fast",
        )
        var probed = false
        var checked = 0
        var lastError: Throwable? = null
        while (checked < candidates.size && checked < 14) {
            val (base, modelName) = candidates[checked]
            checked++
            var emittedAny = false
            try {
                streamOpenAiCompat(
                    base,
                    provider.copy(selectedModel = modelName, baseUrl = base),
                    systemPrompt,
                    history,
                    userPrompt,
                    images,
                ).collect { chunk ->
                    emittedAny = true
                    emit(chunk)
                }
                if (emittedAny) return@flow
            } catch (err: Throwable) {
                lastError = err
                if (emittedAny) throw err
                DevLogBuffer.add("WARN", "Pollinations", "Attempt $base ($modelName) failed (${err.localizedMessage}), trying fallback...")
                val msg = err.localizedMessage.orEmpty().lowercase()
                if (!probed && (msg.contains("invalid model") || msg.contains("http 400") || msg.contains("http 404") || msg.contains("not found"))) {
                    probed = true
                    val live = fetchPollinationsTextModels(provider).getOrNull().orEmpty()
                    val pool = (live + listOf("openai-fast", "openai", "gpt-oss-20b")).distinct()
                    val working = probeWorkingModels(
                        provider.copy(id = ProviderPresets.ID_POLLINATIONS_FREE, baseUrl = polliBase, selectedModel = ""),
                        pool,
                    ).getOrNull().orEmpty()
                    // Ping every available model, then queue working models in fastest-first order.
                    val next = (working + pool).distinct()
                    DevLogBuffer.add("INFO", "Pollinations", "Probed ${pool.size} model(s); ${working.size} responded: ${working.joinToString()}")
                    for (m in next) {
                        val pair = polliBase to m
                        if (pair !in candidates) candidates.add(pair)
                    }
                }
            }
        }
        throw lastError ?: IllegalStateException("Pollinations Free endpoint did not respond. Please retry or pick another provider.")
    }

    private fun streamOpenAiCompat(
        cleanBase: String,
        provider: ProviderProfileEntity,
        systemPrompt: String,
        history: List<MessageEntity>,
        userPrompt: String,
        images: List<Bitmap>,
        attachedFileName: String = "",
        attachedFileMimeType: String = "",
        attachedFileRawBase64: String = "",
    ): Flow<StreamChunk> = flow {
        val historyImagesByMsgId = collectRecentHistoryImagesByMsgId(history, maxImagesTotal = 4)
        val messagesJson = buildJsonArray {
            if (systemPrompt.isNotBlank()) {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
            }
            history.forEach { msg ->
                val role = if (msg.role == "assistant") "assistant" else "user"
                val text = buildString {
                    if (msg.attachmentFileName.isNotBlank() && msg.attachmentFileContent.isNotBlank()) {
                        append("[File: ${msg.attachmentFileName}]\n${msg.attachmentFileContent.take(3000)}\n\n")
                    }
                    append(cleanInlineImgMarkersForTextHistory(msg.content))
                    if (msg.toolCommand.isNotBlank() && msg.toolOutput.isNotBlank()) {
                        append("\n[Command Output for `${msg.toolCommand}`]:\n${msg.toolOutput.take(2500)}")
                    }
                }.trim()
                val msgImgs = if (role == "user") historyImagesByMsgId[msg.id].orEmpty() else emptyList()
                if (msgImgs.isNotEmpty()) {
                    add(buildJsonObject {
                        put("role", role)
                        put("content", buildJsonArray {
                            if (text.isNotBlank()) {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", text)
                                })
                            }
                            msgImgs.forEach { bmp ->
                                val b64 = bitmapToBase64Jpeg(bmp)
                                bmp.recycle()
                                add(buildJsonObject {
                                    put("type", "image_url")
                                    put("image_url", buildJsonObject {
                                        put("url", "data:image/jpeg;base64,$b64")
                                    })
                                })
                            }
                        })
                    })
                } else if (text.isNotEmpty()) {
                    add(buildJsonObject {
                        put("role", role)
                        put("content", text)
                    })
                }
            }
            val supportsOpenAiFile = attachedFileMimeType == "application/pdf" &&
                attachedFileRawBase64.isNotBlank() &&
                (cleanBase.contains("openai.com", ignoreCase = true) || cleanBase.contains("openrouter.ai", ignoreCase = true))
            if (images.isNotEmpty() || supportsOpenAiFile) {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", userPrompt.ifBlank { "Describe these images in detail." })
                        })
                        if (supportsOpenAiFile) {
                            add(buildJsonObject {
                                put("type", "file")
                                put("file", buildJsonObject {
                                    put("filename", attachedFileName.ifBlank { "document.pdf" })
                                    put("file_data", "data:application/pdf;base64,$attachedFileRawBase64")
                                })
                            })
                        }
                        images.forEach { bmp ->
                            val b64 = bitmapToBase64Jpeg(bmp)
                            add(buildJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject {
                                    put("url", "data:image/jpeg;base64,$b64")
                                })
                            })
                        }
                    })
                })
            } else {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                })
            }
        }

        val thinkingLvl = provider.selectedThinkingLevel.trim().lowercase()
        val isGoogleCompat = cleanBase.contains("generativelanguage.googleapis.com", ignoreCase = true)
        val isOpenRouter = cleanBase.contains("openrouter.ai", ignoreCase = true)
        val modelSupportsReasoning = discoverThinkingLevels(provider.protocol, cleanBase, provider.selectedModel).isNotEmpty()
        val payload = buildJsonObject {
            put("model", provider.selectedModel.trim())
            put("messages", messagesJson)
            put("stream", true)
            put("temperature", provider.temperature.toDouble())
            put("top_p", provider.topP.toDouble())
            put("max_tokens", provider.maxTokens.coerceIn(128, 16384))
            if (isOpenRouter && modelSupportsReasoning && thinkingLvl != "off" && thinkingLvl != "none") {
                put("include_reasoning", true)
            }
            if (thinkingLvl.isNotBlank() && thinkingLvl != "auto" && thinkingLvl != "default") {
                val mappedEffort = when (thinkingLvl) {
                    "off", "none" -> "none"
                    "minimal" -> if (isGoogleCompat) "minimal" else "low"
                    "xhigh" -> "high"
                    else -> thinkingLvl
                }
                if (isOpenRouter) {
                    put("reasoning", buildJsonObject {
                        if (mappedEffort == "none") {
                            put("exclude", true)
                            put("effort", "none")
                        } else {
                            put("effort", mappedEffort)
                        }
                    })
                } else {
                    put("reasoning_effort", mappedEffort)
                }
            }
        }.toString()

        val endpoint = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"
        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody(mediaTypeJson))
        applyAuthHeaders(reqBuilder, provider)
        reqBuilder.header("Accept", "text/event-stream")

        DevLogBuffer.add("INFO", "LlmBridge", "POST ${provider.name} -> ${provider.selectedModel}")
        val call = client.newCall(reqBuilder.build())
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    throw IllegalStateException("${provider.name} HTTP ${resp.code}: ${extractApiError(errBody)}")
                }
                val contentType = resp.header("Content-Type").orEmpty()
                if (contentType.contains("application/json", ignoreCase = true)) {
                    val bodyStr = resp.body?.string().orEmpty()
                    val parsed = runCatching { json.parseToJsonElement(bodyStr).jsonObject }.getOrNull()
                    val msgObj = parsed?.get("choices")?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                    val content = msgObj?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val reason = msgObj?.get("reasoning_content")?.jsonPrimitive?.contentOrNull
                        ?: msgObj?.get("reasoning")?.jsonPrimitive?.contentOrNull
                        ?: ""
                    if (content.isNotEmpty() || reason.isNotEmpty()) {
                        emit(StreamChunk(contentDelta = content, thoughtDelta = reason))
                    }
                    return@use
                }
                val source = resp.body?.source() ?: throw IllegalStateException("Empty response body.")
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data == "[DONE]" || data.isEmpty()) break
                    val parsed = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                    val choices = parsed["choices"]?.jsonArray ?: continue
                    val first = choices.firstOrNull()?.jsonObject ?: continue
                    val delta = first["delta"]?.jsonObject ?: first["message"]?.jsonObject ?: continue
                    val contentDelta = delta["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val detailsReason = delta["reasoning_details"]?.jsonArray
                        ?.mapNotNull { el ->
                            val o = el as? JsonObject
                            o?.get("text")?.jsonPrimitive?.contentOrNull
                                ?: o?.get("summary")?.jsonPrimitive?.contentOrNull
                        }
                        ?.joinToString("")
                        .orEmpty()
                    val reasonDelta = delta["reasoning_content"]?.jsonPrimitive?.contentOrNull
                        ?: delta["reasoning"]?.jsonPrimitive?.contentOrNull
                        ?: delta["thought"]?.jsonPrimitive?.contentOrNull
                        ?: detailsReason
                    if (contentDelta.isNotEmpty() || reasonDelta.isNotEmpty()) {
                        emit(StreamChunk(contentDelta = contentDelta, thoughtDelta = reasonDelta))
                    }
                }
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    private fun streamAnthropic(
        cleanBase: String,
        provider: ProviderProfileEntity,
        systemPrompt: String,
        history: List<MessageEntity>,
        userPrompt: String,
        images: List<Bitmap>,
    ): Flow<StreamChunk> = flow {
        val historyImagesByMsgId = collectRecentHistoryImagesByMsgId(history, maxImagesTotal = 4)
        val messagesJson = buildJsonArray {
            history.forEach { msg ->
                val role = if (msg.role == "assistant") "assistant" else "user"
                val text = buildString {
                    if (msg.attachmentFileName.isNotBlank() && msg.attachmentFileContent.isNotBlank()) {
                        append("[File: ${msg.attachmentFileName}]\n${msg.attachmentFileContent.take(3000)}\n\n")
                    }
                    append(cleanInlineImgMarkersForTextHistory(msg.content))
                }.trim()
                val msgImgs = if (role == "user") historyImagesByMsgId[msg.id].orEmpty() else emptyList()
                if (msgImgs.isNotEmpty()) {
                    add(buildJsonObject {
                        put("role", role)
                        put("content", buildJsonArray {
                            msgImgs.forEach { bmp ->
                                val b64 = bitmapToBase64Jpeg(bmp)
                                bmp.recycle()
                                add(buildJsonObject {
                                    put("type", "image")
                                    put("source", buildJsonObject {
                                        put("type", "base64")
                                        put("media_type", "image/jpeg")
                                        put("data", b64)
                                    })
                                })
                            }
                            if (text.isNotBlank()) {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", text)
                                })
                            }
                        })
                    })
                } else if (text.isNotEmpty()) {
                    add(buildJsonObject {
                        put("role", role)
                        put("content", text)
                    })
                }
            }
            if (images.isNotEmpty()) {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        images.forEach { bmp ->
                            val b64 = bitmapToBase64Jpeg(bmp)
                            add(buildJsonObject {
                                put("type", "image")
                                put("source", buildJsonObject {
                                    put("type", "base64")
                                    put("media_type", "image/jpeg")
                                    put("data", b64)
                                })
                            })
                        }
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", userPrompt.ifBlank { "Describe these images." })
                        })
                    })
                })
            } else {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                })
            }
        }

        val thinkingLvl = provider.selectedThinkingLevel.trim().lowercase()
        val anthropicBudget = when (thinkingLvl) {
            "minimal", "low" -> 1024
            "medium" -> 4096
            "high" -> 10000
            "xhigh" -> 16000
            else -> 0
        }
        val payload = buildJsonObject {
            put("model", provider.selectedModel.trim())
            val maxTok = if (anthropicBudget > 0) maxOf(provider.maxTokens.coerceIn(128, 16384), anthropicBudget + 1024) else provider.maxTokens.coerceIn(128, 8192)
            put("max_tokens", maxTok)
            put("temperature", if (anthropicBudget > 0) 1.0 else provider.temperature.toDouble())
            put("stream", true)
            if (anthropicBudget > 0) {
                put("thinking", buildJsonObject {
                    put("type", "enabled")
                    put("budget_tokens", anthropicBudget)
                })
            }
            if (systemPrompt.isNotBlank()) put("system", systemPrompt)
            put("messages", messagesJson)
        }.toString()

        val req = Request.Builder()
            .url("$cleanBase/messages")
            .post(payload.toRequestBody(mediaTypeJson))
            .header("x-api-key", provider.apiKey.trim())
            .header("anthropic-version", "2023-06-01")
            .header("Accept", "text/event-stream")
            .build()

        DevLogBuffer.add("INFO", "LlmBridge", "POST Anthropic -> ${provider.selectedModel}")
        val call = client.newCall(req)
        activeCalls.add(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    throw IllegalStateException("Anthropic HTTP ${resp.code}: ${extractApiError(errBody)}")
                }
                val source = resp.body?.source() ?: throw IllegalStateException("Empty Anthropic stream.")
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                    if (obj["type"]?.jsonPrimitive?.contentOrNull == "content_block_delta") {
                        val delta = obj["delta"]?.jsonObject ?: continue
                        val deltaType = delta["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (deltaType == "thinking_delta") {
                            val t = delta["thinking"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (t.isNotEmpty()) emit(StreamChunk(thoughtDelta = t))
                        } else {
                            val txt = delta["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (txt.isNotEmpty()) emit(StreamChunk(contentDelta = txt))
                        }
                    }
                }
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    private fun applyAuthHeaders(builder: Request.Builder, provider: ProviderProfileEntity) {
        val key = provider.apiKey.trim()
        builder.header("User-Agent", "Cel.Cellium-Android/2612.22.1")
        if (provider.protocol == "anthropic") {
            if (key.isNotEmpty()) builder.header("x-api-key", key)
            builder.header("anthropic-version", "2023-06-01")
        } else {
            if (key.isNotEmpty()) builder.header("Authorization", "Bearer $key")
            if (provider.baseUrl.contains("openrouter.ai", ignoreCase = true)) {
                builder.header("HTTP-Referer", "https://github.com/HenryJayZ/CelSuite_Cellium_Source_Code")
                builder.header("X-Title", "Cel.Cellium Android")
            }
        }
    }

    private fun extractApiError(body: String): String {
        val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val msg = parsed?.get("error")?.let { errEl ->
            (errEl as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                ?: (errEl as? JsonPrimitive)?.contentOrNull
        } ?: parsed?.get("message")?.jsonPrimitive?.contentOrNull
        return (msg ?: body).take(260).ifBlank { "Request rejected by provider" }
    }

    private fun cleanInlineImgMarkersForTextHistory(content: String): String =
        INLINE_IMG_MARKER_REGEX.replace(content) { match ->
            val name = File(match.groupValues[1].trim()).name.ifBlank { "image" }
            "[Image shown: $name]"
        }

    /**
     * Maps up to [maxImagesTotal] recent historical images to their OWN MessageEntity ID
     * (never attaching past photos onto subsequent text-only turns!). Skips SEE_ONCE_VIEWED tokens.
     */
    private fun collectRecentHistoryImagesByMsgId(
        history: List<MessageEntity>,
        maxImagesTotal: Int = 4,
    ): Map<String, List<Bitmap>> {
        if (history.isEmpty() || maxImagesTotal <= 0) return emptyMap()
        val result = LinkedHashMap<String, List<Bitmap>>()
        var remaining = maxImagesTotal
        val seenPaths = HashSet<String>()
        val window = history.takeLast(6)
        for (msg in window.asReversed()) {
            if (remaining <= 0) break
            if (msg.role != "user") continue
            val paths = msg.attachmentPath
                .split("\n")
                .map { it.trim() }
                .filter { it.isNotBlank() && it != "SEE_ONCE_VIEWED" }
            val bitmaps = ArrayList<Bitmap>()
            for (p in paths) {
                if (remaining <= 0) break
                if (seenPaths.add(p)) {
                    val f = File(p)
                    if (f.exists() && f.isFile && f.length() > 64L) {
                        val bmp = decodeScaledBitmapSafe(f, maxSide = 896)
                        if (bmp != null) {
                            bitmaps.add(bmp)
                            remaining--
                        }
                    }
                }
            }
            if (bitmaps.isNotEmpty()) {
                result[msg.id] = bitmaps
            }
        }
        return result
    }

    private fun decodeScaledBitmapSafe(file: File, maxSide: Int = 896): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return@runCatching null
        var sample = 1
        while (w / sample > maxSide * 2 || h / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    private fun bitmapToBase64Jpeg(bitmap: Bitmap): String {
        val maxSide = 1024
        val scale = minOf(maxSide.toFloat() / bitmap.width, maxSide.toFloat() / bitmap.height, 1f)
        val target = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else bitmap
        val out = ByteArrayOutputStream()
        target.compress(Bitmap.CompressFormat.JPEG, 80, out)
        if (target !== bitmap) target.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    companion object {
        private val INLINE_IMG_MARKER_REGEX = Regex("""\[\[CELLIUM_IMG:([^\]]+)]]""")
        private val VIEW_IMAGE_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[VIEW_IMAGE]([\s\S]*?)\[/VIEW_IMAGE](?:\s*```)?""",
            RegexOption.IGNORE_CASE,
        )
        private val ILLUME_BLOCK_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[(?:ILLUME_GEN|ILLUME|IMAGE_GEN|IMAGINE)]([\s\S]*?)\[/(?:ILLUME_GEN|ILLUME|IMAGE_GEN|IMAGINE)](?:\s*```)?""",
            RegexOption.IGNORE_CASE,
        )
        private val ILLUME_INLINE_REGEX = Regex(
            """\[(?:ILLUME_GEN|ILLUME|IMAGE_GEN|IMAGINE)\s*:\s*([^\]]+)]""",
            RegexOption.IGNORE_CASE,
        )
        private val ILLUME_UNCLOSED_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[(?:ILLUME_GEN|ILLUME|IMAGE_GEN)]([\s\S]+)$""",
            RegexOption.IGNORE_CASE,
        )
        private val WEB_SEARCH_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[WEB_SEARCH]([\s\S]*?)\[/WEB_SEARCH](?:\s*```)?""",
            RegexOption.IGNORE_CASE,
        )
        private val WEB_IMAGE_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[WEB_IMAGE]([\s\S]*?)\[/WEB_IMAGE](?:\s*```)?""",
            RegexOption.IGNORE_CASE,
        )

        private val CHOP_VIDEO_FRAMES_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[CHOP_VIDEO_FRAMES]\s*([\s\S]*?)\s*\[/CHOP_VIDEO_FRAMES](?:\s*```)?""",
            RegexOption.IGNORE_CASE,
        )

        data class ChopVideoFramesCall(
            val videoPath: String,
            val startSec: Double = 0.0,
            val endSec: Double = 10.0,
            val count: Int = 6,
        )

        fun extractChopVideoFramesCall(raw: String): Pair<ChopVideoFramesCall?, String> {
            val match = CHOP_VIDEO_FRAMES_REGEX.find(raw) ?: return null to raw
            val payload = match.groupValues[1].trim()
            val cleaned = raw.removeRange(match.range).trim()
            val parsed = runCatching {
                val j = Json { ignoreUnknownKeys = true; isLenient = true }
                val obj = j.parseToJsonElement(payload).jsonObject
                val path = (obj["video_path"] ?: obj["path"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val startSec = obj["start_sec"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0
                val endSec = obj["end_sec"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: (startSec + 10.0)
                val count = obj["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(1, 10) ?: 6
                if (path.isNotBlank()) ChopVideoFramesCall(path, startSec, endSec, count) else null
            }.getOrNull()
            return parsed to cleaned
        }

        /**
         * Extracts 1..[maxCount] local image paths requested by Cel via [VIEW_IMAGE]...[/VIEW_IMAGE].
         */
        fun extractViewImagePaths(raw: String, maxCount: Int = 5): Pair<List<String>, String> {
            val paths = LinkedHashSet<String>()
            val cleaned = VIEW_IMAGE_REGEX.replace(raw) { match ->
                match.groupValues[1]
                    .split("\n", ",")
                    .map { it.trim().trim('`', '"', '\'') }
                    .filter { it.isNotBlank() }
                    .forEach { p -> if (paths.size < maxCount) paths.add(p) }
                ""
            }.trim()
            return paths.toList() to cleaned
        }

        /**
         * Extracts up to [maxCount] inline [ILLUME_GEN] prompts, replacing each one in-place with
         * `[[CELLIUM_IMG_SLOT:<index>]]` so generated images render right where Cel placed them!
         */
        fun extractAllIllumeBlocks(
            assistantBodyOnly: String,
            maxCount: Int = 5,
        ): Pair<List<String>, String> {
            val prompts = mutableListOf<String>()
            var working = ILLUME_BLOCK_REGEX.replace(assistantBodyOnly) { match ->
                val p = match.groupValues[1].trim().trim('`', '"', '\'')
                if (p.isNotBlank() && prompts.size < maxCount) {
                    val idx = prompts.size
                    prompts.add(p)
                    "\n[[CELLIUM_IMG_SLOT:$idx]]\n"
                } else ""
            }
            if (prompts.size < maxCount) {
                working = ILLUME_INLINE_REGEX.replace(working) { match ->
                    val p = match.groupValues[1].trim().trim('`', '"', '\'')
                    if (p.isNotBlank() && prompts.size < maxCount) {
                        val idx = prompts.size
                        prompts.add(p)
                        "\n[[CELLIUM_IMG_SLOT:$idx]]\n"
                    } else ""
                }
            }
            if (prompts.isEmpty()) {
                ILLUME_UNCLOSED_REGEX.find(working)?.let { match ->
                    val p = match.groupValues[1].replace("```", "").trim().trim('"', '\'')
                    if (p.isNotBlank()) {
                        prompts.add(p)
                        working = working.replace(ILLUME_UNCLOSED_REGEX, "\n[[CELLIUM_IMG_SLOT:0]]\n")
                    }
                }
            }
            return prompts to working.trim()
        }

        private val WEB_SEARCH_UNCLOSED_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[WEB_SEARCH]([\s\S]+)$""",
            RegexOption.IGNORE_CASE,
        )
        private val GENERATE_IMAGE_BLOCK_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[GENERATE_IMAGE]\s*([\s\S]*?)\s*\[/GENERATE_IMAGE](?:\s*```)?""",
            RegexOption.IGNORE_CASE,
        )
        private val GENERATE_IMAGE_UNCLOSED_REGEX = Regex(
            """(?:```[a-zA-Z]*\s*)?\[GENERATE_IMAGE]([\s\S]+)$""",
            RegexOption.IGNORE_CASE,
        )

        data class GenerateImageToolCall(
            val prompt: String,
            val size: String = "",
            val editLast: Boolean = false,
            val batch: Int = 1,
            val engine: String = "",
        )

        fun extractGenerateImageCall(assistantBodyOnly: String): Pair<GenerateImageToolCall?, String> {
            val match = GENERATE_IMAGE_BLOCK_REGEX.find(assistantBodyOnly)
                ?: GENERATE_IMAGE_UNCLOSED_REGEX.find(assistantBodyOnly)
                ?: return null to assistantBodyOnly
            val rawPayload = match.groupValues[1].trim()
            val cleaned = assistantBodyOnly.removeRange(match.range).trim()
            if (rawPayload.isBlank()) return null to cleaned
            val parsed = runCatching {
                val j = Json { ignoreUnknownKeys = true; isLenient = true }
                val obj = j.parseToJsonElement(rawPayload).jsonObject
                val p = obj["prompt"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val sz = obj["size"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val editLast = obj["edit_last"]?.jsonPrimitive?.contentOrNull?.lowercase() == "true"
                val batch = obj["batch"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(1, 20) ?: 1
                val eng = (obj["engine"] ?: obj["provider"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (p.isNotBlank()) GenerateImageToolCall(p, sz, editLast, batch, eng) else null
            }.getOrNull() ?: GenerateImageToolCall(prompt = rawPayload.trim('"', '\'', '`'))
            return parsed to cleaned
        }

        fun extractWebSearchQuery(assistantBodyOnly: String): Pair<String?, String> {
            val match = WEB_SEARCH_REGEX.find(assistantBodyOnly)
            if (match != null) {
                val q = match.groupValues[1].trim().trim('`', '"', '\'')
                val cleaned = assistantBodyOnly.replace(WEB_SEARCH_REGEX, "").trim()
                return q.ifBlank { null } to cleaned
            }
            val unclosed = WEB_SEARCH_UNCLOSED_REGEX.find(assistantBodyOnly)
            if (unclosed != null) {
                val q = unclosed.groupValues[1].lineSequence().firstOrNull().orEmpty().replace("```", "").trim().trim('"', '\'')
                val cleaned = assistantBodyOnly.replace(WEB_SEARCH_UNCLOSED_REGEX, "").trim()
                return q.ifBlank { null } to cleaned
            }
            return null to assistantBodyOnly
        }

        private val SAVE_MEMORY_REGEX = Regex(
            """\[SAVE_MEMORY\]([\s\S]*?)\[/SAVE_MEMORY\]""",
            RegexOption.IGNORE_CASE,
        )
        private val SAVE_MEMORY_UNCLOSED_REGEX = Regex(
            """\[SAVE_MEMORY\]([^\[\n]{1,240})""",
            RegexOption.IGNORE_CASE,
        )

        /** Extracts short plain-text memory facts emitted by the AI and removes the tags from the visible reply. */
        fun extractSaveMemoryBlocks(assistantBodyOnly: String): Pair<List<String>, String> {
            val facts = mutableListOf<String>()
            fun cleanFact(raw: String): String = raw
                .replace(Regex("""[*_#`>]+"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trim('"', '\'', '-', '•')
                .take(160)
            var working = SAVE_MEMORY_REGEX.replace(assistantBodyOnly) { m ->
                val fact = cleanFact(m.groupValues[1])
                if (fact.length >= 3) facts.add(fact)
                ""
            }
            val unclosed = SAVE_MEMORY_UNCLOSED_REGEX.find(working)
            if (unclosed != null) {
                val fact = cleanFact(unclosed.groupValues[1])
                if (fact.length >= 3) facts.add(fact)
                working = working.removeRange(unclosed.range)
            }
            return facts.distinct() to working.replace(Regex("\n{3,}"), "\n\n").trim()
        }

        private val SHIZUKU_RUN_BLOCK_REGEX = Regex(
            """(?:```(?:shizuku|shell_tool|[a-zA-Z]*)\s*)?\[SHIZUKU_RUN][\s\S]*?\[/SHIZUKU_RUN](?:\s*```)?""",
            RegexOption.IGNORE_CASE,
        )
        private val SHIZUKU_RUN_UNCLOSED_REGEX = Regex(
            """(?:```(?:shizuku|shell_tool|[a-zA-Z]*)\s*)?\[SHIZUKU_RUN][\s\S]*$""",
            RegexOption.IGNORE_CASE,
        )

        /** Strips all raw internal tool tags (closed or unclosed/malformed) so users never see raw markup in bubbles or TTS. */
        fun sanitizeVisibleReply(raw: String): String {
            var s = CelSuite.HenryJayz.Cellium.assistant.AndroidDeviceActions.stripActionTags(raw)
            s = WEB_SEARCH_REGEX.replace(s, "")
            s = WEB_SEARCH_UNCLOSED_REGEX.replace(s, "")
            s = GENERATE_IMAGE_BLOCK_REGEX.replace(s, "")
            s = GENERATE_IMAGE_UNCLOSED_REGEX.replace(s, "")
            s = VIEW_IMAGE_REGEX.replace(s, "")
            s = CHOP_VIDEO_FRAMES_REGEX.replace(s, "")
            s = SHIZUKU_RUN_BLOCK_REGEX.replace(s, "")
            s = SHIZUKU_RUN_UNCLOSED_REGEX.replace(s, "")
            s = SAVE_MEMORY_REGEX.replace(s, "")
            s = SAVE_MEMORY_UNCLOSED_REGEX.replace(s, "")
            return s.replace(Regex("\n{3,}"), "\n\n").trim()
        }

        fun extractAllWebImageBlocks(
            assistantBodyOnly: String,
            maxCount: Int = 5,
        ): Pair<List<String>, String> {
            val queries = mutableListOf<String>()
            val working = WEB_IMAGE_REGEX.replace(assistantBodyOnly) { match ->
                val q = match.groupValues[1].trim().trim('`', '"', '\'')
                if (q.isNotBlank() && queries.size < maxCount) {
                    val idx = queries.size
                    queries.add(q)
                    "\n[[CELLIUM_WEBIMG_SLOT:$idx]]\n"
                } else ""
            }
            return queries to working.trim()
        }

        fun extractIllumePrompt(assistantBodyOnly: String): Pair<String?, String> {
            ILLUME_BLOCK_REGEX.find(assistantBodyOnly)?.let { match ->
                val prompt = match.groupValues[1].trim().trim('`', '"', '\'')
                val cleaned = assistantBodyOnly.replace(ILLUME_BLOCK_REGEX, "").trim()
                return (prompt.ifBlank { null }) to cleaned
            }
            ILLUME_INLINE_REGEX.find(assistantBodyOnly)?.let { match ->
                val prompt = match.groupValues[1].trim().trim('`', '"', '\'')
                val cleaned = assistantBodyOnly.replace(ILLUME_INLINE_REGEX, "").trim()
                return (prompt.ifBlank { null }) to cleaned
            }
            ILLUME_UNCLOSED_REGEX.find(assistantBodyOnly)?.let { match ->
                val prompt = match.groupValues[1].replace("```", "").trim().trim('"', '\'')
                val cleaned = assistantBodyOnly.replace(ILLUME_UNCLOSED_REGEX, "").trim()
                return (prompt.ifBlank { null }) to cleaned
            }
            return null to assistantBodyOnly
        }

        private val CHAT_NAME_HEADER_REGEX = Regex(
            """^\s*chat_name\s*:\s*([^\n\r]+)(?:\r?\n)?""",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Strips an inline `chat_name: <title>` header from the start of a new chat's first reply
         * (just like `mood:` is stripped) and returns Pair(extractedTitleOrNull, cleanedBody).
         */
        fun extractChatNameHeader(raw: String): Pair<String?, String> {
            val trimmed = raw.trimStart()
            val match = CHAT_NAME_HEADER_REGEX.find(trimmed) ?: return null to raw
            val title = match.groupValues[1]
                .trim()
                .trim('"', '\'', '`', '*')
                .replace(Regex("""\s+"""), " ")
                .take(48)
            val rest = trimmed.removeRange(match.range).trimStart('\n', '\r')
            return (title.ifBlank { null }) to rest
        }

        fun isRateLimitOrQuotaError(err: Throwable): Boolean {
            val msg = err.localizedMessage.orEmpty().lowercase()
            return msg.contains("http 429") ||
                msg.contains("rate limit") ||
                msg.contains("too many requests") ||
                msg.contains("resource_exhausted") ||
                msg.contains("quota") ||
                msg.contains("overloaded") ||
                msg.contains("http 529")
        }

        fun isRetryableError(err: Throwable): Boolean {
            val msg = err.localizedMessage.orEmpty().lowercase()
            return isRateLimitOrQuotaError(err) ||
                msg.contains("http 500") ||
                msg.contains("http 502") ||
                msg.contains("http 503") ||
                msg.contains("http 504") ||
                msg.contains("timeout") ||
                msg.contains("timed out") ||
                msg.contains("connection reset") ||
                msg.contains("unable to resolve host")
        }

        /**
         * Discovers supported thinking / reasoning effort levels for a given provider + model.
         * Returns an empty list if the selected model does not expose configurable reasoning levels.
         */
        fun discoverThinkingLevels(protocol: String, baseUrl: String, modelName: String): List<String> {
            val proto = protocol.lowercase()
            val url = baseUrl.lowercase()
            val m = modelName.lowercase().removePrefix("models/")
            if (m.isBlank() || proto == "on_device") return emptyList()

            // Google Gemini 2.5 / 3.x / 4.x / Argon thinking models (native or via OpenRouter/Vertex)
            if (m.contains("gemini-2.5") || m.contains("gemini-3") || m.contains("gemini-4") ||
                m.contains("argon") || m.contains("gemini-thinking") || m.contains("thinking-exp")
            ) {
                return listOf("auto", "off", "minimal", "low", "medium", "high", "xhigh")
            }

            // Anthropic Claude 3.7 / Claude 4 / Sonnet 4 / Opus 4 extended thinking
            if (proto == "anthropic" || m.contains("claude-3-7") || m.contains("claude-3.7") ||
                m.contains("claude-4") || m.contains("claude-sonnet-4") || m.contains("claude-opus-4") ||
                m.contains("claude-haiku-4")
            ) {
                return listOf("auto", "off", "low", "medium", "high")
            }

            // OpenAI o1/o3/o4/gpt-5 or OpenRouter/DeepSeek/Qwen/Grok reasoning models
            val isReasoningOpenAi = m.startsWith("o1") || m.startsWith("o3") || m.startsWith("o4") ||
                m.contains("/o1") || m.contains("/o3") || m.contains("/o4") ||
                m.contains("gpt-5") || m.contains("deepseek-r1") || m.contains("deepseek-reasoner") ||
                m.contains("qwq") || m.contains("qwen3") || m.contains("grok-3") || m.contains("grok-4") ||
                m.contains("reasoning") || m.contains("think")
            if (isReasoningOpenAi || url.contains("openai.com") && (m.contains("o1") || m.contains("o3") || m.contains("o4") || m.contains("gpt-5"))) {
                return listOf("auto", "none", "low", "medium", "high")
            }
            return emptyList()
        }
    }
}
