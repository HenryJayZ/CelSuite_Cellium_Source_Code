package HenryJayZ.CelSuite.Cellium.net

import HenryJayZ.CelSuite.Cellium.data.Providers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Chat completions over OkHttp with SSE streaming. One client for every provider. */
object ChatClient {

    data class ChatMsg(val role: String, val content: String, val imageB64: String? = null)

    interface Listener {
        fun onStatus(s: String)
        fun onDelta(t: String)
        fun onDone(full: String)
        fun onError(msg: String)
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private const val COPILOT_TOKEN_URL = "https://api.github.com/copilot_internal/v2/token"

    @Volatile private var copilotToken = ""
    @Volatile private var copilotExp = 0L

    /** Exchange a GitHub token for a short-lived Copilot token (cached). Null on failure. */
    @Synchronized
    fun copilotToken(githubToken: String): String? {
        val now = System.currentTimeMillis() / 1000
        if (copilotToken.isNotEmpty() && copilotExp - now > 120) return copilotToken
        if (githubToken.isBlank()) return null
        return try {
            val req = Request.Builder().url(COPILOT_TOKEN_URL)
                .header("Authorization", "token $githubToken")
                .header("Editor-Version", "vscode/1.90.0")
                .header("User-Agent", "GithubCopilot/1.192.0")
                .get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val o = JSONObject(resp.body?.string() ?: "{}")
                val tok = o.optString("token", "")
                if (tok.isBlank()) return null
                copilotToken = tok
                copilotExp = o.optLong("expires_at", 0L).takeIf { it > 0 } ?: (now + 1500)
                tok
            }
        } catch (_: Exception) {
            null
        }
    }

    fun copilotHeaders(token: String): Map<String, String> = mapOf(
        "Authorization" to "Bearer $token",
        "Editor-Version" to "vscode/1.90.0",
        "User-Agent" to "GithubCopilot/1.192.0",
        "Copilot-Integration-Id" to "vscode-chat",
        "Content-Type" to "application/json",
    )

    /**
     * GET {baseUrl}/models (OpenAI-compatible). Returns live IDs or null.
     * Runs on a background thread - hop to the UI thread in the caller.
     */
    fun fetchModels(baseUrl: String, apiKey: String, cb: (List<String>?) -> Unit) {
        Thread({
            try {
                val req = Request.Builder()
                    .url(baseUrl.trimEnd('/') + "/models")
                    .header("Authorization", "Bearer $apiKey")
                    .header("User-Agent", "Cellium/1.0")
                    .get().build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) { cb(null); return@Thread }
                    val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("data")
                    if (arr == null) { cb(null); return@Thread }
                    val out = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        var id = arr.optJSONObject(i)?.optString("id", "")?.trim() ?: ""
                        if (id.startsWith("models/")) id = id.removePrefix("models/")
                        if (id.isNotBlank() && id != "null") out.add(id)
                    }
                    cb(out.ifEmpty { null })
                }
            } catch (_: Exception) {
                cb(null)
            }
        }, "cellium-models").start()
    }

    /**
     * Stream a completion on a background thread. Callbacks arrive on that
     * same thread - hop to the UI thread in the activity.
     */
    fun complete(
        provider: String,
        model: String,
        baseUrl: String,
        apiKey: String,
        messages: List<ChatMsg>,
        system: String,
        listener: Listener,
    ) {
        Thread({
            try {
                val isCopilot = provider == "GitHub Copilot"
                val headers = if (isCopilot) {
                    val tok = copilotToken(apiKey)
                    if (tok.isNullOrBlank()) {
                        listener.onError("Could not mint a Copilot token. Save a GitHub token in Model Hub first.")
                        return@Thread
                    }
                    copilotHeaders(tok)
                } else {
                    mapOf(
                        "Authorization" to "Bearer $apiKey",
                        "Content-Type" to "application/json",
                        "User-Agent" to "Cellium/1.0",
                    )
                }
                val arr = JSONArray()
                if (system.isNotBlank()) arr.put(JSONObject().put("role", "system").put("content", system))
                for (m in messages) {
                    if (m.role == "user" && m.imageB64 != null) {
                        // OpenAI-style vision parts (Gemini / vision-capable endpoints).
                        val parts = JSONArray()
                            .put(JSONObject().put("type", "text").put("text", m.content))
                            .put(JSONObject().put("type", "image_url")
                                .put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + m.imageB64)))
                        arr.put(JSONObject().put("role", m.role).put("content", parts))
                    } else {
                        arr.put(JSONObject().put("role", m.role).put("content", m.content))
                    }
                }
                val payload = JSONObject()
                    .put("model", model)
                    .put("messages", arr)
                    .put("temperature", 0.7)
                    .put("stream", true)
                val body = payload.toString().toRequestBody("application/json".toMediaType())
                val builder = Request.Builder()
                    .url(baseUrl.trimEnd('/') + "/chat/completions")
                    .post(body)
                for ((k, v) in headers) builder.header(k, v)
                listener.onStatus("Connecting to $provider…")
                http.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val err = try { resp.body?.string()?.take(220) } catch (_: Exception) { "" }
                        listener.onError("HTTP ${resp.code}: ${err ?: resp.message}")
                        return@Thread
                    }
                    listener.onStatus("Receiving…")
                    val sb = StringBuilder()
                    var first = true
                    resp.body?.source()?.use { src ->
                        while (!src.exhausted()) {
                            val line = src.readUtf8Line()?.trim() ?: continue
                            if (line.isEmpty() || !line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data == "[DONE]") break
                            try {
                                val delta = JSONObject(data)
                                    .optJSONArray("choices")?.optJSONObject(0)
                                    ?.optJSONObject("delta")?.optString("content", "")
                                    ?: ""
                                if (delta.isNotEmpty()) {
                                    if (first) { first = false }
                                    sb.append(delta)
                                    listener.onDelta(delta)
                                }
                            } catch (_: Exception) {
                            }
                        }
                    }
                    listener.onDone(sb.toString().trim())
                }
            } catch (e: Exception) {
                listener.onError("${e.javaClass.simpleName}: ${e.message?.take(200)}")
            }
        }, "cellium-chat").start()
    }
}
