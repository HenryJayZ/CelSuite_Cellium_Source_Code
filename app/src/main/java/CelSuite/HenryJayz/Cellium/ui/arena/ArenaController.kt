package CelSuite.HenryJayz.Cellium.ui.arena

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import CelSuite.HenryJayz.Cellium.ai.OnDeviceLlmEngine
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalog
import CelSuite.HenryJayz.Cellium.ai.ProviderPresets
import CelSuite.HenryJayz.Cellium.ai.UniversalLlmClient
import CelSuite.HenryJayz.Cellium.ai.WebToolsClient
import CelSuite.HenryJayz.Cellium.assistant.AndroidDeviceActions
import CelSuite.HenryJayz.Cellium.avatar.MoodDetector
import CelSuite.HenryJayz.Cellium.core.CelliumPreferences
import CelSuite.HenryJayz.Cellium.core.CelliumSoundEngine
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
import CelSuite.HenryJayz.Cellium.core.VideoProcessor
import CelSuite.HenryJayz.Cellium.data.BuiltInPersonas
import CelSuite.HenryJayz.Cellium.data.CustomPersona
import CelSuite.HenryJayz.Cellium.data.PersonaSpec
import CelSuite.HenryJayz.Cellium.data.local.CelliumDao
import CelSuite.HenryJayz.Cellium.data.local.CustomPersonaEntity
import CelSuite.HenryJayz.Cellium.data.local.MemoryEntity
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.data.local.SessionEntity
import CelSuite.HenryJayz.Cellium.shizuku.CommandAssessment
import CelSuite.HenryJayz.Cellium.shizuku.needsPrivilegedShell
import CelSuite.HenryJayz.Cellium.shizuku.CommandGuard
import CelSuite.HenryJayz.Cellium.shizuku.CommandSafetyTier
import CelSuite.HenryJayz.Cellium.shizuku.ShizukuBridge
import CelSuite.HenryJayz.Cellium.ui.chat.AttachedTextFile
import CelSuite.HenryJayz.Cellium.ui.chat.PendingAgentGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private class ArenaEmptyResponseException : Exception("Empty response")

data class ArenaParticipant(
    val slot: String, // "A", "B", "C", "D"...
    val providerId: String = ProviderPresets.ID_POLLINATIONS_FREE,
    val modelName: String = "openai-fast",
    val personaId: String = "default",
)

data class ArenaUiState(
    val sessionId: String? = null,
    val participants: List<ArenaParticipant> = listOf(
        ArenaParticipant("A", ProviderPresets.ID_POLLINATIONS_FREE, "openai-fast", "default"),
        ArenaParticipant("B", ProviderPresets.ID_POLLINATIONS_FREE, "openai-fast", "celeste"),
    ),
    val providerAId: String = ProviderPresets.ID_POLLINATIONS_FREE,
    val modelA: String = "openai-fast",
    val personaAId: String = "default",
    val providerBId: String = ProviderPresets.ID_POLLINATIONS_FREE,
    val modelB: String = "openai-fast",
    val personaBId: String = "celeste",
    val messages: List<MessageEntity> = emptyList(),
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val activeSpeaker: String = "", // "A", "B", "C"...
    val streamingContent: String = "",
    val streamingToolPills: List<String> = emptyList(),
    val streamingPreToolContent: String = "",
    val retryStatusText: String = "",
    val nextTurnSlot: String = "A",
    val maxAutoTurns: Int = 16,
    val turnsCompleted: Int = 0,
    val pendingGuard: PendingAgentGuard? = null,
    val errorMessage: String? = null,
)

/**
 * Multi-AI Group Chat (Arena Mode) orchestrator supporting 2 to 8 competing AIs,
 * full Cellium Powers (CelQuestion, AgentPlan, Web Search, Web Photo, Illume/Kaggle Images,
 * Vision VIEW_IMAGE, Video CHOP_VIDEO_FRAMES, Native Android Device Actions, Shizuku Agent Shell),
 * media/document attachments, in-place bubble editing, edit-and-resend branching, and .JSON/.MD export.
 */
class ArenaController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val dao: CelliumDao,
    private val prefsStore: PreferencesStore,
    private val preferencesProvider: () -> CelliumPreferences,
    private val llmClient: UniversalLlmClient,
    private val webTools: WebToolsClient,
    private val shizukuBridge: ShizukuBridge,
    private val onDeviceEngine: OnDeviceLlmEngine,
    private val soundEngine: CelliumSoundEngine,
    private val providersProvider: () -> List<ProviderProfileEntity>,
    private val customPersonasProvider: () -> List<CustomPersonaEntity>,
    private val memoriesProvider: () -> List<MemoryEntity>,
    private val maxAutoRetriesProvider: () -> Int = { 10 },
    private val isKaggleConfiguredProvider: () -> Boolean = { false },
    private val isShizukuConnectedProvider: () -> Boolean = { false },
    private val saveAttachmentBitmap: (Bitmap) -> String = { "" },
    private val webImagesDirProvider: () -> File = { File(appContext.filesDir, "web_images") },
    private val localWorkspaceDirProvider: () -> File = { File(appContext.filesDir, "agent_workspace") },
    private val copyImageToWorkspace: (File) -> String? = { null },
    private val loadLocalImage: suspend (String) -> Bitmap? = { null },
    private val generateImageForTurn: suspend (
        prompt: String,
        engine: String,
        size: String,
        editLast: Boolean,
        batch: Int,
        onStatus: (String) -> Unit,
    ) -> Result<String> = { _, _, _, _, _, _ -> Result.failure(IllegalStateException("Image generation unavailable")) },
    private val onArenaConfigChanged: () -> Unit = {},
    private val onNotifyIfBackground: (sessionId: String, title: String, speaker: String, text: String) -> Unit,
) {
    private val _state = MutableStateFlow(ArenaUiState())
    val state: StateFlow<ArenaUiState> = _state.asStateFlow()

    private var loopJob: Job? = null
    private var sessionObserverJob: Job? = null
    private var activeTopicMsgId: String? = null
    private var activeTopicBitmaps: List<Bitmap> = emptyList()
    private var activeTopicVideo: VideoProcessor.AttachedVideo? = null
    private var activeTopicVideoAttached: Boolean = false
    private var pendingGuardSlot: String? = null

    fun clearSessionIfMatches(deletedSessionId: String) {
        if (_state.value.sessionId == deletedSessionId) {
            stop()
            sessionObserverJob?.cancel()
            sessionObserverJob = null
            activeTopicMsgId = null
            activeTopicBitmaps = emptyList()
            activeTopicVideo = null
            activeTopicVideoAttached = false
            pendingGuardSlot = null
            _state.value = _state.value.copy(
                sessionId = null,
                messages = emptyList(),
                pendingGuard = null,
                errorMessage = null,
            )
        }
    }

    fun ensureArenaSession(existingSessionId: String? = null) {
        scope.launch {
            val prefs = preferencesProvider()
            val targetId = existingSessionId ?: _state.value.sessionId
            val existing = targetId?.let { dao.getSession(it) }
            val session = if (existing != null && existing.isArena) {
                existing
            } else {
                val id = UUID.randomUUID().toString()
                val provA = prefs.arenaProviderA.ifBlank { ProviderPresets.ID_POLLINATIONS_FREE }
                val modA = normalizePollinationsModel(provA, prefs.arenaModelA)
                val perA = prefs.arenaPersonaA.ifBlank { "default" }
                val provB = prefs.arenaProviderB.ifBlank { ProviderPresets.ID_POLLINATIONS_FREE }
                val modB = normalizePollinationsModel(provB, prefs.arenaModelB)
                val perB = prefs.arenaPersonaB.ifBlank { "celeste" }
                val initialList = listOf(
                    ArenaParticipant("A", provA, modA, perA),
                    ArenaParticipant("B", provB, modB, perB),
                )
                SessionEntity(
                    id = id,
                    title = "Arena: Multi-AI Group Chat",
                    personaId = perA,
                    providerId = provA,
                    modelName = modA,
                    isArena = true,
                    arenaProviderA = provA,
                    arenaModelA = modA,
                    arenaPersonaA = perA,
                    arenaProviderB = provB,
                    arenaModelB = modB,
                    arenaPersonaB = perB,
                    arenaParticipantsJson = encodeParticipants(initialList),
                ).also { dao.upsertSession(it) }
            }

            val resolvedProvA = session.arenaProviderA.ifBlank { prefs.arenaProviderA.ifBlank { ProviderPresets.ID_POLLINATIONS_FREE } }
            val resolvedModA = normalizePollinationsModel(resolvedProvA, session.arenaModelA.ifBlank { prefs.arenaModelA })
            val resolvedPerA = session.arenaPersonaA.ifBlank { prefs.arenaPersonaA.ifBlank { "default" } }
            val resolvedProvB = session.arenaProviderB.ifBlank { prefs.arenaProviderB.ifBlank { ProviderPresets.ID_POLLINATIONS_FREE } }
            val resolvedModB = normalizePollinationsModel(resolvedProvB, session.arenaModelB.ifBlank { prefs.arenaModelB })
            val resolvedPerB = session.arenaPersonaB.ifBlank { prefs.arenaPersonaB.ifBlank { "celeste" } }

            val decoded = decodeParticipants(session.arenaParticipantsJson).ifEmpty {
                listOf(
                    ArenaParticipant("A", resolvedProvA, resolvedModA, resolvedPerA),
                    ArenaParticipant("B", resolvedProvB, resolvedModB, resolvedPerB),
                )
            }
            val normalizedList = decoded.map { p ->
                p.copy(modelName = normalizePollinationsModel(p.providerId, p.modelName))
            }
            val first = normalizedList.getOrNull(0) ?: ArenaParticipant("A", resolvedProvA, resolvedModA, resolvedPerA)
            val second = normalizedList.getOrNull(1) ?: ArenaParticipant("B", resolvedProvB, resolvedModB, resolvedPerB)

            val isSwitchingSession = _state.value.sessionId != null && _state.value.sessionId != session.id
            if (isSwitchingSession) {
                loopJob?.cancel()
                loopJob = null
                activeTopicMsgId = null
                activeTopicBitmaps = emptyList()
                activeTopicVideo = null
                activeTopicVideoAttached = false
                pendingGuardSlot = null
            }
            val nextSlotPreserved = if (!isSwitchingSession && normalizedList.any { it.slot == _state.value.nextTurnSlot }) {
                _state.value.nextTurnSlot
            } else {
                normalizedList.first().slot
            }

            _state.value = _state.value.copy(
                sessionId = session.id,
                participants = normalizedList,
                providerAId = first.providerId,
                modelA = first.modelName,
                personaAId = first.personaId,
                providerBId = second.providerId,
                modelB = second.modelName,
                personaBId = second.personaId,
                messages = if (isSwitchingSession) emptyList() else _state.value.messages,
                isRunning = if (isSwitchingSession) false else _state.value.isRunning,
                isPaused = if (isSwitchingSession) false else _state.value.isPaused,
                activeSpeaker = if (isSwitchingSession) "" else _state.value.activeSpeaker,
                streamingContent = if (isSwitchingSession) "" else _state.value.streamingContent,
                streamingToolPills = if (isSwitchingSession) emptyList() else _state.value.streamingToolPills,
                streamingPreToolContent = if (isSwitchingSession) "" else _state.value.streamingPreToolContent,
                retryStatusText = if (isSwitchingSession) "" else _state.value.retryStatusText,
                nextTurnSlot = nextSlotPreserved,
                turnsCompleted = if (isSwitchingSession) 0 else _state.value.turnsCompleted,
                pendingGuard = if (isSwitchingSession) null else _state.value.pendingGuard,
                errorMessage = if (isSwitchingSession) null else _state.value.errorMessage,
            )
            observeMessages(session.id)
        }
    }

    private fun normalizePollinationsModel(providerId: String, rawModel: String): String {
        val clean = rawModel.trim()
        if (providerId == ProviderPresets.ID_POLLINATIONS_FREE || providerId.isBlank()) {
            if (clean.isBlank() || clean.equals("openai", ignoreCase = true) || clean.equals("mistral", ignoreCase = true)) {
                return "openai-fast"
            }
        }
        return clean
    }

    fun startFreshArena() {
        stop()
        scope.launch {
            val st = _state.value
            val id = UUID.randomUUID().toString()
            val list = st.participants.ifEmpty {
                listOf(
                    ArenaParticipant("A", st.providerAId, st.modelA, st.personaAId),
                    ArenaParticipant("B", st.providerBId, st.modelB, st.personaBId),
                )
            }
            val first = list[0]
            val second = list.getOrElse(1) { first }
            val session = SessionEntity(
                id = id,
                title = "Arena: ${list.size}-AI Group Chat",
                personaId = first.personaId,
                providerId = first.providerId,
                modelName = first.modelName,
                isArena = true,
                arenaProviderA = first.providerId,
                arenaModelA = first.modelName,
                arenaPersonaA = first.personaId,
                arenaProviderB = second.providerId,
                arenaModelB = second.modelName,
                arenaPersonaB = second.personaId,
                arenaParticipantsJson = encodeParticipants(list),
            )
            dao.upsertSession(session)
            activeTopicMsgId = null
            activeTopicBitmaps = emptyList()
            activeTopicVideo = null
            activeTopicVideoAttached = false
            pendingGuardSlot = null
            _state.value = st.copy(
                sessionId = id,
                participants = list,
                messages = emptyList(),
                isRunning = false,
                isPaused = false,
                activeSpeaker = "",
                streamingContent = "",
                streamingToolPills = emptyList(),
                streamingPreToolContent = "",
                retryStatusText = "",
                nextTurnSlot = list.first().slot,
                turnsCompleted = 0,
                pendingGuard = null,
                errorMessage = null,
            )
            observeMessages(id)
        }
    }

    fun addParticipant() {
        val st = _state.value
        if (st.participants.size >= 8) return
        soundEngine.playPop()
        val usedLetters = st.participants.map { it.slot }.toSet()
        val nextLetter = ('A'..'H').firstOrNull { it.toString() !in usedLetters }?.toString()
            ?: (st.participants.size + 1).toString()
        val builtInIds = BuiltInPersonas.ALL.map { it.id }
        val nextPersonaId = builtInIds[st.participants.size % builtInIds.size]
        val baseProv = st.participants.lastOrNull()
        val added = ArenaParticipant(
            slot = nextLetter,
            providerId = baseProv?.providerId ?: ProviderPresets.ID_POLLINATIONS_FREE,
            modelName = baseProv?.modelName ?: "openai-fast",
            personaId = nextPersonaId,
        )
        val updated = st.participants + added
        _state.value = st.copy(participants = updated)
        persistArenaConfig()
    }

    fun removeParticipant(slot: String) {
        val st = _state.value
        if (st.participants.size <= 2) return
        soundEngine.playClick()
        val updated = st.participants.filterNot { it.slot == slot }
        if (updated.size < 2) return
        val nextSlot = if (st.nextTurnSlot == slot) updated.first().slot else st.nextTurnSlot
        val first = updated[0]
        val second = updated[1]
        _state.value = st.copy(
            participants = updated,
            providerAId = first.providerId,
            modelA = first.modelName,
            personaAId = first.personaId,
            providerBId = second.providerId,
            modelB = second.modelName,
            personaBId = second.personaId,
            nextTurnSlot = nextSlot,
        )
        persistArenaConfig()
    }

    fun updateParticipant(slot: String, providerId: String, model: String, personaId: String) {
        val st = _state.value
        val updated = st.participants.map { p ->
            if (p.slot == slot) p.copy(providerId = providerId, modelName = model, personaId = personaId)
            else p
        }
        val first = updated.getOrNull(0)
        val second = updated.getOrNull(1)
        _state.value = st.copy(
            participants = updated,
            providerAId = first?.providerId ?: st.providerAId,
            modelA = first?.modelName ?: st.modelA,
            personaAId = first?.personaId ?: st.personaAId,
            providerBId = second?.providerId ?: st.providerBId,
            modelB = second?.modelName ?: st.modelB,
            personaBId = second?.personaId ?: st.personaBId,
        )
        persistArenaConfig()
    }

    fun moveParticipant(slot: String, targetIndex: Int) {
        val st = _state.value
        val currentIndex = st.participants.indexOfFirst { it.slot == slot }
        if (currentIndex < 0) return
        val clampedTarget = targetIndex.coerceIn(0, st.participants.lastIndex)
        if (currentIndex == clampedTarget) return
        soundEngine.playClick()
        val reordered = st.participants.toMutableList().apply {
            val item = removeAt(currentIndex)
            add(clampedTarget, item)
        }
        val first = reordered.getOrNull(0)
        val second = reordered.getOrNull(1)
        // Reordering immediately makes the new #1 the next speaker so STEP /
        // Resume always starts with the order the user sees.
        val validNext = reordered.firstOrNull()?.slot ?: st.nextTurnSlot
        _state.value = st.copy(
            participants = reordered,
            providerAId = first?.providerId ?: st.providerAId,
            modelA = first?.modelName ?: st.modelA,
            personaAId = first?.personaId ?: st.personaAId,
            providerBId = second?.providerId ?: st.providerBId,
            modelB = second?.modelName ?: st.modelB,
            personaBId = second?.personaId ?: st.personaBId,
            nextTurnSlot = validNext,
        )
        persistArenaConfig()
    }

    fun setNextTurnSlot(slot: String) {
        val st = _state.value
        if (st.participants.none { it.slot == slot }) return
        soundEngine.playClick()
        _state.value = st.copy(
            nextTurnSlot = slot,
            errorMessage = null,
        )
    }

    fun updateSlotA(providerId: String, model: String, personaId: String) {
        val slot = _state.value.participants.getOrNull(0)?.slot ?: "A"
        updateParticipant(slot, providerId, model, personaId)
    }

    fun updateSlotB(providerId: String, model: String, personaId: String) {
        val slot = _state.value.participants.getOrNull(1)?.slot ?: "B"
        updateParticipant(slot, providerId, model, personaId)
    }

    private fun observeMessages(sessionId: String) {
        sessionObserverJob?.cancel()
        sessionObserverJob = scope.launch {
            dao.observeMessagesForSession(sessionId).collect { list ->
                _state.value = _state.value.copy(messages = list)
            }
        }
    }

    private fun persistArenaConfig() {
        val st = _state.value
        val first = st.participants.getOrNull(0)
        val second = st.participants.getOrNull(1)
        scope.launch {
            prefsStore.updateArenaDefaults(
                providerA = first?.providerId ?: st.providerAId,
                modelA = first?.modelName ?: st.modelA,
                personaA = first?.personaId ?: st.personaAId,
                providerB = second?.providerId ?: st.providerBId,
                modelB = second?.modelName ?: st.modelB,
                personaB = second?.personaId ?: st.personaBId,
            )
            val sid = st.sessionId
            if (sid != null) {
                val existing = dao.getSession(sid)
                if (existing != null) {
                    dao.upsertSession(
                        existing.copy(
                            arenaProviderA = first?.providerId ?: st.providerAId,
                            arenaModelA = first?.modelName ?: st.modelA,
                            arenaPersonaA = first?.personaId ?: st.personaAId,
                            arenaProviderB = second?.providerId ?: st.providerBId,
                            arenaModelB = second?.modelName ?: st.modelB,
                            arenaPersonaB = second?.personaId ?: st.personaBId,
                            arenaParticipantsJson = encodeParticipants(st.participants),
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    )
                }
            }
            onArenaConfigChanged()
        }
    }

    fun editArenaMessage(
        message: MessageEntity,
        newContent: String,
        resendAfter: Boolean,
        newThought: String = message.thought,
        updatedAttachmentPath: String = message.attachmentPath,
        keepFile: Boolean = true,
    ) {
        val clean = newContent.trim()
        val cleanThought = newThought.trim()
        val cleanAttachPaths = updatedAttachmentPath.trim()
        val keepFileName = if (keepFile) message.attachmentFileName else ""
        val keepFileContent = if (keepFile) message.attachmentFileContent else ""
        if (clean.isEmpty() && cleanThought.isEmpty() && cleanAttachPaths.isEmpty() && keepFileName.isEmpty()) return
        soundEngine.playClick()
        scope.launch {
            val sid = _state.value.sessionId ?: message.sessionId
            if (resendAfter) {
                stop()
            }
            dao.upsertMessage(
                message.copy(
                    content = clean,
                    thought = cleanThought,
                    attachmentPath = cleanAttachPaths,
                    attachmentFileName = keepFileName,
                    attachmentFileContent = keepFileContent,
                    tokenEstimate = ProviderPresets.estimateTokens(clean + cleanThought),
                )
            )
            if (activeTopicMsgId == message.id) {
                activeTopicBitmaps = if (cleanAttachPaths.isBlank()) {
                    emptyList()
                } else {
                    withContext(Dispatchers.IO) {
                        cleanAttachPaths.lines().mapNotNull { path ->
                            val f = File(path.trim())
                            if (path.isNotBlank() && path != "SEE_ONCE_VIEWED" && f.exists()) {
                                runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                            } else null
                        }
                    }
                }
                if (!keepFile) {
                    activeTopicVideo = null
                    activeTopicVideoAttached = false
                }
            }
            if (resendAfter) {
                val all = dao.getMessagesForSessionOnce(sid)
                val targetIndex = all.indexOfFirst { it.id == message.id }
                if (targetIndex >= 0 && targetIndex < all.lastIndex) {
                    val toDelete = all.subList(targetIndex + 1, all.size)
                    toDelete.forEach { dao.deleteMessage(it.id) }
                }
                val participants = _state.value.participants
                val nextSlot = if (message.role == "user") {
                    participants.firstOrNull()?.slot ?: "A"
                } else {
                    val speakerSlot = Regex("""^AI\s+([A-Z0-9]+)""").find(message.speakerLabel)?.groupValues?.getOrNull(1)
                    val idx = participants.indexOfFirst { it.slot == speakerSlot }
                    if (idx >= 0) participants[(idx + 1) % participants.size].slot
                    else participants.firstOrNull()?.slot ?: "A"
                }
                _state.value = _state.value.copy(
                    nextTurnSlot = nextSlot,
                    isPaused = false,
                    errorMessage = null,
                )
                updateArenaSessionStats(sid, clean)
                launchLoop(singleStep = false)
            } else {
                updateArenaSessionStats(sid, clean)
            }
        }
    }

    fun deleteArenaMessage(message: MessageEntity) {
        soundEngine.playClick()
        scope.launch {
            dao.deleteMessage(message.id)
            if (activeTopicMsgId == message.id) {
                activeTopicMsgId = null
                activeTopicBitmaps = emptyList()
                activeTopicVideo = null
                activeTopicVideoAttached = false
            }
            _state.value = _state.value.copy(
                messages = _state.value.messages.filterNot { it.id == message.id },
                errorMessage = null,
            )
        }
    }

    fun exportArenaJson(): String {
        val st = _state.value
        val root = JSONObject()
        root.put("format", "cellium_arena_v2")
        root.put("exportedAtMs", System.currentTimeMillis())
        root.put("sessionId", st.sessionId.orEmpty())
        val partArr = JSONArray()
        st.participants.forEach { p ->
            partArr.put(
                JSONObject().apply {
                    put("slot", p.slot)
                    put("providerId", p.providerId)
                    put("modelName", p.modelName)
                    put("personaId", p.personaId)
                    put("personaName", resolvePersona(p.personaId).name)
                }
            )
        }
        root.put("participants", partArr)
        val msgArr = JSONArray()
        st.messages.forEach { m ->
            msgArr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("role", m.role)
                    put("speaker", m.speakerLabel.ifBlank { if (m.role == "user") "You" else "AI" })
                    put("provider", m.providerName)
                    put("model", m.modelName)
                    put("content", m.content)
                    if (m.thought.isNotBlank()) put("thought", m.thought)
                    put("createdAtMs", m.createdAtMs)
                }
            )
        }
        root.put("messages", msgArr)
        return root.toString(2)
    }

    fun exportArenaMarkdown(): String {
        val st = _state.value
        return buildString {
            appendLine("# Cel.Cellium Arena Transcript")
            appendLine()
            appendLine("## Participants (${st.participants.size} AIs)")
            st.participants.forEach { p ->
                val persona = resolvePersona(p.personaId)
                val prov = providersProvider().firstOrNull { it.id == p.providerId }?.name
                    ?: ProviderCatalog.byId(p.providerId)?.name ?: p.providerId
                appendLine("- **AI ${p.slot} · ${persona.name}** - `${p.modelName}` ($prov)")
            }
            appendLine()
            appendLine("## Conversation")
            appendLine()
            st.messages.forEach { m ->
                val speaker = m.speakerLabel.ifBlank { if (m.role == "user") "You" else "AI" }
                val modelSuffix = if (m.role != "user" && m.modelName.isNotBlank()) " _(${m.modelName})_" else ""
                appendLine("### $speaker$modelSuffix")
                appendLine()
                appendLine(m.content)
                appendLine()
            }
        }
    }

    fun sendUserPromptAndRun(
        text: String,
        autoContinue: Boolean = true,
        attachmentBitmaps: List<Bitmap> = emptyList(),
        attachedFile: AttachedTextFile? = null,
        seeOnceFlags: List<Boolean> = emptyList(),
        attachedVideo: VideoProcessor.AttachedVideo? = null,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() && attachmentBitmaps.isEmpty() && attachedFile == null && attachedVideo == null) return
        soundEngine.playSend()
        scope.launch {
            if (_state.value.sessionId == null) ensureArenaSession()
            var tries = 0
            while (_state.value.sessionId == null && tries < 10) {
                delay(40)
                tries++
            }
            val sid = _state.value.sessionId ?: return@launch

            val prefsNow = preferencesProvider()
            val nonSeeOncePaths = mutableListOf<String>()
            val savedPaths = withContext(Dispatchers.IO) {
                buildList {
                    attachmentBitmaps.forEachIndexed { idx, bmp ->
                        if (seeOnceFlags.getOrNull(idx) == true) {
                            add("SEE_ONCE_VIEWED")
                        } else {
                            val p = saveAttachmentBitmap(bmp)
                            if (p.isNotBlank()) {
                                add(p)
                                nonSeeOncePaths.add(p)
                            }
                        }
                    }
                }
            }
            val workspaceCopiedPaths = if (prefsNow.agentModeEnabled && nonSeeOncePaths.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    nonSeeOncePaths.mapNotNull { copyImageToWorkspace(File(it)) }
                }
            } else emptyList()
            val displayContent = clean.ifBlank {
                when {
                    attachedVideo != null -> "Analyze attached video: ${attachedVideo.fileName} (${attachedVideo.formattedDuration()})"
                    attachedFile != null -> "Analyze attached file: ${attachedFile.fileName}"
                    attachmentBitmaps.size > 1 -> "[Attached ${attachmentBitmaps.size} Images]"
                    else -> "[Attached Image]"
                }
            }
            val videoContextText = attachedVideo?.let { v ->
                buildString {
                    appendLine("[Video Attached: ${v.fileName} | Duration: ${v.formattedDuration()} | Resolution: ${v.width}x${v.height} | Path: ${v.localPath}]")
                    if (v.transcript.isNotBlank()) {
                        appendLine("Audio Transcript:")
                        appendLine(v.transcript)
                    } else if (v.transcriptNote.isNotBlank()) {
                        appendLine("Audio Note: ${v.transcriptNote}")
                    }
                }.trim()
            }.orEmpty()
            val agentImageNote = if (workspaceCopiedPaths.isNotEmpty()) {
                "\n\n[Agent Mode Note: Attached image(s) saved in project workspace: ${workspaceCopiedPaths.joinToString(", ")}]"
            } else ""
            val mergedFileContent = when {
                attachedFile != null && videoContextText.isNotBlank() -> "$videoContextText\n\n${attachedFile.content}$agentImageNote".trim()
                attachedFile != null -> "${attachedFile.content}$agentImageNote".trim()
                videoContextText.isNotBlank() -> "$videoContextText$agentImageNote".trim()
                else -> agentImageNote.trim()
            }
            val mergedFileName = attachedFile?.fileName
                ?: attachedVideo?.let { "Video: ${it.fileName} (${it.formattedDuration()})" }
                ?: ""

            val existingMsgs = dao.getMessagesForSessionOnce(sid)
            val parentId = existingMsgs.lastOrNull()?.id
            val userMsgId = UUID.randomUUID().toString()
            val userMsg = MessageEntity(
                id = userMsgId,
                sessionId = sid,
                parentId = parentId,
                role = "user",
                speakerLabel = "You",
                content = displayContent,
                attachmentPath = savedPaths.joinToString("\n"),
                attachmentFileName = mergedFileName,
                attachmentFileContent = mergedFileContent,
                tokenEstimate = ProviderPresets.estimateTokens(displayContent + mergedFileContent.take(2000)),
            )
            val bitmapsForTurn = buildList {
                if (attachedVideo != null) addAll(attachedVideo.overviewFrames)
                addAll(attachmentBitmaps)
            }
            activeTopicMsgId = userMsgId
            activeTopicBitmaps = bitmapsForTurn
            activeTopicVideo = attachedVideo
            activeTopicVideoAttached = attachedVideo != null

            dao.upsertMessage(userMsg)
            updateArenaSessionStats(sid, displayContent)

            if (autoContinue && (!_state.value.isRunning || _state.value.isPaused)) {
                _state.value = _state.value.copy(isPaused = false, pendingGuard = null, errorMessage = null)
                launchLoop(singleStep = false)
            }
        }
    }

    fun approvePendingArenaCommand(editedCommand: String) {
        val pending = _state.value.pendingGuard ?: return
        val reassessment = CommandGuard.assess(editedCommand)
        if (reassessment.tier == CommandSafetyTier.BLOCKED) {
            _state.value = _state.value.copy(
                pendingGuard = pending.copy(assessment = reassessment),
                errorMessage = reassessment.reason,
            )
            return
        }
        val targetSlot = pendingGuardSlot
        pendingGuardSlot = null
        _state.value = _state.value.copy(pendingGuard = null, errorMessage = null)
        soundEngine.playPop()
        scope.launch {
            val shizukuReady = isShizukuConnectedProvider() || shizukuBridge.isConnected()
            val privileged = needsPrivilegedShell(reassessment.command)
            val useShizuku = shizukuReady || privileged
            val runnerName = if (useShizuku) "Shizuku" else "Local Shell"
            val res = withContext(Dispatchers.IO) {
                if (useShizuku) {
                    if (!shizukuReady) {
                        Result.failure(IllegalStateException("This command needs Shizuku. Connect it in Settings → Shizuku."))
                    } else {
                        shizukuBridge.runCommand(reassessment.command, timeoutSec = 20)
                    }
                } else {
                    shizukuBridge.runLocalShellCommand(reassessment.command, localWorkspaceDirProvider(), timeoutSec = 20)
                }
            }
            val output = res.getOrElse { "Error: ${it.localizedMessage}" }
            dao.upsertMessage(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = pending.sessionId,
                    parentId = pending.sourceMessageId,
                    role = "tool",
                    content = "$runnerName executed `${reassessment.command}`.",
                    toolCommand = reassessment.command,
                    toolOutput = output.take(8000),
                    toolStatus = "approved",
                    providerName = runnerName,
                )
            )
            if (!targetSlot.isNullOrBlank()) {
                _state.value = _state.value.copy(nextTurnSlot = targetSlot, isPaused = false)
            } else {
                _state.value = _state.value.copy(isPaused = false)
            }
            launchLoop(singleStep = false)
        }
    }

    fun denyPendingArenaCommand() {
        val pending = _state.value.pendingGuard ?: return
        pendingGuardSlot = null
        _state.value = _state.value.copy(pendingGuard = null, errorMessage = null)
        soundEngine.playClick()
        scope.launch {
            val status = if (pending.assessment.tier == CommandSafetyTier.BLOCKED) "blocked" else "denied"
            dao.upsertMessage(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = pending.sessionId,
                    parentId = pending.sourceMessageId,
                    role = "tool",
                    content = if (status == "blocked") "Command blocked by Command Guard." else "Command denied by user.",
                    toolCommand = pending.assessment.command,
                    toolOutput = pending.assessment.reason,
                    toolStatus = status,
                )
            )
        }
    }

    fun pause() {
        soundEngine.playClick()
        _state.value = _state.value.copy(isPaused = true)
    }

    fun resume() {
        soundEngine.playClick()
        _state.value = _state.value.copy(isPaused = false, errorMessage = null)
        if (!_state.value.isRunning) {
            launchLoop(singleStep = false)
        }
    }

    fun stepOnce() {
        if (_state.value.isRunning && !_state.value.isPaused) return
        soundEngine.playClick()
        _state.value = _state.value.copy(isPaused = false, errorMessage = null)
        launchLoop(singleStep = true)
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        llmClient.cancelActiveRequests()
        _state.value = _state.value.copy(
            isRunning = false,
            isPaused = false,
            activeSpeaker = "",
            streamingContent = "",
            streamingToolPills = emptyList(),
            streamingPreToolContent = "",
            retryStatusText = "",
        )
    }

    private fun launchLoop(singleStep: Boolean) {
        loopJob?.cancel()
        loopJob = scope.launch {
            _state.value = _state.value.copy(
                isRunning = true,
                errorMessage = null,
                retryStatusText = "",
                streamingToolPills = emptyList(),
                streamingPreToolContent = "",
            )
            try {
                var stepsDone = 0
                val maxSteps = if (singleStep) 1 else _state.value.maxAutoTurns
                while (stepsDone < maxSteps) {
                    while (_state.value.isPaused) {
                        delay(200)
                    }
                    val sid = _state.value.sessionId ?: break
                    val participants = _state.value.participants
                    if (participants.isEmpty()) break
                    val currentIdx = participants.indexOfFirst { it.slot == _state.value.nextTurnSlot }.let {
                        if (it >= 0) it else 0
                    }
                    val activeParticipant = participants[currentIdx]
                    runSingleArenaTurn(sid, activeParticipant, participants)
                    val refreshedList = _state.value.participants.ifEmpty { participants }
                    val refreshedIdx = refreshedList.indexOfFirst { it.slot == activeParticipant.slot }.let {
                        if (it >= 0) it else 0
                    }
                    val nextSlot = refreshedList[(refreshedIdx + 1) % refreshedList.size].slot
                    _state.value = _state.value.copy(
                        nextTurnSlot = nextSlot,
                        turnsCompleted = _state.value.turnsCompleted + 1,
                    )
                    stepsDone++
                    if (!singleStep && stepsDone < maxSteps) {
                        delay(650)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DevLogBuffer.add("ERROR", "Arena", e.localizedMessage ?: "Arena turn error")
                _state.value = _state.value.copy(errorMessage = e.localizedMessage ?: "Arena turn failed.")
            } finally {
                _state.value = _state.value.copy(
                    isRunning = false,
                    activeSpeaker = "",
                    streamingContent = "",
                    streamingToolPills = emptyList(),
                    streamingPreToolContent = "",
                    retryStatusText = "",
                )
            }
        }
    }

    private suspend fun runSingleArenaTurn(
        sessionId: String,
        participant: ArenaParticipant,
        allParticipants: List<ArenaParticipant>,
    ) {
        val slot = participant.slot
        val prefs = preferencesProvider()
        val ctxCfg = prefs.contextModify
        val baseProv = providersProvider().firstOrNull { it.id == participant.providerId }
            ?: ProviderCatalog.byId(participant.providerId)?.toEntity()
            ?: ProviderPresets.defaultProfiles().first()
        val effectiveProv = baseProv.copy(selectedModel = participant.modelName.ifBlank { baseProv.selectedModel })

        val myPersona = resolvePersona(participant.personaId)
        val otherNames = allParticipants
            .filter { it.slot != slot }
            .joinToString(", ") { other -> "AI ${other.slot} (${resolvePersona(other.personaId).name})" }
        val speakerTag = "AI $slot · ${myPersona.name}"

        val allMsgs = dao.getMessagesForSessionOnce(sessionId)
        val latestUserMsg = allMsgs.lastOrNull { it.role == "user" }
        val bitmapsForTurn: List<Bitmap> = when {
            latestUserMsg != null && latestUserMsg.id == activeTopicMsgId && activeTopicBitmaps.isNotEmpty() -> {
                activeTopicBitmaps
            }
            latestUserMsg != null && latestUserMsg.attachmentPath.isNotBlank() && allMsgs.lastOrNull()?.role == "user" -> {
                withContext(Dispatchers.IO) {
                    latestUserMsg.attachmentPath.lines().mapNotNull { path ->
                        val f = File(path.trim())
                        if (path.isNotBlank() && path != "SEE_ONCE_VIEWED" && f.exists()) {
                            runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                        } else null
                    }
                }
            }
            else -> emptyList()
        }

        val transcriptPrompt = buildString {
            append("You are participating in a lively ${allParticipants.size + 1}-way group chat called Cel.Cellium Arena with the Human ('You') and other AIs: $otherNames.\n")
            append("Respond directly to the latest messages in 2-4 concise, engaging sentences without prefixing your own name. Whenever helpful or natural, you may use your Cellium Powers ([CelQuestion], [AGENT_PLAN], [WEB_SEARCH], [WEB_IMAGE], [GENERATE_IMAGE], [ILLUME_GEN], [DEVICE_ACTION]).\n\n")
            append("[Conversation Transcript]\n")
            allMsgs.takeLast(18).forEach { m ->
                val who = m.speakerLabel.ifBlank { if (m.role == "user") "You" else if (m.role == "tool") "Tool Output" else "Assistant" }
                append("$who: ${m.content}")
                if (m.attachmentFileName.isNotBlank()) {
                    append("\n[Attached File (${m.attachmentFileName})]:\n${m.attachmentFileContent.take(3500)}")
                } else if (m.attachmentFileContent.isNotBlank()) {
                    append("\n${m.attachmentFileContent.take(1200)}")
                }
                if (m.toolCommand.isNotBlank() && m.toolOutput.isNotBlank()) {
                    append("\n[Shell Result for `${m.toolCommand}`]:\n${m.toolOutput.take(2500)}")
                }
                append("\n")
            }
            append("\nNow reply as ${myPersona.name}:")
        }

        val systemPrompt = llmClient.buildSystemPrompt(
            persona = myPersona,
            memories = memoriesProvider(),
            agentModeEnabled = prefs.agentModeEnabled && ctxCfg.includeAgentInstructions,
            shizukuConnected = isShizukuConnectedProvider(),
            agentWorkspacePath = prefs.agentWorkspacePath,
            moodMethod = "inline_tag",
            contextConfig = ctxCfg,
            includeDeviceActions = true,
            imageGenEnabled = prefs.imageGenEnabled,
            kaggleConfigured = isKaggleConfiguredProvider(),
            imagineAskEngineInChat = prefs.imagineAskEngineInChat,
            defaultImagineProvider = prefs.imagineProvider,
            hasVideoAttached = activeTopicVideoAttached,
        )

        val rawRetry = maxAutoRetriesProvider()
        val isUnlimited = effectiveProv.protocol != "on_device" && rawRetry < 0
        val maxRetries = if (isUnlimited) Int.MAX_VALUE else rawRetry.coerceIn(0, 999)
        val startMs = System.currentTimeMillis()
        val raw = StringBuilder()

        suspend fun streamArenaPass(passPrompt: String, passBitmaps: List<Bitmap>) {
            var attempt = 0
            var lastError: Exception? = null
            while (isUnlimited || attempt <= maxRetries) {
                raw.clear()
                var lastEmit = 0L
                val retryMaxLabel = if (isUnlimited) "unlimited" else maxRetries.toString()
                _state.value = _state.value.copy(
                    activeSpeaker = slot,
                    streamingContent = "",
                    retryStatusText = if (attempt == 0) "" else "Retrying AI $slot ($attempt/$retryMaxLabel)...",
                )
                try {
                    val flow = if (effectiveProv.protocol == "on_device") {
                        onDeviceEngine.streamReply(systemPrompt, emptyList(), passPrompt)
                    } else {
                        llmClient.streamChat(
                            provider = effectiveProv,
                            systemPrompt = systemPrompt,
                            history = emptyList(),
                            userPrompt = passPrompt,
                            imageBitmaps = passBitmaps,
                        )
                    }

                    flow.collect { chunk ->
                        if (chunk.contentDelta.isNotEmpty()) {
                            raw.append(chunk.contentDelta)
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 36L) {
                                lastEmit = now
                                val (_, clean) = ProviderPresets.parseThoughts(raw.toString())
                                val (_, cleanNoMood) = MoodDetector.extractInlineMoodTag(clean)
                                _state.value = _state.value.copy(streamingContent = cleanNoMood, retryStatusText = "")
                            }
                        }
                    }
                    val assembled = raw.toString().trim()
                    val (_, withoutThought) = ProviderPresets.parseThoughts(assembled)
                    val (_, visibleRaw) = MoodDetector.extractInlineMoodTag(withoutThought)
                    val visible = visibleRaw.trim()
                    if (assembled.isBlank() || visible.equals("(No response)", ignoreCase = true)) {
                        throw ArenaEmptyResponseException()
                    }
                    lastError = null
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    val emptyResponse = e is ArenaEmptyResponseException
                    val retryable = effectiveProv.protocol != "on_device" && (UniversalLlmClient.isRetryableError(e) || emptyResponse)
                    if (!retryable || (!isUnlimited && attempt >= maxRetries)) {
                        if (emptyResponse) {
                            lastError = null
                            break
                        }
                        throw e
                    }
                    attempt++
                    val backoffMs = (1200L * attempt).coerceAtMost(6000L)
                    _state.value = _state.value.copy(
                        streamingContent = "",
                        retryStatusText = if (emptyResponse) "Empty response - retrying AI $slot ($attempt/$retryMaxLabel)..." else "Rate limited / busy - retrying AI $slot ($attempt/$retryMaxLabel)...",
                    )
                    delay(backoffMs)
                }
            }
            if (lastError != null) throw lastError
        }

        streamArenaPass(transcriptPrompt, bitmapsForTurn)

        var parsedThoughtAndBody = ProviderPresets.parseThoughts(raw.toString())
        var parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
        var thought = parsedThoughtAndBody.first
        var tagMood = parsedMoodAndBody.first
        var finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { raw.toString().trim() } }

        val preToolParts = mutableListOf<String>()
        val toolPillLabels = mutableListOf<String>()
        fun publishLiveToolMeta() {
            _state.value = _state.value.copy(
                streamingToolPills = toolPillLabels.toList(),
                streamingPreToolContent = preToolParts.joinToString("\n\n"),
            )
        }

        // 1. Keyless Web Search ([WEB_SEARCH], up to 2 rounds)
        var webRound = 0
        val accumulatedWebBlocks = StringBuilder()
        while (webRound < 2) {
            val (searchQuery, proseBeforeWeb) = UniversalLlmClient.extractWebSearchQuery(finalBody)
            if (searchQuery.isNullOrBlank()) break
            webRound++
            if (proseBeforeWeb.isNotBlank()) preToolParts.add(proseBeforeWeb.trim())
            val pillIdx = toolPillLabels.size
            toolPillLabels.add("Searching web: \"$searchQuery\"")
            publishLiveToolMeta()
            _state.value = _state.value.copy(retryStatusText = "AI $slot searching web: \"$searchQuery\"...")
            val searchRes = webTools.searchWeb(searchQuery, maxResults = 6)
            if (pillIdx < toolPillLabels.size) {
                toolPillLabels[pillIdx] = "Searched web: \"$searchQuery\""
                publishLiveToolMeta()
            }
            val searchBlock = searchRes.fold(
                onSuccess = { items ->
                    if (items.isEmpty()) "No web search results found for \"$searchQuery\"."
                    else buildString {
                        append("[Live Web Search Results for \"$searchQuery\"]\n")
                        items.forEachIndexed { idx, r ->
                            append("${idx + 1}. ${r.title}\nURL: ${r.url}\nSnippet: ${r.snippet}\n\n")
                        }
                    }
                },
                onFailure = { "Web search failed for \"$searchQuery\": ${it.localizedMessage}" },
            )
            accumulatedWebBlocks.append(searchBlock).append("\n")
            val groundedPrompt = buildString {
                append(transcriptPrompt)
                append("\n\n")
                append(accumulatedWebBlocks.toString())
                append("Use these live web results naturally. Do NOT emit another [WEB_SEARCH] unless essential.")
            }
            streamArenaPass(groundedPrompt, emptyList())
            parsedThoughtAndBody = ProviderPresets.parseThoughts(raw.toString())
            parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
            thought = listOf(thought, parsedThoughtAndBody.first).filter { it.isNotBlank() }.joinToString("\n\n")
            tagMood = parsedMoodAndBody.first ?: tagMood
            finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { raw.toString().trim() } }
        }
        finalBody = UniversalLlmClient.extractWebSearchQuery(finalBody).second

        // 1b. Multi-Image Local Inspection ([VIEW_IMAGE], up to 2 rounds, 5 images per round)
        var viewRound = 0
        while (viewRound < 2 && effectiveProv.protocol != "on_device") {
            val (imgPaths, bodyWithoutViewTags) = UniversalLlmClient.extractViewImagePaths(finalBody, maxCount = 5)
            if (imgPaths.isEmpty()) break
            viewRound++
            if (bodyWithoutViewTags.isNotBlank()) preToolParts.add(bodyWithoutViewTags.trim())
            val viewPillIdx = toolPillLabels.size
            toolPillLabels.add("Inspecting ${imgPaths.size} local image(s)")
            publishLiveToolMeta()
            _state.value = _state.value.copy(retryStatusText = "AI $slot inspecting ${imgPaths.size} image(s)...")
            val loaded = mutableListOf<Pair<String, Bitmap>>()
            val missing = mutableListOf<String>()
            for (rawPath in imgPaths) {
                val bmp = withContext(Dispatchers.IO) { loadLocalImage(rawPath) }
                if (bmp != null) loaded.add(rawPath to bmp) else missing.add(rawPath)
            }
            if (loaded.isEmpty()) {
                finalBody = bodyWithoutViewTags
                break
            }
            if (viewPillIdx < toolPillLabels.size) {
                toolPillLabels[viewPillIdx] = "Inspected ${loaded.size} local image(s)"
                publishLiveToolMeta()
            }
            val inspectPrompt = buildString {
                append(transcriptPrompt)
                append("\n\n[Visual Image Inspection Loaded]\n")
                loaded.forEachIndexed { idx, (p, _) -> append("${idx + 1}. $p\n") }
                if (missing.isNotEmpty()) append("Missing/unreadable paths: ${missing.joinToString(", ")}\n")
                append("Inspect these images directly and reply naturally. Do NOT emit [VIEW_IMAGE] again for these loaded images.")
            }
            streamArenaPass(inspectPrompt, loaded.map { it.second })
            parsedThoughtAndBody = ProviderPresets.parseThoughts(raw.toString())
            parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
            thought = listOf(thought, parsedThoughtAndBody.first).filter { it.isNotBlank() }.joinToString("\n\n")
            tagMood = parsedMoodAndBody.first ?: tagMood
            finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { raw.toString().trim() } }
        }
        finalBody = UniversalLlmClient.extractViewImagePaths(finalBody, maxCount = 5).second

        // 1c. Video Frame Chopping ([CHOP_VIDEO_FRAMES], up to 2 rounds)
        var chopRound = 0
        while (chopRound < 2 && effectiveProv.protocol != "on_device") {
            val (chopCall, bodyWithoutChop) = UniversalLlmClient.extractChopVideoFramesCall(finalBody)
            if (chopCall == null) break
            chopRound++
            if (bodyWithoutChop.isNotBlank()) preToolParts.add(bodyWithoutChop.trim())
            val resolvedVideoPath = chopCall.videoPath.ifBlank { activeTopicVideo?.localPath.orEmpty() }
            val chopPillIdx = toolPillLabels.size
            toolPillLabels.add("Chopping video (${chopCall.startSec.toInt()}s-${chopCall.endSec.toInt()}s)")
            publishLiveToolMeta()
            _state.value = _state.value.copy(retryStatusText = "AI $slot extracting video frames...")
            val choppedFrames = VideoProcessor.extractFramesInRange(
                videoPath = resolvedVideoPath,
                startSec = chopCall.startSec,
                endSec = chopCall.endSec,
                count = chopCall.count,
            )
            if (choppedFrames.isEmpty()) {
                finalBody = bodyWithoutChop
                break
            }
            if (chopPillIdx < toolPillLabels.size) {
                toolPillLabels[chopPillIdx] = "Chopped ${choppedFrames.size} video frames"
                publishLiveToolMeta()
            }
            val chopPrompt = buildString {
                append(transcriptPrompt)
                append("\n\n[Video Frame Inspection Result]\n")
                append("Attached are ${choppedFrames.size} sequential frames from ${chopCall.startSec}s to ${chopCall.endSec}s of $resolvedVideoPath.\n")
                append("Inspect these detailed frames and reply naturally. Do NOT repeat [CHOP_VIDEO_FRAMES] for this range.")
            }
            streamArenaPass(chopPrompt, choppedFrames)
            parsedThoughtAndBody = ProviderPresets.parseThoughts(raw.toString())
            parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
            thought = listOf(thought, parsedThoughtAndBody.first).filter { it.isNotBlank() }.joinToString("\n\n")
            tagMood = parsedMoodAndBody.first ?: tagMood
            finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { raw.toString().trim() } }
        }
        finalBody = UniversalLlmClient.extractChopVideoFramesCall(finalBody).second

        // 2. Native Android Device Actions ([DEVICE_ACTION], up to 2 rounds)
        var actionRound = 0
        val accumulatedActionBlocks = StringBuilder()
        while (actionRound < 2) {
            val actionPayloads = AndroidDeviceActions.extractActionPayloads(finalBody)
            if (actionPayloads.isEmpty()) break
            actionRound++
            val proseBeforeAction = AndroidDeviceActions.stripActionTags(finalBody).trim()
            if (proseBeforeAction.isNotBlank()) preToolParts.add(proseBeforeAction)
            val actPillIdx = toolPillLabels.size
            toolPillLabels.add("Running Android action")
            publishLiveToolMeta()
            _state.value = _state.value.copy(retryStatusText = "AI $slot running Android action...")
            val actionSummaryNames = mutableListOf<String>()
            for (payload in actionPayloads.take(3)) {
                val res = AndroidDeviceActions.executePayload(appContext, payload, webTools, shizukuBridge)
                actionSummaryNames.add(res.action)
                accumulatedActionBlocks.append("[Device Action Result (${res.action}): ${if (res.success) "OK" else "FAILED"}] ${res.output}\n")
            }
            if (actPillIdx < toolPillLabels.size) {
                toolPillLabels[actPillIdx] = "Ran ${actionSummaryNames.joinToString(", ").ifBlank { "Android action" }}"
                publishLiveToolMeta()
            }
            val groundedPrompt = buildString {
                append(transcriptPrompt)
                append("\n\n")
                append(accumulatedActionBlocks.toString())
                append("Use the device action results above naturally. Do NOT repeat the same [DEVICE_ACTION].")
            }
            streamArenaPass(groundedPrompt, emptyList())
            parsedThoughtAndBody = ProviderPresets.parseThoughts(raw.toString())
            parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
            thought = listOf(thought, parsedThoughtAndBody.first).filter { it.isNotBlank() }.joinToString("\n\n")
            tagMood = parsedMoodAndBody.first ?: tagMood
            finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { raw.toString().trim() } }
        }
        finalBody = AndroidDeviceActions.stripActionTags(finalBody)

        // 3. Inline Image Generation ([GENERATE_IMAGE] / [ILLUME_GEN]) & Keyless Web Photos ([WEB_IMAGE])
        if (prefs.imageGenEnabled) {
            val (genImgCall, bodyAfterGenTag) = UniversalLlmClient.extractGenerateImageCall(finalBody)
            if (genImgCall != null) {
                val marker = "[[CELLIUM_IMG_LOADING:Generating: ${genImgCall.prompt.take(44)}]]"
                finalBody = if (bodyAfterGenTag.isNotBlank()) "$bodyAfterGenTag\n\n$marker" else marker
                toolPillLabels.add("Generating image")
                publishLiveToolMeta()
                _state.value = _state.value.copy(
                    streamingContent = finalBody,
                    retryStatusText = "AI $slot generating image...",
                )
                val genRes = generateImageForTurn(
                    genImgCall.prompt,
                    genImgCall.engine,
                    genImgCall.size,
                    genImgCall.editLast,
                    genImgCall.batch,
                ) { status ->
                    _state.value = _state.value.copy(retryStatusText = status)
                }
                genRes.onSuccess { localPath ->
                    if (prefs.agentModeEnabled) copyImageToWorkspace(File(localPath))
                    finalBody = finalBody.replace(marker, "[[CELLIUM_IMG:$localPath]]")
                }.onFailure { err ->
                    finalBody = finalBody.replace(marker, "*(Image generation failed: ${err.localizedMessage})*")
                }
                _state.value = _state.value.copy(streamingContent = finalBody)
            }
        }

        val (illumePrompts, bodyWithIllumeSlots) = if (prefs.imageGenEnabled) {
            UniversalLlmClient.extractAllIllumeBlocks(finalBody, maxCount = 3)
        } else {
            emptyList<String>() to finalBody
        }
        val (webImgQueries, bodyWithAllSlots) = UniversalLlmClient.extractAllWebImageBlocks(bodyWithIllumeSlots, maxCount = 3)
        if (illumePrompts.isNotEmpty() || webImgQueries.isNotEmpty()) {
            var workingBody = bodyWithAllSlots
            illumePrompts.forEachIndexed { idx, p ->
                workingBody = workingBody.replace(
                    "[[CELLIUM_IMG_SLOT:$idx]]",
                    "[[CELLIUM_IMG_LOADING:Illume #${idx + 1}: ${p.take(44)}]]",
                )
            }
            webImgQueries.forEachIndexed { idx, q ->
                workingBody = workingBody.replace(
                    "[[CELLIUM_WEBIMG_SLOT:$idx]]",
                    "[[CELLIUM_IMG_LOADING:Web Photo #${idx + 1}: ${q.take(44)}]]",
                )
            }
            finalBody = workingBody
            _state.value = _state.value.copy(streamingContent = finalBody)

            illumePrompts.forEachIndexed { idx, imgPrompt ->
                val loadingMarker = "[[CELLIUM_IMG_LOADING:Illume #${idx + 1}: ${imgPrompt.take(44)}]]"
                val res = generateImageForTurn(imgPrompt, prefs.imagineProvider, "", false, 1) { status ->
                    _state.value = _state.value.copy(retryStatusText = status)
                }
                res.onSuccess { localPath ->
                    if (prefs.agentModeEnabled) copyImageToWorkspace(File(localPath))
                    finalBody = finalBody.replace(loadingMarker, "[[CELLIUM_IMG:$localPath]]")
                }.onFailure { err ->
                    finalBody = finalBody.replace(loadingMarker, "*(Illume #${idx + 1} failed: ${err.localizedMessage})*")
                }
                _state.value = _state.value.copy(streamingContent = finalBody)
            }

            val webDir = webImagesDirProvider()
            webImgQueries.forEachIndexed { idx, q ->
                val loadingMarker = "[[CELLIUM_IMG_LOADING:Web Photo #${idx + 1}: ${q.take(44)}]]"
                _state.value = _state.value.copy(retryStatusText = "Searching stock photo: $q...")
                val imgSearch = webTools.searchWebImages(q, maxResults = 3)
                var downloadedPath: String? = null
                for (hit in imgSearch.getOrNull().orEmpty()) {
                    val file = webTools.downloadImageToFile(hit.imageUrl, webDir, filePrefix = "web_photo").getOrNull()
                    if (file != null && file.exists()) {
                        downloadedPath = file.absolutePath
                        if (prefs.agentModeEnabled) copyImageToWorkspace(file)
                        break
                    }
                }
                finalBody = if (!downloadedPath.isNullOrBlank()) {
                    finalBody.replace(loadingMarker, "[[CELLIUM_IMG:$downloadedPath]]")
                } else {
                    finalBody.replace(loadingMarker, "*(No stock photo found for \"$q\")*")
                }
                _state.value = _state.value.copy(streamingContent = finalBody)
            }
        }

        // 4. Agent Mode Shell Commands ([SHIZUKU_RUN] with Command Guard + auto-run support)
        var pendingApprovalAssessment: CommandAssessment? = null
        val executedAutoToolEntities = mutableListOf<MessageEntity>()
        if (prefs.agentModeEnabled) {
            var shellRound = 0
            val accumulatedShellBlocks = StringBuilder()
            while (shellRound < 2) {
                val extractedCmd = CommandGuard.extractAgentCommand(finalBody)
                if (extractedCmd.isNullOrBlank()) break
                val assessment = CommandGuard.assess(extractedCmd)
                if (prefs.agentAutoApproveSafe && assessment.tier != CommandSafetyTier.BLOCKED) {
                    shellRound++
                    val proseBeforeShell = finalBody
                        .replace(Regex("""\[SHIZUKU_RUN][\s\S]*?\[/SHIZUKU_RUN]""", RegexOption.IGNORE_CASE), "")
                        .trim()
                    if (proseBeforeShell.isNotBlank()) preToolParts.add(proseBeforeShell)
                    val shellPillIdx = toolPillLabels.size
                    toolPillLabels.add("Running ${assessment.command.take(38)}")
                    publishLiveToolMeta()
                    val shizukuOk = isShizukuConnectedProvider() || shizukuBridge.isConnected()
                    val privileged = needsPrivilegedShell(assessment.command)
                    val useShizuku = shizukuOk || privileged
                    val runnerName = if (useShizuku) "Shizuku" else "Local Shell"
                    _state.value = _state.value.copy(retryStatusText = "AI $slot running $runnerName command...")
                    val res = withContext(Dispatchers.IO) {
                        if (useShizuku) {
                            if (!shizukuOk) {
                                Result.failure(IllegalStateException("This command needs Shizuku. Connect it in Settings → Shizuku."))
                            } else {
                                shizukuBridge.runCommand(assessment.command, timeoutSec = 20)
                            }
                        } else {
                            shizukuBridge.runLocalShellCommand(assessment.command, localWorkspaceDirProvider(), timeoutSec = 20)
                        }
                    }
                    val output = res.getOrElse { "Error: ${it.localizedMessage}" }
                    if (shellPillIdx < toolPillLabels.size) {
                        toolPillLabels[shellPillIdx] = "Ran ${assessment.command.take(40)}"
                        publishLiveToolMeta()
                    }
                    executedAutoToolEntities.add(
                        MessageEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = sessionId,
                            parentId = allMsgs.lastOrNull()?.id,
                            role = "tool",
                            speakerLabel = speakerTag,
                            content = "$runnerName executed `${assessment.command}`.",
                            toolCommand = assessment.command,
                            toolOutput = output.take(8000),
                            toolStatus = "approved",
                            providerName = runnerName,
                        )
                    )
                    accumulatedShellBlocks.append("[$runnerName Output for `${assessment.command}`]:\n${output.take(3000)}\n")
                    val followPrompt = buildString {
                        append(transcriptPrompt)
                        append("\n\n")
                        append(accumulatedShellBlocks.toString())
                        append("Summarize the command output concisely and reply naturally. Do NOT emit another [SHIZUKU_RUN] unless strictly necessary.")
                    }
                    streamArenaPass(followPrompt, emptyList())
                    parsedThoughtAndBody = ProviderPresets.parseThoughts(raw.toString())
                    parsedMoodAndBody = MoodDetector.extractInlineMoodTag(parsedThoughtAndBody.second)
                    thought = listOf(thought, parsedThoughtAndBody.first).filter { it.isNotBlank() }.joinToString("\n\n")
                    tagMood = parsedMoodAndBody.first ?: tagMood
                    finalBody = parsedMoodAndBody.second.ifBlank { parsedThoughtAndBody.second.ifBlank { raw.toString().trim() } }
                } else {
                    toolPillLabels.add("Command awaiting approval: ${assessment.command.take(34)}")
                    pendingApprovalAssessment = assessment
                    break
                }
            }
        }

        finalBody = UniversalLlmClient.sanitizeVisibleReply(finalBody)
        val encodedPillsJson = if (toolPillLabels.isNotEmpty()) JSONArray(toolPillLabels).toString() else ""
        val mergedPreTool = preToolParts.joinToString("\n\n").trim()

        val finalText = finalBody.ifBlank {
            if (pendingApprovalAssessment != null) "Waiting for command approval: `${pendingApprovalAssessment.command}`"
            else "(No response)"
        }
        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val tokens = ProviderPresets.estimateTokens(finalText + thought + mergedPreTool)
        val tps = (tokens.toFloat() / (latency.toFloat() / 1000f)).coerceAtMost(999f)
        val cost = ProviderPresets.estimateCostUsd(effectiveProv.selectedModel, tokens, effectiveProv.requiresKey, effectiveProv.protocol)

        val assistantMsgId = UUID.randomUUID().toString()
        val msg = MessageEntity(
            id = assistantMsgId,
            sessionId = sessionId,
            parentId = allMsgs.lastOrNull()?.id,
            role = "assistant",
            speakerLabel = speakerTag,
            content = finalText,
            thought = thought,
            preToolContent = mergedPreTool,
            toolPillsJson = encodedPillsJson,
            mood = tagMood ?: MoodDetector.detectMood(finalText),
            providerName = effectiveProv.name,
            modelName = effectiveProv.selectedModel,
            tokenEstimate = tokens,
            latencyMs = latency,
            tokensPerSec = tps,
            estimatedCostUsd = cost,
        )

        _state.value = _state.value.copy(
            activeSpeaker = "",
            streamingContent = "",
            streamingToolPills = emptyList(),
            streamingPreToolContent = "",
            retryStatusText = "",
        )
        executedAutoToolEntities.forEach { dao.upsertMessage(it) }
        dao.upsertMessage(msg)
        dao.incrementProviderUsage(effectiveProv.id)
        updateArenaSessionStats(sessionId, finalText)
        soundEngine.playRecv()
        onNotifyIfBackground(sessionId, "Cel.Cellium Arena", speakerTag, finalText)

        if (pendingApprovalAssessment != null) {
            pendingGuardSlot = slot
            _state.value = _state.value.copy(
                isPaused = true,
                pendingGuard = PendingAgentGuard(sessionId, assistantMsgId, pendingApprovalAssessment),
            )
        }
    }

    private suspend fun updateArenaSessionStats(sessionId: String, preview: String) {
        val sess = dao.getSession(sessionId) ?: return
        val msgs = dao.getMessagesForSessionOnce(sessionId)
        val title = if (sess.title.startsWith("Arena:") && sess.title.endsWith("Group Chat") && msgs.size <= 2) {
            "Arena: ${preview.replace("\n", " ").take(36)}"
        } else sess.title
        dao.upsertSession(
            sess.copy(
                title = title,
                messageCount = msgs.size,
                tokenCount = msgs.sumOf { it.tokenEstimate },
                lastMessagePreview = preview.take(140),
                updatedAtMs = System.currentTimeMillis(),
            )
        )
    }

    private fun resolvePersona(id: String): PersonaSpec {
        val custom = customPersonasProvider().map {
            CustomPersona(
                id = it.id,
                name = it.name,
                emoji = it.iconKey,
                tagline = it.tagline,
                systemPrompt = it.systemPrompt,
                accentHex = it.accentHex,
            )
        }
        return BuiltInPersonas.resolve(id, custom)
    }

    private fun encodeParticipants(list: List<ArenaParticipant>): String {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("slot", p.slot)
                    put("providerId", p.providerId)
                    put("modelName", p.modelName)
                    put("personaId", p.personaId)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeParticipants(raw: String): List<ArenaParticipant> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val slot = o.optString("slot").ifBlank { ('A' + i).toString() }
                    val prov = o.optString("providerId").ifBlank { ProviderPresets.ID_POLLINATIONS_FREE }
                    val model = o.optString("modelName").ifBlank { "openai-fast" }
                    val persona = o.optString("personaId").ifBlank { "default" }
                    add(ArenaParticipant(slot, prov, model, persona))
                }
            }
        }.getOrDefault(emptyList())
    }
}
