package HenryJayZ.CelSuite.Cellium.voice

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Recognition stub. The assistant picker requires a recognition service to
 * exist and bind; live speech on-device goes through the call activity's
 * own SpeechRecognizer. Never crashes a request - answers "no match".
 */
class CelRecognitionService : RecognitionService() {

    override fun onStartListening(speechIntent: Intent?, listener: Callback?) {
        try {
            listener?.error(SpeechRecognizer.ERROR_NO_MATCH)
        } catch (_: Exception) {
        }
    }

    override fun onCancel(listener: Callback?) {
    }

    override fun onStopListening(listener: Callback?) {
        try {
            listener?.error(SpeechRecognizer.ERROR_CLIENT)
        } catch (_: Exception) {
        }
    }
}
