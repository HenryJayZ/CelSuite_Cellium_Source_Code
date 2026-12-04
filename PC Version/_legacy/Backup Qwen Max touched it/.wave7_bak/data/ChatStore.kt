package HenryJayZ.CelSuite.Cellium.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Chat sessions persisted as JSON. Includes <think>/mood parsing shared by chat + live. */
object ChatStore {

    data class Msg(var role: String, var content: String, var time: String = nowTime())
    data class Session(val id: String, var title: String, var created: String, val memory: MutableList<Msg>)

    private const val FILE = "cellium_sessions.json"

    private fun nowTime(): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date())

    private fun nowDay(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

    fun load(ctx: Context): MutableMap<String, Session> {
        val out = LinkedHashMap<String, Session>()
        try {
            val f = ctx.getFileStreamPath(FILE) ?: return out
            if (!f.exists()) return out
            val root = JSONObject(f.readText())
            for (id in root.keys()) {
                val o = root.getJSONObject(id)
                val mem = mutableListOf<Msg>()
                val arr = o.optJSONArray("memory") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    mem.add(Msg(m.optString("role"), m.optString("content"), m.optString("time", nowTime())))
                }
                out[id] = Session(id, o.optString("title", "Chat"), o.optString("created", nowDay()), mem)
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun save(ctx: Context, sessions: Map<String, Session>) {
        try {
            val root = JSONObject()
            for ((id, s) in sessions) {
                val o = JSONObject()
                    .put("title", s.title)
                    .put("created", s.created)
                val arr = JSONArray()
                for (m in s.memory) {
                    arr.put(JSONObject().put("role", m.role).put("content", m.content).put("time", m.time))
                }
                o.put("memory", arr)
                root.put(id, o)
            }
            ctx.openFileOutput(FILE, Context.MODE_PRIVATE).use { it.write(root.toString().toByteArray()) }
        } catch (_: Exception) {
        }
    }

    fun newSession(): Session =
        Session(UUID.randomUUID().toString().take(8), "New Chat", nowDay(), mutableListOf())

    // ── markup ────────────────────────────────────────────────────────
    private val thinkPair = Regex("<think(?:\\s[^>]*)?>.*?</think\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val thinkOpen = Regex("<think(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    private val thinkClose = Regex("</think\\s*>", RegexOption.IGNORE_CASE)
    private val moodLine = Regex("(?m)^[ \\t]*(?:\\*{1,2}|_{1,2})?(?:mood|emotions?)(?:\\*{1,2}|_{1,2})?[ \\t]*:[ \\t]*([A-Za-z]+(?:\\s*,\\s*[A-Za-z]+){0,2})[ \\t]*$")
    private val moodInline = Regex("(^|[.!?\\n]\\s*)((?:\\*{1,2}|_{1,2})?(?:mood|emotions?)(?:\\*{1,2}|_{1,2})?\\s*:\\s*[A-Za-z]+)", RegexOption.IGNORE_CASE)

    /** (display_text, thoughts) - every closed block + trailing unclosed one. */
    fun splitThink(text: String): Pair<String, List<String>> {
        val thoughts = thinkPair.findAll(text).map { it.groupValues[0]
            .replace(Regex("^<think(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE), "")
            .replace(thinkClose, "").trim() }
            .filter { it.isNotEmpty() }.toMutableList()
        var clean = thinkPair.replace(text, "")
        thinkOpen.find(clean)?.let { m ->
            val tail = clean.substring(m.range.last + 1).trim()
            if (tail.isNotEmpty()) thoughts.add(tail)
            clean = clean.substring(0, m.range.first)
        }
        clean = thinkClose.replace(clean, "")
        clean = clean.replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
        return clean to thoughts
    }

    /** (display_text, first_mood?) - full-line contract only. */
    fun splitMoodFirst(text: String): Pair<String, String?> {
        val m = moodLine.find(text)
        val mood = m?.groupValues?.get(1)?.trim()?.lowercase()
        var clean = moodLine.replace(text, "")
        clean = clean.replace(Regex("\\n{3,}"), "\n\n").trim()
        return clean to mood
    }

    /** Display-only: drop legacy inline "Mood: warm And ..." tags, keep the sentence. */
    fun stripInlineMood(text: String): String {
        var clean = moodInline.replace(text) { it.groupValues[1] }
        clean = clean.replace(Regex(" {2,}"), " ")
        return clean.replace(Regex("[ \\t]+\\n"), "\n").trim()
    }

    /** What a bubble shows: no thoughts, no mood lines. */
    fun displayText(text: String): String {
        val (noThink, _) = splitThink(text)
        val (noMood, _) = splitMoodFirst(noThink)
        return stripInlineMood(noMood)
    }

    private val moodKeywords = listOf(
        "love" to "love", "heart" to "love", "happy" to "happy", "yay" to "excited",
        "sad" to "sad", "cry" to "sad", "angry" to "angry", "mad" to "angry",
        "sorry" to "sad", "wow" to "surprised", "shocked" to "surprised",
        "sleep" to "sleepy", "tired" to "sleepy", "think" to "thinking",
        "hmm" to "thinking", "excited" to "excited", "sassy" to "sassy",
        "shy" to "shy", "blush" to "shy", "proud" to "proud",
        "confused" to "confused", "joke" to "playful", "play" to "playful",
    )

    /** Fallback face when the model forgot the mood line. */
    fun guessMood(text: String): String {
        val low = text.lowercase()
        for ((kw, mood) in moodKeywords) if (kw in low) return mood
        return "talk"
    }
}
