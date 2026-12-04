package CelSuite.HenryJayz.Cellium.ui.arena

import CelSuite.HenryJayz.Cellium.ai.OnDeviceLlmEngine
import CelSuite.HenryJayz.Cellium.ai.ProviderCatalog
import CelSuite.HenryJayz.Cellium.ai.ProviderPresets
import CelSuite.HenryJayz.Cellium.ai.UniversalLlmClient
import CelSuite.HenryJayz.Cellium.avatar.MoodDetector
import CelSuite.HenryJayz.Cellium.core.CelliumPreferences
import CelSuite.HenryJayz.Cellium.core.CelliumSoundEngine
import CelSuite.HenryJayz.Cellium.core.ContextModifyConfig
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
import CelSuite.HenryJayz.Cellium.data.BuiltInPersonas
import CelSuite.HenryJayz.Cellium.data.CustomPersona
import CelSuite.HenryJayz.Cellium.data.PersonaSpec
import CelSuite.HenryJayz.Cellium.data.local.CelliumDao
import CelSuite.HenryJayz.Cellium.data.local.CustomPersonaEntity
import CelSuite.HenryJayz.Cellium.data.local.MemoryEntity
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity
import CelSuite.HenryJayz.Cellium.data.local.SessionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
    val retryStatusText: String = "",
    val nextTurnSlot: String = "A",
    val maxAutoTurns: Int = 16,
    val turnsCompleted: Int = 0,
    val errorMessage: String? = null,
)

/**
 * Multi-AI Group Chat (Arena Mode) orchestrator supporting 2 to 8 competing AIs,
 * in-place bubble editing, edit-and-resend branching, and .JSON/.MD transcript export.
 */
class ArenaController(
    private val scope: CoroutineScope,
    private val dao: CelliumDao,
    private val prefsStore: PreferencesStore,
    private val preferencesProvider: () -> CelliumPreferences,
    private val llmClient: UniversalLlmClient,
    private val onDeviceEngine: OnDeviceLlmEngine,
    private val soundEngine: CelliumSoundEngine,
    private val providersProvider: () -> List<ProviderProfileEntity>,
    private val customPersonasProvider: () -> List<CustomPersonaEntity>,
    private val memoriesProvider: () -> List<MemoryEntity>,
    private val maxAutoRetriesProvider: () -> Int = { 10 },
    private val onArenaConfigChanged: () -> Unit = {},
    private val onNotifyIfBackground: (sessionId: String, title: String, speaker: String, text: String) -> Unit,
) {
    private val _state = MutableStateFlow(ArenaUiState())
    val state: StateFlow<ArenaUiState> = _state.asStateFlow()

    private var loopJob: Job? = null
    private var sessionObserverJob: Job? = null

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

            _state.value = _state.value.copy(
                sessionId = session.id,
                participants = normalizedList,
                providerAId = first.providerId,
                modelA = first.modelName,
                personaAId = first.personaId,
                providerBId = second.providerId,
                modelB = second.modelName,
                personaBId = second.personaId,
                nextTurnSlot = normalizedList.first().slot,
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
            _state.value = st.copy(
                sessionId = id,
                participants = list,
                messages = emptyList(),
                isRunning = false,
                isPaused = false,
                activeSpeaker = "",
                streamingContent = "",
                retryStatusText = "",
                nextTurnSlot = list.first().slot,
                turnsCompleted = 0,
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

    fun editArenaMessage(message: MessageEntity, newContent: String, resendAfter: Boolean) {
        val clean = newContent.trim()
        if (clean.isEmpty()) return
        soundEngine.playClick()
        scope.launch {
            val sid = _state.value.sessionId ?: message.sessionId
            if (resendAfter) {
                stop()
            }
            dao.upsertMessage(
                message.copy(
                    content = clean,
                    tokenEstimate = ProviderPresets.estimateTokens(clean),
                )
            )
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
                appendLine("- **AI ${p.slot} · ${persona.name}** — `${p.modelName}` ($prov)")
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

    fun sendUserPromptAndRun(text: String, autoContinue: Boolean = true) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        soundEngine.playSend()
        scope.launch {
            if (_state.value.sessionId == null) ensureArenaSession()
            var tries = 0
            while (_state.value.sessionId == null && tries < 10) {
                delay(40)
                tries++
            }
            val sid = _state.value.sessionId ?: return@launch
            val existingMsgs = dao.getMessagesForSessionOnce(sid)
            val parentId = existingMsgs.lastOrNull()?.id
            val userMsg = MessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sid,
                parentId = parentId,
                role = "user",
                speakerLabel = "You",
                content = clean,
                tokenEstimate = ProviderPresets.estimateTokens(clean),
            )
            dao.upsertMessage(userMsg)
            updateArenaSessionStats(sid, clean)

            if (autoContinue && (!_state.value.isRunning || _state.value.isPaused)) {
                _state.value = _state.value.copy(isPaused = false, errorMessage = null)
                launchLoop(singleStep = false)
            }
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
            retryStatusText = "",
        )
    }

    private fun launchLoop(singleStep: Boolean) {
        loopJob?.cancel()
        loopJob = scope.launch {
            _state.value = _state.value.copy(isRunning = true, errorMessage = null, retryStatusText = "")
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
        val transcriptPrompt = buildString {
            append("You are participating in a lively ${allParticipants.size + 1}-way group chat called Cel.Cellium Arena with the Human ('You') and other AIs: $otherNames.\n")
            append("Respond directly to the latest messages in 2-4 concise, engaging sentences without prefixing your own name.\n\n")
            append("[Conversation Transcript]\n")
            allMsgs.takeLast(18).forEach { m ->
                val who = m.speakerLabel.ifBlank { if (m.role == "user") "You" else "Assistant" }
                append("$who: ${m.content}\n")
            }
            append("\nNow reply as ${myPersona.name}:")
        }

        val systemPrompt = llmClient.buildSystemPrompt(
            persona = myPersona,
            memories = memoriesProvider(),
            agentModeEnabled = false,
            shizukuConnected = false,
            contextConfig = ContextModifyConfig(
                includePersona = true,
                includeMemories = true,
                includeIllumeInstructions = false,
                includeAgentInstructions = false,
                includeMoodInstructions = false,
            ),
        )

        val maxRetries = maxAutoRetriesProvider().coerceIn(0, 15)
        var attempt = 0
        var lastError: Exception? = null
        val startMs = System.currentTimeMillis()
        val raw = StringBuilder()

        while (attempt <= maxRetries) {
            raw.clear()
            var lastEmit = 0L
            _state.value = _state.value.copy(
                activeSpeaker = slot,
                streamingContent = "",
                retryStatusText = if (attempt == 0) "" else "Retrying AI $slot ($attempt/$maxRetries)...",
            )
            try {
                val flow = if (effectiveProv.protocol == "on_device") {
                    onDeviceEngine.streamReply(systemPrompt, emptyList(), transcriptPrompt)
                } else {
                    llmClient.streamChat(effectiveProv, systemPrompt, emptyList(), transcriptPrompt, null)
                }

                flow.collect { chunk ->
                    if (chunk.contentDelta.isNotEmpty()) {
                        raw.append(chunk.contentDelta)
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 36L) {
                            lastEmit = now
                            val (_, clean) = ProviderPresets.parseThoughts(raw.toString())
                            _state.value = _state.value.copy(streamingContent = clean, retryStatusText = "")
                        }
                    }
                }
                lastError = null
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val retryable = effectiveProv.protocol != "on_device" && UniversalLlmClient.isRetryableError(e)
                if (!retryable || attempt >= maxRetries) {
                    throw e
                }
                attempt++
                val backoffMs = (1200L * attempt).coerceAtMost(6000L)
                _state.value = _state.value.copy(
                    streamingContent = "",
                    retryStatusText = "Rate limited / busy — retrying AI $slot ($attempt/$maxRetries)...",
                )
                delay(backoffMs)
            }
        }
        if (lastError != null) throw lastError

        val (thought, cleanBody) = ProviderPresets.parseThoughts(raw.toString())
        val (tagMood, strippedBody) = MoodDetector.extractInlineMoodTag(cleanBody)
        val finalText = strippedBody.ifBlank { cleanBody.ifBlank { raw.toString().trim() } }.ifBlank { "(No response)" }
        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val tokens = ProviderPresets.estimateTokens(finalText + thought)
        val tps = (tokens.toFloat() / (latency.toFloat() / 1000f)).coerceAtMost(999f)
        val cost = ProviderPresets.estimateCostUsd(effectiveProv.selectedModel, tokens, effectiveProv.requiresKey, effectiveProv.protocol)

        val msg = MessageEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            parentId = allMsgs.lastOrNull()?.id,
            role = "assistant",
            speakerLabel = speakerTag,
            content = finalText,
            thought = thought,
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
            retryStatusText = "",
        )
        dao.upsertMessage(msg)
        dao.incrementProviderUsage(effectiveProv.id)
        updateArenaSessionStats(sessionId, finalText)
        soundEngine.playRecv()
        onNotifyIfBackground(sessionId, "Cel.Cellium Arena", speakerTag, finalText)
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
