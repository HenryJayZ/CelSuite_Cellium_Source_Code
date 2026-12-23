package CelSuite.HenryJayz.Cellium.kolab

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class KaggleOAuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val username: String,
    val expiresInSeconds: Long,
)

/**
 * Kaggle's official CLI browser OAuth (PKCE, public client "kagglesdk") adapted for Android.
 * A temporary loopback listener receives the redirect on the device itself, then the code is
 * exchanged for a refresh token. No kaggle.json and no CLI are required.
 */
class KaggleOAuthClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun authorize(context: Context, timeoutMs: Long = 300_000L): Result<KaggleOAuthTokens> =
        withContext(Dispatchers.IO) {
            runCatching {
                // Kaggle's OAuth page is registered for the fixed loopback port
                // 37475 (the screenshot's http://localhost:37475). A random port
                // meant the browser's Approve redirect went nowhere. Bind the
                // fixed port on all loopback interfaces so localhost works via
                // both IPv4 and IPv6; only fall back to random if it is busy.
                val server = runCatching {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(java.net.InetSocketAddress(37475), 1)
                    }
                }.recoverCatching {
                    ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
                }.getOrThrow()
                try {
                    server.soTimeout = 2_500
                    val port = server.localPort
                    val redirectUri = "http://localhost:$port"
                    val state = randomToken(32)
                    val verifier = randomToken(64)
                    val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                    val query = buildList {
                        add("response_type=code")
                        add("client_id=kagglesdk")
                        add("redirect_uri=" + enc(redirectUri))
                        add("scope=" + enc("resources.admin:*"))
                        add("state=" + enc(state))
                        add("code_challenge=" + enc(challenge))
                        add("code_challenge_method=S256")
                        add("response_mode=query")
                    }.joinToString("&")
                    val authUrl = "https://www.kaggle.com/api/v1/oauth2/authorize?$query"

                    val launch = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    Handler(Looper.getMainLooper()).post {
                        runCatching { context.startActivity(launch) }
                    }

                    val deadline = System.currentTimeMillis() + timeoutMs
                    var code = ""
                    var returnedState = ""
                    var lastError = ""
                    while (System.currentTimeMillis() < deadline && code.isBlank()) {
                        val socket = try {
                            server.accept()
                        } catch (_: java.net.SocketTimeoutException) {
                            continue
                        }
                        socket.use { client ->
                            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                            val requestLine = reader.readLine().orEmpty()
                            val path = requestLine.split(" ").getOrNull(1).orEmpty()
                            if (path.startsWith("/favicon.ico")) {
                                writeHtml(client, 404, "Not found")
                                return@use
                            }
                            val parsed = runCatching { Uri.parse("http://localhost$path") }.getOrNull()
                            val c = parsed?.getQueryParameter("code").orEmpty()
                            val s = parsed?.getQueryParameter("state").orEmpty()
                            val err = parsed?.getQueryParameter("error_description")
                                ?: parsed?.getQueryParameter("error").orEmpty()
                            if (c.isNotBlank()) {
                                code = c
                                returnedState = s
                                writeHtml(client, 200, "Kaggle sign-in complete. You can return to Cellium.")
                            } else {
                                lastError = err.ifBlank { "Kaggle did not return an authorization code." }
                                writeHtml(client, 400, "Kaggle sign-in failed: ${lastError.take(120)}")
                            }
                        }
                        if (lastError.isNotBlank()) error(lastError)
                    }
                    if (code.isBlank()) error("Kaggle sign-in timed out. Please try again.")
                    if (returnedState != state) error("Kaggle sign-in security check failed (state mismatch).")

                    val payload = JSONObject()
                        .put("code", code)
                        .put("codeVerifier", verifier)
                        .put("grantType", "authorization_code")
                        .toString()
                    val req = Request.Builder()
                        .url("https://www.kaggle.com/api/v1/oauth2/token")
                        .header("Content-Type", "application/json")
                        .header("User-Agent", "Cel.Cellium-Android/2612.22.1")
                        .post(payload.toRequestBody(jsonMedia))
                        .build()
                    http.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            error("Kaggle token exchange HTTP ${resp.code}: ${body.take(240)}")
                        }
                        val obj = JSONObject(body)
                        val access = obj.optString("accessToken").ifBlank { obj.optString("access_token") }
                        val refresh = obj.optString("refreshToken").ifBlank { obj.optString("refresh_token") }
                        val username = obj.optString("username")
                        val expires = obj.optLong("expiresIn").let { if (it <= 0L) obj.optLong("expires_in") else it }
                            .let { if (it <= 0L) 43_200L else it }
                        if (access.isBlank() || refresh.isBlank()) {
                            error("Kaggle sign-in response was missing tokens.")
                        }
                        KaggleOAuthTokens(access, refresh, username, expires)
                    }
                } finally {
                    runCatching { server.close() }
                }
            }
        }

    private fun writeHtml(socket: java.net.Socket, status: Int, message: String) {
        runCatching {
            val html = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                "<style>body{background:#0d0718;color:#f5edff;font-family:sans-serif;display:flex;align-items:center;justify-content:center;min-height:90vh;text-align:center;padding:24px}div{max-width:420px}h2{color:#c084fc}</style>" +
                "</head><body><div><h2>Cellium × Kaggle</h2><p>$message</p></div></body></html>"
            val bytes = html.toByteArray(Charsets.UTF_8)
            val reason = if (status == 200) "OK" else "Bad Request"
            val out = socket.getOutputStream()
            out.write(("HTTP/1.1 $status $reason\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
            out.write(bytes)
            out.flush()
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
    private fun base64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun randomToken(bytes: Int): String {
        val data = ByteArray(bytes)
        SecureRandom().nextBytes(data)
        return base64Url(data)
    }
}
