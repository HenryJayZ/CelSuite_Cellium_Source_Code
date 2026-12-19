package CelSuite.HenryJayz.Cellium.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import CelSuite.HenryJayz.Cellium.core.DevLogBuffer
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import CelSuite.HenryJayz.Cellium.core.CelliumHttp
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String,
)

data class WebImageResult(
    val title: String,
    val imageUrl: String,
    val sourceUrl: String = "",
)

/**
 * Built-in keyless Web Search (/web & autonomous [WEB_SEARCH]), URL Reader (/url),
 * and Free Keyless Web/Stock Image Search ([WEB_IMAGE] via Wikimedia Commons API)
 * for Cel.Cellium. Zero API keys required.
 *
 * Executes Google News RSS, Bing Web RSS, and DuckDuckGo HTML in parallel, then merges,
 * deduplicates, and ranks by query-term coverage + recency so breaking news and fresh
 * tech/release stories are never skipped when a single index returns stale entries.
 */
class WebToolsClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = CelliumHttp.clientWithTimeouts(
        connectSec = 12L,
        readSec = 20L,
        followRedirects = true,
    )
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val webAgent = "Cel.Cellium-Android/2612.19.3 (https://github.com/HenryJayZ)"

    private companion object {
        const val MCP_EXA = "https://mcp.exa.ai/mcp"
        const val MCP_FIRECRAWL = "https://mcp.firecrawl.dev/v2/mcp"
        const val MCP_PARALLEL = "https://search.parallel.ai/mcp"
        const val MCP_TINYFISH = "https://agent.tinyfish.ai/mcp"
        const val TAVILY_URL = "https://api.tavily.com/search"
    }

    private val stopWords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "about", "what", "when",
        "where", "which", "who", "how", "why", "are", "was", "were", "will", "into",
        "over", "after", "have", "has", "been", "news", "latest", "info", "search",
    )

    suspend fun searchWeb(query: String, maxResults: Int = 8): Result<List<WebSearchResult>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Search query is empty."))
        }

        val perSourceLimit = (maxResults + 2).coerceIn(6, 10)
        val providersEnabled = System.getenv("CELLIUM_WEB_PROVIDERS")?.trim()?.lowercase() !in
            setOf("0", "false", "off", "no")
        val rowsBySource = coroutineScope {
            val newsDef = async { searchGoogleNewsRss(cleanQuery, perSourceLimit) }
            val bingDef = async { searchBingWebRss(cleanQuery, perSourceLimit) }
            val ddgDef = async { searchDuckDuckGoHtml(cleanQuery, perSourceLimit) }
            val exaDef = async { if (providersEnabled) searchExa(cleanQuery, perSourceLimit) else emptyList() }
            val tavilyDef = async { if (providersEnabled) searchTavily(cleanQuery, perSourceLimit) else emptyList() }
            val parallelDef = async { if (providersEnabled) searchParallel(cleanQuery, perSourceLimit) else emptyList() }
            val firecrawlDef = async { if (providersEnabled) searchFirecrawl(cleanQuery, perSourceLimit) else emptyList() }
            val tinyfishDef = async { if (providersEnabled) searchTinyfish(cleanQuery, perSourceLimit) else emptyList() }
            listOf(
                "news" to newsDef.await(),
                "bing" to bingDef.await(),
                "ddg" to ddgDef.await(),
                "exa" to exaDef.await(),
                "tavily" to tavilyDef.await(),
                "parallel" to parallelDef.await(),
                "firecrawl" to firecrawlDef.await(),
                "tinyfish" to tinyfishDef.await(),
            ).toMap()
        }
        val newsHits = rowsBySource["news"].orEmpty()
        val bingHits = rowsBySource["bing"].orEmpty()
        val ddgHtmlHits = rowsBySource["ddg"].orEmpty()

        val rawPool = ArrayList<Pair<WebSearchResult, Int>>()
        val providerWeights = linkedMapOf(
            "exa" to 23,
            "tavily" to 22,
            "parallel" to 22,
            "firecrawl" to 20,
            "tinyfish" to 19,
        )
        for ((kind, weight) in providerWeights) {
            rowsBySource[kind].orEmpty().take(3).forEachIndexed { idx, hit ->
                rawPool.add(hit to (weight - idx.coerceAtMost(8)))
            }
        }
        newsHits.forEachIndexed { idx, hit -> rawPool.add(hit to (14 - idx.coerceAtMost(8))) }
        bingHits.forEachIndexed { idx, hit -> rawPool.add(hit to (12 - idx.coerceAtMost(8))) }
        ddgHtmlHits.forEachIndexed { idx, hit -> rawPool.add(hit to (11 - idx.coerceAtMost(8))) }

        if (rawPool.size < 3) {
            val ddgLite = searchDuckDuckGoLite(cleanQuery, perSourceLimit)
            ddgLite.forEachIndexed { idx, hit -> rawPool.add(hit to (9 - idx.coerceAtMost(6))) }
        }

        if (rawPool.isNotEmpty()) {
            val ranked = rankAndDedupe(cleanQuery, rawPool, maxOf(maxResults * 3, 24))
            val chosen = ArrayList<WebSearchResult>()
            val seenUrls = HashSet<String>()
            fun normUrl(url: String): String = url.trim().lowercase().substringBefore("#").trimEnd('/')
            val providerBudget = minOf(5, maxResults)
            for (kind in providerWeights.keys) {
                if (chosen.size >= providerBudget) break
                for (hit in rowsBySource[kind].orEmpty()) {
                    val norm = normUrl(hit.url)
                    if (norm.isBlank() || !seenUrls.add(norm)) continue
                    chosen.add(hit)
                    break
                }
            }
            for (hit in ranked) {
                if (chosen.size >= maxResults) break
                val norm = normUrl(hit.url)
                if (norm.isBlank() || !seenUrls.add(norm)) continue
                chosen.add(hit)
            }
            if (chosen.isNotEmpty()) {
                DevLogBuffer.add(
                    "INFO",
                    "WebTools",
                    "Parallel search '$cleanQuery' -> ${chosen.size} results (exa=${rowsBySource["exa"]?.size ?: 0}, tavily=${rowsBySource["tavily"]?.size ?: 0}, parallel=${rowsBySource["parallel"]?.size ?: 0}, firecrawl=${rowsBySource["firecrawl"]?.size ?: 0}, tinyfish=${rowsBySource["tinyfish"]?.size ?: 0}, news=${newsHits.size}, bing=${bingHits.size}, ddg=${ddgHtmlHits.size})",
                )
                return@withContext Result.success(chosen)
            }
            val rankedOnly = ranked
            if (rankedOnly.isNotEmpty()) {
                DevLogBuffer.add(
                    "INFO",
                    "WebTools",
                    "Parallel search '$cleanQuery' -> ${rankedOnly.size} results (classic indices)",
                )
                return@withContext Result.success(rankedOnly)
            }
        }

        // Last resort: Wikipedia API only when all live web indices returned 0 results
        val wikiRes = searchWikipediaFallback(cleanQuery, maxResults)
        if (wikiRes.isNotEmpty()) {
            DevLogBuffer.add("WARN", "WebTools", "Live web empty for '$cleanQuery'; Wikipedia last-resort -> ${wikiRes.size}")
            return@withContext Result.success(wikiRes)
        }

        DevLogBuffer.add("ERROR", "WebTools", "All search tiers returned 0 hits for '$cleanQuery'")
        Result.success(emptyList())
    }

    private fun providerHit(title: String, url: String, snippet: String, provider: String): WebSearchResult? {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) return null
        val cleanTitle = stripHtml(title).trim().ifBlank { cleanUrl }.take(240)
        val cleanSnippet = stripHtml(snippet).replace(Regex("\\s+"), " ").trim().take(380)
        return WebSearchResult(cleanTitle, cleanUrl, "[$provider] $cleanSnippet".trim())
    }

    private fun parseMcpPayload(text: String): JSONObject? {
        val trimmed = text.trim()
        if (trimmed.startsWith("{")) return runCatching { JSONObject(trimmed) }.getOrNull()
        for (line in trimmed.lineSequence()) {
            if (!line.startsWith("data:")) continue
            val raw = line.removePrefix("data:").trim()
            if (raw.isEmpty() || raw == "[DONE]") continue
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            if (obj.optInt("id", -1) == 1 && (obj.has("result") || obj.has("error"))) return obj
        }
        return null
    }

    private fun callMcpTool(
        url: String,
        toolName: String,
        arguments: JSONObject,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject? {
        return try {
            val params = JSONObject().apply {
                put("name", toolName)
                put("arguments", arguments)
            }
            val body = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "tools/call")
                put("params", params)
            }
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", webAgent)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
            for ((k, v) in headers) builder.header(k, v)
            val req = builder.post(body.toString().toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val payload = parseMcpPayload(resp.body?.string().orEmpty()) ?: return null
                if (payload.has("error") && !payload.isNull("error")) return null
                val result = payload.optJSONObject("result") ?: return null
                if (result.optBoolean("isError", false)) return null
                result
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun mcpText(result: JSONObject?): String {
        val content = result?.optJSONArray("content") ?: return ""
        for (i in 0 until content.length()) {
            val item = content.optJSONObject(i) ?: continue
            if (item.optString("type") == "text") {
                val text = item.optString("text")
                if (text.isNotBlank()) return text
            }
        }
        return ""
    }

    private fun parseExaText(text: String, maxResults: Int): List<WebSearchResult> {
        val out = ArrayList<WebSearchResult>()
        val urlRx = Regex("^URL:\\s*(\\S+)\\s*$", RegexOption.MULTILINE)
        val titleRx = Regex("^Title:\\s*(.+)$", RegexOption.MULTILINE)
        val bodyRx = Regex("^(?:Highlights|Text):[ \\t]*\\n?([\\s\\S]*)", RegexOption.MULTILINE)
        for (block in text.split(Regex("\\n\\s*---\\s*\\n"))) {
            if (out.size >= maxResults) break
            val url = urlRx.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            if (url.isBlank()) continue
            val title = titleRx.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            val body = bodyRx.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            providerHit(title, url, body, "Exa")?.let { out.add(it) }
        }
        return out
    }

    private fun searchExa(query: String, maxResults: Int): List<WebSearchResult> {
        return try {
            val key = System.getenv("EXA_API_KEY")?.trim().orEmpty()
            val url = if (key.isNotBlank()) "$MCP_EXA?exaApiKey=${URLEncoder.encode(key, "UTF-8")}" else MCP_EXA
            val args = JSONObject().apply {
                put("query", query)
                put("numResults", maxResults.coerceIn(1, 10))
            }
            val result = callMcpTool(url, "web_search_exa", args)
            parseExaText(mcpText(result), maxResults)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchFirecrawl(query: String, maxResults: Int): List<WebSearchResult> {
        return try {
            val key = System.getenv("FIRECRAWL_API_KEY")?.trim().orEmpty()
            val headers = if (key.isNotBlank()) mapOf("Authorization" to "Bearer $key") else emptyMap()
            val args = JSONObject().apply {
                put("query", query)
                put("limit", maxResults.coerceIn(1, 10))
            }
            val text = mcpText(callMcpTool(MCP_FIRECRAWL, "firecrawl_search", args, headers))
            if (text.isBlank()) return emptyList()
            val root = JSONObject(text)
            val arr = root.optJSONObject("data")?.optJSONArray("web")
                ?: root.optJSONArray("web")
                ?: JSONArray()
            val out = ArrayList<WebSearchResult>()
            for (i in 0 until arr.length()) {
                if (out.size >= maxResults) break
                val row = arr.optJSONObject(i) ?: continue
                val snippet = row.optString("description").ifBlank { row.optString("snippet") }
                providerHit(row.optString("title"), row.optString("url"), snippet, "Firecrawl")?.let { out.add(it) }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchParallel(query: String, maxResults: Int): List<WebSearchResult> {
        return try {
            val key = System.getenv("PARALLEL_API_KEY")?.trim().orEmpty()
            val headers = if (key.isNotBlank()) mapOf("Authorization" to "Bearer $key") else emptyMap()
            val args = JSONObject().apply {
                put("objective", query)
                put("search_queries", JSONArray().put(query))
            }
            val result = callMcpTool(MCP_PARALLEL, "web_search", args, headers)
            var arr = result?.optJSONObject("structuredContent")?.optJSONArray("results")
            if (arr == null) {
                val text = mcpText(result)
                if (text.isNotBlank()) {
                    arr = runCatching { JSONObject(text).optJSONArray("results") }.getOrNull()
                }
            }
            val out = ArrayList<WebSearchResult>()
            val rows = arr ?: return emptyList()
            for (i in 0 until rows.length()) {
                if (out.size >= maxResults) break
                val row = rows.optJSONObject(i) ?: continue
                val excerpts = row.optJSONArray("excerpts")
                val snippetParts = ArrayList<String>()
                if (excerpts != null) {
                    for (j in 0 until minOf(2, excerpts.length())) {
                        val ex = excerpts.optString(j)
                        if (ex.isNotBlank()) snippetParts.add(ex)
                    }
                }
                val published = row.optString("publish_date").trim()
                var snippet = snippetParts.joinToString("\n")
                if (published.isNotBlank()) snippet = "($published) $snippet".trim()
                providerHit(row.optString("title"), row.optString("url"), snippet, "Parallel")?.let { out.add(it) }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchTavily(query: String, maxResults: Int): List<WebSearchResult> {
        return try {
            val key = System.getenv("TAVILY_API_KEY")?.trim().orEmpty()
            val body = JSONObject().apply {
                put("query", query)
                put("search_depth", "basic")
                put("chunks_per_source", 3)
                put("max_results", maxResults.coerceIn(1, 8))
            }
            val builder = Request.Builder()
                .url(TAVILY_URL)
                .header("User-Agent", webAgent)
                .header("Content-Type", "application/json")
                .header("X-Client-Name", "cel.cellium")
            if (key.isNotBlank()) builder.header("Authorization", "Bearer $key")
            else builder.header("X-Tavily-Access-Mode", "keyless")
            val req = builder.post(body.toString().toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("results") ?: JSONArray()
                val out = ArrayList<WebSearchResult>()
                for (i in 0 until arr.length()) {
                    if (out.size >= maxResults) break
                    val row = arr.optJSONObject(i) ?: continue
                    val snippet = row.optString("content").ifBlank { row.optString("snippet") }
                    providerHit(row.optString("title"), row.optString("url"), snippet, "Tavily")?.let { out.add(it) }
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchTinyfish(query: String, maxResults: Int): List<WebSearchResult> {
        return try {
            val key = System.getenv("TINYFISH_API_KEY")?.trim().orEmpty()
            val headers = if (key.isNotBlank()) mapOf("X-API-Key" to key)
            else mapOf("X-TinyFish-Access-Mode" to "keyless")
            val args = JSONObject().put("query", query)
            val text = mcpText(callMcpTool(MCP_TINYFISH, "search", args, headers))
            if (text.isBlank()) return emptyList()
            val root = JSONObject(text)
            val arr = root.optJSONArray("results") ?: return emptyList()
            val out = ArrayList<WebSearchResult>()
            for (i in 0 until arr.length()) {
                if (out.size >= maxResults) break
                val row = arr.optJSONObject(i) ?: continue
                val snippet = row.optString("snippet").ifBlank { row.optString("content") }
                providerHit(row.optString("title"), row.optString("url"), snippet, "TinyFish")?.let { out.add(it) }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun rankAndDedupe(
        query: String,
        pool: List<Pair<WebSearchResult, Int>>,
        maxResults: Int,
    ): List<WebSearchResult> {
        val terms = query.lowercase()
            .split(Regex("[^a-z0-9.+-]+"))
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()

        val seenUrls = HashSet<String>()
        val seenTitles = HashSet<String>()
        val scored = ArrayList<Pair<WebSearchResult, Int>>(pool.size)

        for ((hit, baseScore) in pool) {
            val normUrl = hit.url.trim().lowercase().substringBefore("#").trimEnd('/')
            val normTitle = hit.title.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().take(72)
            if (normUrl.isBlank() || !seenUrls.add(normUrl)) continue
            if (normTitle.length >= 16 && !seenTitles.add(normTitle)) continue

            val titleLow = hit.title.lowercase()
            val snippetLow = hit.snippet.lowercase()
            var score = baseScore

            var matchedTerms = 0
            for (t in terms) {
                if (t in titleLow) {
                    score += 18
                    matchedTerms++
                } else if (t in snippetLow) {
                    score += 8
                    matchedTerms++
                }
            }
            if (terms.size >= 2 && matchedTerms == terms.size) {
                score += 24
            } else if (terms.size >= 3 && matchedTerms >= terms.size - 1) {
                score += 14
            }

            // Freshness boosts for 2026 / recent news timestamps
            if (snippetLow.startsWith("[news]")) score += 10
            if ("2026" in titleLow || "2026" in snippetLow) score += 16
            else if ("2025" in titleLow || "2025" in snippetLow) score += 5
            if ("dec 2026" in snippetLow || "nov 2026" in snippetLow || "oct 2026" in snippetLow) score += 12

            // Penalize ultra-short/empty snippets
            if (hit.snippet.length < 24) score -= 5

            scored.add(hit to score)
        }

        return scored
            .sortedByDescending { it.second }
            .take(maxResults)
            .map { it.first }
    }

    private fun searchBingWebRss(query: String, maxResults: Int): List<WebSearchResult> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://www.bing.com/search?q=$encoded&format=rss&count=${(maxResults + 2).coerceAtMost(10)}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            .header("Accept", "application/rss+xml, application/xml, text/xml, */*")
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val xml = resp.body?.string().orEmpty()
            parseRssItems(xml, maxResults)
        }
    }.getOrDefault(emptyList())

    private fun searchGoogleNewsRss(query: String, maxResults: Int): List<WebSearchResult> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://news.google.com/rss/search?q=$encoded&hl=en-US&gl=US&ceid=US:en"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            .header("Accept", "application/rss+xml, application/xml, text/xml")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val xml = resp.body?.string().orEmpty()
            parseRssItems(xml, maxResults, tagPrefix = "[News] ")
        }
    }.getOrDefault(emptyList())

    private fun parseRssItems(xml: String, maxResults: Int, tagPrefix: String = ""): List<WebSearchResult> {
        val itemRegex = Regex("""<item\b[^>]*>([\s\S]*?)</item>""", RegexOption.IGNORE_CASE)
        val results = mutableListOf<WebSearchResult>()
        for (match in itemRegex.findAll(xml)) {
            if (results.size >= maxResults) break
            val block = match.groupValues[1]
            val title = extractXmlTag(block, "title").let { stripHtml(it) }
            val link = extractXmlTag(block, "link").trim()
            val desc = extractXmlTag(block, "description").let { stripHtml(it) }
            val pubDate = extractXmlTag(block, "pubDate").trim()
            if (title.isBlank() || link.isBlank()) continue
            val snippet = buildString {
                if (tagPrefix.isNotEmpty()) append(tagPrefix)
                if (pubDate.isNotBlank()) append("($pubDate) ")
                append(desc.ifBlank { title })
            }.trim()
            results.add(WebSearchResult(title = title, url = link, snippet = snippet.take(360)))
        }
        return results
    }

    private fun extractXmlTag(block: String, tag: String): String {
        val rx = Regex("""<$tag\b[^>]*>(?:<!\[CDATA\[)?([\s\S]*?)(?:]]>)?</$tag>""", RegexOption.IGNORE_CASE)
        return rx.find(block)?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun searchDuckDuckGoHtml(query: String, maxResults: Int): List<WebSearchResult> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://html.duckduckgo.com/html/?q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val html = resp.body?.string().orEmpty()
            val linkRegex = Regex(
                """<a[^>]*class=['"][^'"]*result__a[^'"]*['"][^>]*href=['"]([^'"]+)['"][^>]*>([\s\S]*?)</a>""",
                RegexOption.IGNORE_CASE,
            )
            val snippetRegex = Regex(
                """<(?:a|div)[^>]*class=['"][^'"]*result__snippet[^'"]*['"][^>]*>([\s\S]*?)</(?:a|div)>""",
                RegexOption.IGNORE_CASE,
            )
            val links = linkRegex.findAll(html).toList()
            val snippets = snippetRegex.findAll(html).map { stripHtml(it.groupValues[1]) }.toList()
            links.take(maxResults).mapIndexedNotNull { idx, match ->
                val rawHref = match.groupValues[1].trim()
                val realUrl = unwrapDdgRedirect(rawHref)
                val title = stripHtml(match.groupValues[2])
                if (title.isBlank() || realUrl.isBlank()) null
                else WebSearchResult(
                    title = title,
                    url = realUrl,
                    snippet = snippets.getOrNull(idx).orEmpty(),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun searchDuckDuckGoLite(query: String, maxResults: Int): List<WebSearchResult> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://lite.duckduckgo.com/lite/?q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val html = resp.body?.string().orEmpty()
            val linkRegex = Regex(
                """<a[^>]*class=['"]result-link['"][^>]*href=['"]([^'"]+)['"][^>]*>([\s\S]*?)</a>""",
                RegexOption.IGNORE_CASE,
            )
            val snippetRegex = Regex(
                """<td[^>]*class=['"]result-snippet['"][^>]*>([\s\S]*?)</td>""",
                RegexOption.IGNORE_CASE,
            )
            val links = linkRegex.findAll(html).toList()
            val snippets = snippetRegex.findAll(html).map { stripHtml(it.groupValues[1]) }.toList()
            links.take(maxResults).mapIndexed { idx, match ->
                WebSearchResult(
                    title = stripHtml(match.groupValues[2]).ifBlank { "Result ${idx + 1}" },
                    url = unwrapDdgRedirect(match.groupValues[1].trim()),
                    snippet = snippets.getOrNull(idx).orEmpty(),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun unwrapDdgRedirect(rawUrl: String): String {
        val match = Regex("""[?&]uddg=([^&]+)""").find(rawUrl)
        if (match != null) {
            return runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrDefault(rawUrl)
        }
        return if (rawUrl.startsWith("//")) "https:$rawUrl" else rawUrl
    }

    private fun searchWikipediaFallback(query: String, maxResults: Int): List<WebSearchResult> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=$maxResults&format=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Cel.Cellium-Android/2612.19.3 (https://github.com/HenryJayZ)")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body).jsonObject
            val arr = root["query"]?.jsonObject?.get("search")?.jsonArray ?: return@runCatching emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) return@mapNotNull null
                val snippet = stripHtml(obj["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty())
                val wikiUrl = "https://en.wikipedia.org/wiki/" + URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
                WebSearchResult(
                    title = title,
                    url = wikiUrl,
                    snippet = "[Wikipedia fallback] $snippet",
                )
            }
        }
    }.getOrDefault(emptyList())

    /**
     * Free, keyless web/stock photo search powered by Wikimedia Commons public MediaWiki API.
     * Filters strictly for real raster photos (JPEG/PNG/WebP), skipping SVGs/PDFs/audio.
     */
    suspend fun searchWebImages(query: String, maxResults: Int = 3): Result<List<WebImageResult>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext Result.success(emptyList())
        runCatching {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val apiUrl = "https://commons.wikimedia.org/w/api.php" +
                "?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded" +
                "&gsrlimit=${(maxResults * 4).coerceAtLeast(10)}" +
                "&prop=imageinfo&iiprop=url|mime&iiurlwidth=960&format=json"
            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", "Cel.Cellium-Android/2612.19.3 (https://github.com/HenryJayZ)")
                .get()
                .build()
            val hits = mutableListOf<WebImageResult>()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Wikimedia HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val pages = root["query"]?.jsonObject?.get("pages")?.jsonObject ?: return@use
                for ((_, pageEl) in pages) {
                    val page = pageEl as? JsonObject ?: continue
                    val title = page["title"]?.jsonPrimitive?.contentOrNull.orEmpty().removePrefix("File:")
                    val info = page["imageinfo"]?.jsonArray?.firstOrNull() as? JsonObject ?: continue
                    val mime = info["mime"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                    if (mime != "image/jpeg" && mime != "image/png" && mime != "image/webp") continue
                    val imgUrl = info["thumburl"]?.jsonPrimitive?.contentOrNull
                        ?: info["url"]?.jsonPrimitive?.contentOrNull
                        ?: continue
                    val descUrl = info["descriptionurl"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    hits.add(WebImageResult(title = title, imageUrl = imgUrl, sourceUrl = descUrl))
                    if (hits.size >= maxResults) break
                }
            }
            DevLogBuffer.add("INFO", "WebTools", "Web images '$cleanQuery' -> ${hits.size} photos")
            hits
        }.onFailure { err ->
            DevLogBuffer.add("WARN", "WebTools", "Web image search failed: ${err.localizedMessage}")
        }
    }

    /**
     * Downloads a remote web image URL to a local file as clean JPEG so it displays offline
     * and supports fullscreen zoom + Save to Downloads/Cellium.
     */
    suspend fun downloadImageToFile(imageUrl: String, destDir: File, filePrefix: String = "web_img"): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                destDir.mkdirs()
                val req = Request.Builder()
                    .url(imageUrl)
                    .header("User-Agent", "Cel.Cellium-Android/2612.19.3 (https://github.com/HenryJayZ)")
                    .get()
                    .build()
                val bytes = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Image HTTP ${resp.code}")
                    resp.body?.bytes() ?: throw IllegalStateException("Empty image body")
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IllegalStateException("Invalid image format")
                val outFile = File(destDir, "${filePrefix}_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                }
                bmp.recycle()
                outFile
            }
        }

    suspend fun readUrl(rawUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val normalized = rawUrl.trim().let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
        }
        val req = Request.Builder()
            .url(normalized)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .get()
            .build()
        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("URL HTTP ${resp.code}")
                val raw = resp.body?.string().orEmpty()
                val cleaned = stripHtml(raw).take(6500)
                DevLogBuffer.add("INFO", "WebTools", "Read $normalized (${cleaned.length} chars)")
                cleaned
            }
        }.onFailure { err ->
            DevLogBuffer.add("ERROR", "WebTools", "URL read failed: ${err.localizedMessage}")
        }
    }

    private fun stripHtml(html: String): String {
        return html
            .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<noscript[\\s\\S]*?</noscript>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
