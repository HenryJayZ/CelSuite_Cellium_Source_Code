package HenryJayZ.CelSuite.Cellium.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/** API keys + picks. Encrypted store first, plain fallback (no-lock-screen devices). */
object KeyStore {
    private const val ENC_FILE = "cellium_keys_enc"
    private const val PLAIN_FILE = "cellium_keys"
    private const val PREFS_FILE = "cellium_prefs"

    private fun encPrefs(ctx: Context): SharedPreferences? = try {
        val master = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        EncryptedSharedPreferences.create(
            ENC_FILE, master, ctx,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Exception) {
        null
    }

    private fun plainPrefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE)

    fun getKey(ctx: Context, provider: String): String {
        val k = "key_$provider"
        return encPrefs(ctx)?.getString(k, null)
            ?: plainPrefs(ctx).getString(k, "") ?: ""
    }

    fun setKey(ctx: Context, provider: String, value: String) {
        val k = "key_$provider"
        val enc = encPrefs(ctx)
        if (enc != null) {
            enc.edit().putString(k, value).apply()
            // Scrub any legacy plain copy.
            plainPrefs(ctx).edit().remove(k).apply()
        } else {
            plainPrefs(ctx).edit().putString(k, value).apply()
        }
    }

    fun hasKey(ctx: Context, provider: String): Boolean =
        getKey(ctx, provider).isNotBlank()

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    fun getString(ctx: Context, key: String, def: String = ""): String =
        prefs(ctx).getString(key, def) ?: def

    fun setString(ctx: Context, key: String, value: String) {
        prefs(ctx).edit().putString(key, value).apply()
    }

    fun getBool(ctx: Context, key: String, def: Boolean = false): Boolean =
        prefs(ctx).getBoolean(key, def)

    fun setBool(ctx: Context, key: String, value: Boolean) {
        prefs(ctx).edit().putBoolean(key, value).apply()
    }

    var selectedProvider: String
        get() = ""
        set(@Suppress("UNUSED_PARAMETER") v) {}
}
