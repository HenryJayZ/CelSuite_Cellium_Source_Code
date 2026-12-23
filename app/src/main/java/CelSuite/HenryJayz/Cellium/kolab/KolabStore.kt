package CelSuite.HenryJayz.Cellium.kolab

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Kolab settings + secrets.
 *
 * The Kaggle refresh token and bridge password are AES-256-GCM encrypted with an
 * Android Keystore key; non-secret settings stay in normal SharedPreferences.
 */
class KolabStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Secrets(
        val username: String = "",
        val refreshToken: String = "",
        val bridgeUser: String = "",
        val bridgePass: String = "",
        val tailscaleAuthKey: String = "",
        val opencodeConfig: String = "",
        val opencodeAuth: String = "",
        val opencodeCli: String = "",
    )

    data class Settings(
        val notebookSlug: String = "",
        val accelerator: String = "NvidiaTeslaT4",
        val hours: Int = 9,
        val tunnel: String = "cloudflare",
        val bridgeUrl: String = "",
        val bridgeUser: String = "",
        val imageUrl: String = "",
        val watchNotify: Boolean = true,
    )

    fun isConfigured(): Boolean = loadSecrets().refreshToken.isNotBlank()

    fun importCredentials(raw: String): Result<String> = runCatching {
        val json = JSONObject(raw.trim())
        val refresh = json.optString("refresh_token").ifBlank { json.optString("refreshToken") }.trim()
        if (refresh.isBlank()) error("That JSON has no refresh_token.")
        val username = json.optString("username").trim()
        prefs.edit()
            .putString(K_USER, username)
            .putString(K_REFRESH, encrypt(refresh))
            .apply()
        username
    }

    fun saveOAuth(username: String, refreshToken: String) {
        prefs.edit()
            .putString(K_USER, username.trim())
            .putString(K_REFRESH, encrypt(refreshToken.trim()))
            .apply()
    }

    fun loadSecrets(): Secrets = Secrets(
        username = prefs.getString(K_USER, "").orEmpty(),
        refreshToken = decrypt(prefs.getString(K_REFRESH, null)),
        bridgeUser = decrypt(prefs.getString(K_BRIDGE_USER, null)),
        bridgePass = decrypt(prefs.getString(K_BRIDGE_PASS, null)),
        tailscaleAuthKey = decrypt(prefs.getString(K_TS_AUTH, null)),
        opencodeConfig = decrypt(prefs.getString(K_OC_CONFIG, null)),
        opencodeAuth = decrypt(prefs.getString(K_OC_AUTH, null)),
        opencodeCli = decrypt(prefs.getString(K_OC_CLI, null)),
    )

    fun saveTailscaleAuthKey(raw: String) {
        val clean = raw.trim()
        prefs.edit()
            .putString(K_TS_AUTH, if (clean.isBlank()) "" else encrypt(clean))
            .apply()
    }

    fun saveProviderConfig(config: String, auth: String, cli: String) {
        prefs.edit()
            .putString(K_OC_CONFIG, encrypt(config.trim()))
            .putString(K_OC_AUTH, encrypt(auth.trim()))
            .putString(K_OC_CLI, encrypt(cli.trim()))
            .apply()
    }

    fun defaultNotebookSlug(): String {
        val user = prefs.getString(K_USER, "").orEmpty().trim()
        return if (user.isNotBlank()) "$user/kcolab-box" else ""
    }

    fun loadSettings(): Settings = Settings(
        notebookSlug = prefs.getString(S_SLUG, "").orEmpty().trim().ifBlank { defaultNotebookSlug() },
        accelerator = prefs.getString(S_ACCEL, "NvidiaTeslaT4").orEmpty(),
        hours = prefs.getInt(S_HOURS, 9).coerceIn(1, 12),
        tunnel = prefs.getString(S_TUNNEL, "cloudflare").orEmpty().ifBlank { "cloudflare" },
        bridgeUrl = prefs.getString(S_URL, "").orEmpty(),
        bridgeUser = prefs.getString(S_BRIDGE_USER_TEXT, "").orEmpty(),
        imageUrl = prefs.getString(S_IMAGE_URL, "").orEmpty(),
        watchNotify = prefs.getBoolean(S_WATCH_NOTIFY, true),
    )

    fun saveSettings(settings: Settings) {
        prefs.edit()
            .putString(S_SLUG, settings.notebookSlug.trim())
            .putString(S_ACCEL, settings.accelerator)
            .putInt(S_HOURS, settings.hours.coerceIn(1, 12))
            .putString(S_TUNNEL, if (settings.tunnel == "tailscale") "tailscale" else "cloudflare")
            .putString(S_URL, settings.bridgeUrl.trim())
            .putString(S_BRIDGE_USER_TEXT, settings.bridgeUser.trim())
            .putString(S_IMAGE_URL, settings.imageUrl.trim())
            .putBoolean(S_WATCH_NOTIFY, settings.watchNotify)
            .apply()
    }

    fun saveBridge(url: String, user: String, pass: String) {
        prefs.edit()
            .putString(S_URL, url.trim())
            .putString(S_BRIDGE_USER_TEXT, user.trim())
            .putString(K_BRIDGE_USER, encrypt(user.trim()))
            .putString(K_BRIDGE_PASS, encrypt(pass))
            .apply()
    }

    fun saveImageUrl(url: String) {
        prefs.edit().putString(S_IMAGE_URL, url.trim()).apply()
    }

    fun saveSessionId(sessionId: Long) {
        prefs.edit().putLong(S_SESSION_ID, sessionId).apply()
    }

    fun loadSessionId(): Long = prefs.getLong(S_SESSION_ID, 0L)

    fun clearSessionId() {
        prefs.edit().remove(S_SESSION_ID).apply()
    }

    fun loadMutedAlertKeys(): Set<String> =
        prefs.getStringSet(S_MUTED_ALERTS, emptySet())?.toSet() ?: emptySet()

    fun setAlertMuted(key: String, muted: Boolean) {
        val clean = key.trim()
        if (clean.isBlank()) return
        val next = loadMutedAlertKeys().toMutableSet()
        if (muted) next.add(clean) else next.remove(clean)
        prefs.edit().putStringSet(S_MUTED_ALERTS, next).apply()
    }

    fun loadSensorAlerts(): Map<String, String> {
        val raw = prefs.getString(S_SENSOR_ALERTS, "").orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, obj.optString(key))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun recordSensorAlert(key: String, label: String) {
        val cleanKey = key.trim()
        if (cleanKey.isBlank()) return
        val map = loadSensorAlerts().toMutableMap()
        map[cleanKey] = label.trim().take(140)
        while (map.size > 40) {
            map.remove(map.keys.first())
        }
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(S_SENSOR_ALERTS, obj.toString()).apply()
    }

    fun clearBridge() {
        prefs.edit()
            .remove(S_URL)
            .remove(S_BRIDGE_USER_TEXT)
            .remove(K_BRIDGE_USER)
            .remove(K_BRIDGE_PASS)
            .apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + body.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(body, 0, combined, 1 + iv.size, body.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun decrypt(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 14) return@runCatching ""
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen < 12 || combined.size <= 1 + ivLen) return@runCatching ""
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val body = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        /** Default notebook name is derived from the signed-in Kaggle username. */
        const val DEFAULT_SLUG_SUFFIX = "kcolab-box"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "cellium_kolab_aes256_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS = "cellium_kolab_v1"
        private const val K_USER = "user"
        private const val K_REFRESH = "refresh"
        private const val K_BRIDGE_USER = "bridge_user"
        private const val K_BRIDGE_PASS = "bridge_pass"
        private const val K_TS_AUTH = "tailscale_auth_key"
        private const val K_OC_CONFIG = "oc_config"
        private const val K_OC_AUTH = "oc_auth"
        private const val K_OC_CLI = "oc_cli"
        private const val S_SLUG = "slug"
        private const val S_ACCEL = "accelerator"
        private const val S_HOURS = "hours"
        private const val S_TUNNEL = "tunnel"
        private const val S_URL = "bridge_url"
        private const val S_IMAGE_URL = "image_url"
        private const val S_BRIDGE_USER_TEXT = "bridge_user_text"
        private const val S_SESSION_ID = "session_id"
        private const val S_WATCH_NOTIFY = "watch_notify"
        private const val S_MUTED_ALERTS = "muted_alert_keys"
        private const val S_SENSOR_ALERTS = "sensor_alert_labels"
    }
}
