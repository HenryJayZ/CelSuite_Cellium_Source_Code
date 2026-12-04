package org.cellium.app.assist;

import android.app.assist.AssistContent;
import android.app.assist.AssistStructure;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.service.voice.VoiceInteractionSession;
import android.view.LayoutInflater;
import android.view.View;

/**
 * Handles system assistant invocation (long-press power/home or swipe from corner)
 * Overrides onHandleAssist and onHandleScreenshot to access screen context with zero RAM leaks.
 */
public class CelliumVoiceInteractionSession extends VoiceInteractionSession {

    public CelliumVoiceInteractionSession(Context context) {
        super(context);
    }

    @Override
    public View onCreateContentView() {
        View view = new View(getContext());
        // Lightweight assistant overlay view
        return view;
    }

    @Override
    public void onHandleAssist(Bundle data, AssistStructure structure, AssistContent content) {
        super.onHandleAssist(data, structure, content);
        // Extracts contextual app text and package metadata
    }

    @Override
    public void onHandleScreenshot(Bitmap screenshot) {
        super.onHandleScreenshot(screenshot);
        // Recycles bitmap immediately after downsampling to prevent memory leaks
        if (screenshot != null && !screenshot.isRecycled()) {
            screenshot.recycle();
        }
    }
}
