package org.cellium.app.assist;

import android.service.voice.VoiceInteractionService;

/**
 * Android Digital Assistant System Integration for Cellium
 * Registered with android.permission.BIND_VOICE_INTERACTION in AndroidManifest.xml.
 */
public class CelliumVoiceInteractionService extends VoiceInteractionService {
    @Override
    public void onReady() {
        super.onReady();
        // Bind to system server on boot; keeps Cellium shielded with high system priority
    }
}
