package org.cellium.app.assist;

import android.content.Intent;
import android.speech.RecognitionService;

public class CelliumRecognitionService extends RecognitionService {
    @Override
    protected void onStartListening(Intent recognizerIntent, Callback listener) {
        // Hooks into local whisper.cpp or Android native speech recognizer
    }

    @Override
    protected void onCancel(Callback listener) {}

    @Override
    protected void onStopListening(Callback listener) {}
}
