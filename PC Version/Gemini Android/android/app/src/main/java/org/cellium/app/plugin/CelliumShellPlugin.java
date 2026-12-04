package org.cellium.app.plugin;

import android.util.Log;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * WebView JavaScript interface for shell command execution.
 * Exposed to JS as window.CelliumShell.execute(command, tier)
 */
public class CelliumShellPlugin {
    private static final String TAG = "CelliumShell";

    @JavascriptInterface
    public String execute(String cmd, int tier) {
        if (cmd == null || cmd.isEmpty()) {
            return "{\"stdout\":\"\",\"code\":-1,\"error\":\"Command cannot be empty\"}";
        }

        try {
            Process process;
            if (tier == 2) {
                // Shizuku Privileged Binder Execution (simulated wrapper)
                process = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            } else {
                // Tier 1: Java native ProcessBuilder to /system/bin/sh
                ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd);
                pb.redirectErrorStream(true);
                process = pb.start();
            }

            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            int exitCode = process.waitFor();

            JSONObject res = new JSONObject();
            res.put("stdout", output.toString());
            res.put("code", exitCode);
            return res.toString();
        } catch (Exception e) {
            Log.e(TAG, "Shell execution failed", e);
            return "{\"stdout\":\"\",\"code\":-1,\"error\":\"" + e.getMessage() + "\"}";
        }
    }
}
