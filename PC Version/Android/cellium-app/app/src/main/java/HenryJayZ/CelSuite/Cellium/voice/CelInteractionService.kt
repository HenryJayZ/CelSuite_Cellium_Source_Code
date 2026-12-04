package HenryJayZ.CelSuite.Cellium.voice

import android.service.voice.VoiceInteractionService

/**
 * Default-assistant entry point. Kept feather-light: the system keeps the
 * selected assistant alive, so heavy work belongs in the session, not here.
 */
class CelInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
    }

    override fun onShutdown() {
        super.onShutdown()
    }
}
