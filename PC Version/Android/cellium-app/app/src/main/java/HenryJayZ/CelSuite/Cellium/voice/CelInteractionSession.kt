package HenryJayZ.CelSuite.Cellium.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import HenryJayZ.CelSuite.Cellium.ui.LiveCallActivity

class CelInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        CelInteractionSession(this)
}

/**
 * Assistant gesture / hotword → straight into a Live Call with Cel.
 * No session window of our own: the call activity IS the UI.
 */
class CelInteractionSession(ctx: Context) : VoiceInteractionSession(ctx) {

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        setUiEnabled(false)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        try {
            val i = Intent(context, LiveCallActivity::class.java)
                .putExtra(LiveCallActivity.EXTRA_FROM_ASSIST, true)
            startAssistantActivity(i)
        } catch (_: Exception) {
        }
    }

    override fun onHide() {
        super.onHide()
    }
}
