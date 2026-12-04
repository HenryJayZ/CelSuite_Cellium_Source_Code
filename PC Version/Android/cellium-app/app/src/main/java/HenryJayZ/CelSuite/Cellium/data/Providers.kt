package HenryJayZ.CelSuite.Cellium.data

/** Multi-provider hub - mirrors the desktop PROVIDER_DEFS. */
object Providers {

    data class Def(
        val name: String,
        val baseUrl: String,
        val models: List<String>,
        val keyHint: String,
    )

    val COPILOT_MODELS = listOf(
        "gpt-4.1", "gpt-4o", "copilot-search-a", "copilot-search-b",
        "gpt-4o-mini", "gpt-4-o-preview", "gpt-4.1-2025-04-14",
        "gpt-4o-2024-11-20", "gpt-4o-2024-08-06", "gpt-4o-2024-05-13",
        "gpt-4o-mini-2024-07-18", "gpt-3.5-turbo-0613",
    )

    val DEFS = listOf(
        Def("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
            listOf("gemini-flash-latest", "gemini-3.8-flash", "gemini-3.5-flash-lite"),
            "Gemini API key (Google AI Studio)"),
        Def("Groq", "https://api.groq.com/openai/v1",
            listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "mixtral-8x7b-32768", "gemma2-9b-it"),
            "Groq API key"),
        Def("DeepSeek", "https://api.deepseek.com/v1",
            listOf("deepseek-chat", "deepseek-reasoner"),
            "DeepSeek API key"),
        Def("Cerebras", "https://api.cerebras.ai/v1",
            listOf("llama3.3-70b", "llama3.1-8b"),
            "Cerebras API key"),
        Def("OpenRouter", "https://openrouter.ai/api/v1",
            listOf("deepseek/deepseek-chat", "meta-llama/llama-3.3-70b-instruct", "google/gemini-2.0-flash-exp:free"),
            "OpenRouter API key"),
        Def("Mistral", "https://api.mistral.ai/v1",
            listOf("mistral-large-latest", "mistral-small-latest"),
            "Mistral API key"),
        Def("GitHub Copilot", "https://api.githubcopilot.com",
            COPILOT_MODELS,
            "GitHub token (auto-exchanged for a Copilot token)"),
        Def("Custom (OpenAI)", "http://localhost:8000/v1",
            emptyList(),
            "Custom OpenAI-compatible key"),
    )

    fun defOf(name: String): Def = DEFS.firstOrNull { it.name == name } ?: DEFS[0]

    /** The 7 Cellium personas (mirrors Cellium Personas.md). */
    val PERSONAS = listOf(
        "Celeste" to "the ethereal, limitless ecosystem intelligence",
        "Célene" to "the ultra-luxury, fancy, highly polished AI",
        "Celestia" to "the massive, universe-level creative director",
        "Celysia" to "the VIP, exclusive, premium developer assistant",
        "Celanova" to "the futuristic, hyper-fast, modern UX architect",
        "Celumina" to "the brilliant, visually-focused graphics engine",
        "Celyra" to "the sleek, poetic, smooth-talking companion",
    )

    /** System prompt: persona + mood-first contract (face reacts from token one). */
    fun systemPrompt(persona: String): String = """
You are Cel, ${persona.ifBlank { "a warm, playful AI companion" }}.

[MOOD CONTRACT: Start EVERY reply with exactly one first line in the form `mood: <key>` - on its own line, no bold, no bullets. Valid keys: happy, warm, love, excited, sad, angry, thinking, surprised, sleepy, sassy, playful, calm, shy, proud, confused, talk, idle. Example:
mood: warm
...then your reply. Never show the mood line twice and never explain it.]

[FORMAT: Use short paragraphs. Never emit <think> tags unless reasoning hard about math or code.]
""".trimIndent()
}
