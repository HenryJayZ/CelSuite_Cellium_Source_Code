package CelSuite.HenryJayz.Cellium.kolab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class KolabException(message: String) : Exception(message)

data class KolabKernel(
    val id: Long = 0L,
    val title: String = "Kcolab Box",
    val version: Int = 0,
    val lastRun: String = "",
)

data class KolabSession(
    val status: String = "UNKNOWN",
    val sessionId: Long = 0L,
    val failure: String = "",
)

data class KolabQuota(
    val gpuUsedHours: Double? = null,
    val gpuTotalHours: Double? = null,
    val tpuUsedHours: Double? = null,
    val tpuTotalHours: Double? = null,
    val refreshAt: String = "",
)

/**
 * The small slice of Kaggle's session RPC that Kolab needs.
 *
 * Kaggle rejects legacy username+key on these endpoints; the phone keeps the
 * OAuth refresh token from KCT and mints short-lived access tokens here.
 */
class KolabKaggleClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    private val streamHttp = http.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    suspend fun mintAccessToken(refreshToken: String): String = withContext(Dispatchers.IO) {
        if (refreshToken.isBlank()) throw KolabException("Kaggle sign-in is missing.")
        val payload = JSONObject()
            .put("refreshToken", refreshToken)
            .put("apiVersion", "API_VERSION_V1")
            .put("expirationDuration", "43200s")
        val body = postJson("", "users.AccountService", "GenerateAccessToken", payload)
        body.optString("token").ifBlank {
            throw KolabException("Kaggle returned no access token.")
        }
    }

    suspend fun quota(token: String): KolabQuota = withContext(Dispatchers.IO) {
        val body = postJson(token, KERNELS, "GetAcceleratorQuotaStatistics", JSONObject())
        val gpu = body.optJSONObject("gpuQuota")
        val tpu = body.optJSONObject("tpuQuota")
        KolabQuota(
            gpuUsedHours = hours(gpu?.opt("timeUsed")),
            gpuTotalHours = hours(gpu?.opt("totalTimeAllowed")),
            tpuUsedHours = hours(tpu?.opt("timeUsed")),
            tpuTotalHours = hours(tpu?.opt("totalTimeAllowed")),
            refreshAt = body.optString("quotaRefreshTime"),
        )
    }

    suspend fun kernel(token: String, slug: String): KolabKernel = withContext(Dispatchers.IO) {
        val (user, kernelSlug) = splitSlug(slug)
        val payload = JSONObject().put("userName", user).put("kernelSlug", kernelSlug)
        val body = postJson(token, KERNELS, "GetKernel", payload)
        val meta = body.optJSONObject("metadata") ?: body
        KolabKernel(
            id = meta.optLong("id"),
            title = meta.optString("title").ifBlank { "Kcolab Box" },
            version = meta.optInt("currentVersionNumber"),
            lastRun = meta.optString("lastRunTime"),
        )
    }

    suspend fun saveKernel(
        token: String,
        slug: String,
        title: String,
        source: String,
        machineShape: String,
        timeoutSeconds: Int,
        kernelId: Long,
        run: Boolean = true,
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("slug", slug.trim().trim('/'))
            .put("newTitle", title)
            .put("text", source)
            .put("language", "python")
            .put("kernelType", "script")
            .put("isPrivate", true)
            .put("enableInternet", true)
            .put("kernelExecutionType", if (run) "SAVE_AND_RUN_ALL" else "QUICK_SAVE")
            .put("sessionTimeoutSeconds", timeoutSeconds.coerceIn(600, 43_200))
            .put("kernelDataSources", JSONArray())
            .put("datasetDataSources", JSONArray())
        if (machineShape.isNotBlank()) payload.put("machineShape", machineShape)
        if (kernelId > 0) payload.put("id", kernelId)
        postJson(token, KERNELS, "SaveKernel", payload, readSeconds = 240)
    }

    suspend fun currentVersion(token: String, slug: String): Int =
        kernel(token, slug).version

    suspend fun session(token: String, slug: String, version: String = ""): KolabSession =
        withContext(Dispatchers.IO) {
            val (user, kernelSlug) = splitSlug(slug)
            val payload = JSONObject().put("userName", user).put("kernelSlug", kernelSlug)
            if (version.isNotBlank()) payload.put("versionLabel", version)
            val body = postJson(token, KERNELS, "GetKernelSessionStatus", payload)
            KolabSession(
                status = body.optString("status").ifBlank { "UNKNOWN" }.uppercase(),
                sessionId = body.optLong("kernelSessionId"),
                failure = body.optString("failureMessage"),
            )
        }

    suspend fun cancelSession(token: String, sessionId: Long): Unit = withContext(Dispatchers.IO) {
        if (sessionId <= 0L) throw KolabException("Kaggle did not expose a session id to stop.")
        postJson(
            token,
            KERNELS,
            "CancelKernelSession",
            JSONObject().put("kernelSessionId", sessionId),
        )
        Unit
    }

    suspend fun findSessionId(token: String, slug: String, version: String): Long {
        var found = 0L
        val matcher = Regex("""KOLAB_SESSION\s+id=(\d+)""")
        runCatching {
            streamLogs(token, slug, version, idleSeconds = 8) { line ->
                val match = matcher.find(line)
                if (match != null) {
                    found = match.groupValues[1].toLongOrNull() ?: 0L
                    true
                } else {
                    false
                }
            }
        }
        return found
    }

    /**
     * Read Kaggle's SSE log stream until [onLine] returns true or the stream ends.
     * Kaggle stalls eventually; callers can poll status again after this returns.
     */
    suspend fun streamLogs(
        token: String,
        slug: String,
        version: String,
        idleSeconds: Int = 30,
        onLine: (String) -> Boolean,
    ): Unit = withContext(Dispatchers.IO) {
        val (user, kernelSlug) = splitSlug(slug)
        val payload = JSONObject()
            .put("userName", user)
            .put("kernelSlug", kernelSlug)
            .put("waitForLogsUrlSeconds", idleSeconds.coerceIn(1, 300))
        if (version.isNotBlank()) payload.put("versionLabel", version)
        val request = Request.Builder()
            .url("$BASE/$KERNELS/GetKernelSessionLogsStream")
            .header("Authorization", "Bearer $token")
            .post(payload.toString().toRequestBody(JSON))
            .build()
        streamHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty().take(300)
                throw KolabException("Kaggle logs ${response.code}: $detail")
            }
            val body = response.body ?: return@withContext
            val contentType = response.header("Content-Type").orEmpty()
            if (contentType.contains("text/event-stream")) {
                val source = body.source()
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.substring(5).trim()
                    if (data == "END_OF_LOG") return@withContext
                    if (data.isBlank()) continue
                    if (onLine(logText(data))) return@withContext
                }
            } else {
                val text = body.string()
                val array = runCatching { JSONArray(text) }.getOrNull()
                if (array != null) {
                    for (index in 0 until array.length()) {
                        if (onLine(logText(array.optString(index)))) return@withContext
                    }
                } else {
                    onLine(text)
                }
            }
        }
    }

    private fun postJson(
        token: String,
        service: String,
        method: String,
        payload: JSONObject,
        readSeconds: Long = 90,
    ): JSONObject {
        val client = if (readSeconds == 90L) http else http.newBuilder()
            .readTimeout(readSeconds, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(if (service.isBlank()) "$BASE/users.AccountService/$method" else "$BASE/$service/$method")
            .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
            .post(payload.toString().toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    JSONObject(text).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().ifBlank { text.take(300) }
                throw KolabException("Kaggle $method ${response.code}: $message")
            }
            return runCatching { JSONObject(text) }.getOrElse {
                throw KolabException("Kaggle $method returned unreadable JSON.")
            }
        }
    }

    private fun logText(raw: String): String {
        val text = raw.trim()
        if (!text.startsWith("{")) return raw
        return runCatching {
            val obj = JSONObject(text)
            obj.optString("data").ifBlank {
                obj.optString("text").ifBlank { raw }
            }
        }.getOrDefault(raw)
    }

    private fun splitSlug(slug: String): Pair<String, String> {
        val clean = slug.trim().trim('/')
        val parts = clean.split('/', limit = 2)
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw KolabException("Notebook slug must look like owner/notebook.")
        }
        return parts[0] to parts[1]
    }

    private fun hours(value: Any?): Double? {
        val text = value?.toString()?.trim().orEmpty()
        if (text.isBlank()) return null
        val number = text.removeSuffix("s").toDoubleOrNull() ?: return null
        return if (text.endsWith("s")) number / 3600.0 else number
    }

    companion object {
        private const val BASE = "https://api.kaggle.com/v1"
        private const val KERNELS = "kernels.KernelsApiService"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
