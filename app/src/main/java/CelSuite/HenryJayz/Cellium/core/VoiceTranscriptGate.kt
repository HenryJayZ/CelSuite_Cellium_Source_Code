package CelSuite.HenryJayz.Cellium.core

import android.content.Context
import CelSuite.HenryJayz.Cellium.ai.ProviderPresets
import CelSuite.HenryJayz.Cellium.ai.UniversalLlmClient
import CelSuite.HenryJayz.Cellium.data.local.CelliumDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Shared background-AI transcript gate for voice surfaces outside Chat/Live
 * (floating Cel overlay and voice assistant service). Uses the active provider
 * and model, fails open when the gate cannot be reached, and respects the
 * user's AI voice filter toggle.
 */
object VoiceTranscriptGate {
    suspend fun approve(
        context: Context,
        rawTranscript: String,
        recentContext: String = "",
    ): Boolean {
        val cleaned = CelliumSttEngine.sanitizeTranscript(rawTranscript).trim()
        if (cleaned.isBlank()) return false
        val prefs = PreferencesStore(context.applicationContext).preferencesFlow.first()
        if (!prefs.voiceAiFilterEnabled) return true
        if (cleaned.none { it.isLetter() }) return false
        val prov = withContext(Dispatchers.IO) {
            val dao = CelliumDatabase.getInstance(context.applicationContext).dao()
            dao.getProvider(prefs.activeProviderId)
                ?: dao.getAllProviders().firstOrNull { it.protocol != "on_device" }
                ?: ProviderPresets.defaultProfiles().firstOrNull()
        } ?: return true
        if (prov.protocol == "on_device") return true
        val verdict = withContext(Dispatchers.IO) {
            runCatching {
                UniversalLlmClient().approveVoiceTranscript(prov, cleaned, recentContext)
            }.getOrNull()
        }
        return verdict ?: true
    }
}
