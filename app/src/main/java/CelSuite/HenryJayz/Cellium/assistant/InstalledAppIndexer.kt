package CelSuite.HenryJayz.Cellium.assistant

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import CelSuite.HenryJayz.Cellium.core.PreferencesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class IndexedAppEntry(
    val label: String,
    val packageName: String,
    val normalizedLabel: String,
)

/**
 * Lightweight background app indexer (#12):
 * Scans launchable apps via PackageManager once per configured interval (default weekly)
 * and caches a compact JSON index in PreferencesStore so Cel can open any installed app
 * instantly by name, partial name, or package without repeated slow PackageManager scans.
 */
object InstalledAppIndexer {

    @Volatile
    private var memoryCache: List<IndexedAppEntry> = emptyList()

    suspend fun maybeRefreshIfDue(context: Context, prefsStore: PreferencesStore): Int {
        val prefs = prefsStore.preferencesFlow.first()
        if (prefs.appIndexCacheJson.isNotBlank() && memoryCache.isEmpty()) {
            memoryCache = decode(prefs.appIndexCacheJson)
        }
        val intervalDays = prefs.appIndexIntervalDays
        if (intervalDays <= 0) return memoryCache.size
        val intervalMs = intervalDays.toLong() * 86_400_000L
        val now = System.currentTimeMillis()
        if (memoryCache.isEmpty() || now - prefs.lastAppIndexMs >= intervalMs) {
            return scanAndCacheNow(context, prefsStore)
        }
        return memoryCache.size
    }

    suspend fun scanAndCacheNow(context: Context, prefsStore: PreferencesStore): Int = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(intent, PackageManager.MATCH_ALL) }
            .getOrElse { runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList()) }

        val dedup = LinkedHashMap<String, IndexedAppEntry>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName?.trim().orEmpty()
            if (pkg.isBlank()) continue
            val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty()
                .ifBlank { pkg.substringAfterLast('.') }
            val norm = normalize(label)
            if (norm.isBlank()) continue
            if (!dedup.containsKey(pkg)) {
                dedup[pkg] = IndexedAppEntry(label = label, packageName = pkg, normalizedLabel = norm)
            }
        }
        val entries = dedup.values.sortedBy { it.normalizedLabel }
        memoryCache = entries
        val json = encode(entries)
        prefsStore.saveAppIndexCache(jsonString = json, scannedAtMs = System.currentTimeMillis())
        entries.size
    }

    fun loadFromJsonIfNeeded(rawJson: String): List<IndexedAppEntry> {
        if (memoryCache.isNotEmpty()) return memoryCache
        if (rawJson.isBlank()) return emptyList()
        val parsed = decode(rawJson)
        memoryCache = parsed
        return parsed
    }

    fun getCachedApps(): List<IndexedAppEntry> = memoryCache

    fun resolveApp(context: Context, rawQuery: String, cachedJson: String = ""): IndexedAppEntry? {
        val q = normalize(rawQuery)
        if (q.isBlank()) return null
        val list = if (memoryCache.isNotEmpty()) memoryCache else loadFromJsonIfNeeded(cachedJson)
        val pool = if (list.isNotEmpty()) list else quickLiveScan(context)
        if (pool.isEmpty()) return null

        // 1. Exact label or package match
        pool.firstOrNull { it.normalizedLabel == q || it.packageName.equals(rawQuery.trim(), ignoreCase = true) }?.let { return it }
        // 2. Prefix match
        pool.firstOrNull { it.normalizedLabel.startsWith(q) }?.let { return it }
        // 3. Word-boundary or substring match
        pool.firstOrNull { it.normalizedLabel.contains(q) || q.contains(it.normalizedLabel) && it.normalizedLabel.length >= 3 }?.let { return it }
        // 4. Package token match (e.g., "youtube" -> com.google.android.youtube)
        pool.firstOrNull { it.packageName.lowercase(Locale.US).contains(q) }?.let { return it }

        // 5. Fuzzy token overlap
        val qTokens = q.split(" ").filter { it.length >= 2 }.toSet()
        if (qTokens.isEmpty()) return null
        return pool.maxByOrNull { entry ->
            val eTokens = entry.normalizedLabel.split(" ").filter { it.length >= 2 }.toSet()
            qTokens.count { qt -> eTokens.any { et -> et.startsWith(qt) || qt.startsWith(et) } }
        }?.takeIf { best ->
            val eTokens = best.normalizedLabel.split(" ").filter { it.length >= 2 }.toSet()
            qTokens.any { qt -> eTokens.any { et -> et.startsWith(qt) || qt.startsWith(et) } }
        }
    }

    fun formatCompactSummaryForPrompt(maxCount: Int = 55): String {
        val list = memoryCache
        if (list.isEmpty()) return ""
        return list.take(maxCount).joinToString(", ") { it.label }
    }

    private fun quickLiveScan(context: Context): List<IndexedAppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
        val out = resolved.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName?.trim().orEmpty()
            if (pkg.isBlank()) return@mapNotNull null
            val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty().ifBlank { pkg }
            IndexedAppEntry(label, pkg, normalize(label))
        }.distinctBy { it.packageName }
        if (out.isNotEmpty()) memoryCache = out
        return out
    }

    private fun normalize(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9 ]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun encode(entries: List<IndexedAppEntry>): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("l", e.label)
                    put("p", e.packageName)
                }
            )
        }
        return arr.toString()
    }

    private fun decode(raw: String): List<IndexedAppEntry> = runCatching {
        val arr = JSONArray(raw)
        val out = ArrayList<IndexedAppEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val l = obj.optString("l").trim()
            val p = obj.optString("p").trim()
            if (l.isNotBlank() && p.isNotBlank()) {
                out.add(IndexedAppEntry(l, p, normalize(l)))
            }
        }
        out
    }.getOrDefault(emptyList())
}
