package org.cellium.app.plugin;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import org.json.JSONObject;

/**
 * WebView JavaScript interface for clipboard operations.
 * Exposed to JS as window.CelliumClipboard.getClipboardImage()
 */
public class CelliumClipboardPlugin {
    private static final String TAG = "CelliumClipboard";
    private final Context context;

    public CelliumClipboardPlugin(Context context) {
        this.context = context;
    }

    @JavascriptInterface
    public String getClipboardImage() {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            JSONObject res = new JSONObject();

            if (cm == null || !cm.hasPrimaryClip()) {
                res.put("hasImage", false);
                return res.toString();
            }

            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                res.put("hasImage", false);
                return res.toString();
            }

            Uri imageUri = clip.getItemAt(0).getUri();
            if (imageUri == null) {
                res.put("hasImage", false);
                return res.toString();
            }

            // Stream image bytes via 16KB buffer
            try (InputStream is = context.getContentResolver().openInputStream(imageUri);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                if (is == null) {
                    res.put("hasImage", false);
                    return res.toString();
                }
                byte[] buffer = new byte[16384];
                int len;
                while ((len = is.read(buffer)) != -1) {
                    bos.write(buffer, 0, len);
                }
                String base64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
                res.put("hasImage", true);
                res.put("dataUrl", "data:image/png;base64," + base64);
            }
            return res.toString();
        } catch (Exception e) {
            Log.e(TAG, "Failed to read clipboard image", e);
            return "{\"hasImage\":false}";
        }
    }
}
