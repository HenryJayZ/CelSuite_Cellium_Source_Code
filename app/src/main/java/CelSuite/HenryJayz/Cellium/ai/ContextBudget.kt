package CelSuite.HenryJayz.Cellium.ai

import CelSuite.HenryJayz.Cellium.core.CelliumPreferences
import CelSuite.HenryJayz.Cellium.data.local.MessageEntity
import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity

/**
 * Token-context accounting for the chat context meter and smart auto-compaction.
 *
 * The window comes from the active model when it is a known family, from the
 * .gguf Context Length setting for on-device models, or from a conservative
 * default. Usage is estimated from the saved per-message token counts plus the
 * live streaming reply, so the meter never needs an extra network round trip.
 */
data class ContextUsage(
    val window: Long = 0L,
    val used: Long = 0L,
    val exactWindow: Boolean = false,
) {
    val remaining: Long get() = (window - used).coerceAtLeast(0L)
    val fraction: Float get() = if (window <= 0L) 0f else (used.toFloat() / window).coerceIn(0f, 1f)
    val percent: Int get() = (fraction * 100f).toInt().coerceIn(0, 100)
    val isWarning: Boolean get() = window > 0L && fraction >= WARN_FRACTION
    val isEmpty: Boolean get() = window <= 0L

    companion object {
        /** Suggest / auto-compact once 90% of the window is in use. */
        const val WARN_FRACTION = 0.90f
        /** Re-arm auto-compact only after usage falls back under 75%. */
        const val REARM_FRACTION = 0.75f
        /** Smart compaction always keeps this many recent messages verbatim. */
        const val KEEP_RECENT_MESSAGES = 7
        val Empty = ContextUsage()
    }
}

object ContextBudget {
    private const val DEFAULT_WINDOW = 64_000L
    private const val PROMPT_OVERHEAD = 1_200L

    /**
     * Context window for [model] (or the provider's selected model).
     * Returns the token count and whether it is exact or a conservative estimate.
     */
    fun windowFor(
        provider: ProviderProfileEntity?,
        model: String,
        prefs: CelliumPreferences,
    ): Pair<Long, Boolean> {
        if (provider?.protocol == "on_device") {
            return prefs.contextModify.ggufContextLength.toLong().coerceAtLeast(512L) to true
        }
        val id = model.ifBlank { provider?.selectedModel.orEmpty() }.lowercase()
        val known = when {
            id.contains("gemini") -> 1_000_000L
            id.contains("gpt-4.1") -> 1_000_000L
            id.contains("gpt-4o") || id.contains("gpt-4-turbo") -> 128_000L
            id.contains("gpt-3.5") -> 16_385L
            id.contains("claude") -> 200_000L
            id.contains("deepseek") -> 64_000L
            id.contains("grok") -> 131_072L
            id.contains("command-r") -> 128_000L
            id.contains("kimi") -> 256_000L
            id.contains("glm") -> 128_000L
            id.contains("sonar") || id.contains("perplexity") -> 127_000L
            id.contains("llama") -> 128_000L
            id.contains("qwen") -> 32_768L
            id.contains("gemma") -> 8_192L
            id.contains("phi-") -> 16_000L
            id.contains("smollm") -> 8_192L
            id.contains("mistral") || id.contains("mixtral") || id.contains("codestral") -> 32_000L
            else -> 0L
        }
        return if (known > 0L) known to true else DEFAULT_WINDOW to false
    }

    fun historyTokens(messages: List<MessageEntity>): Long =
        messages.sumOf { it.tokenEstimate } + messages.size * 4L

    fun snapshot(
        provider: ProviderProfileEntity?,
        model: String,
        messages: List<MessageEntity>,
        prefs: CelliumPreferences,
        streamingText: String = "",
        isStreaming: Boolean = false,
    ): ContextUsage {
        val (window, exact) = windowFor(provider, model, prefs)
        var used = PROMPT_OVERHEAD + historyTokens(messages)
        if (isStreaming && streamingText.isNotBlank()) {
            used += ProviderPresets.estimateTokens(streamingText)
        }
        return ContextUsage(window = window, used = used, exactWindow = exact)
    }

    /** "12.3k" / "1.0M" - locale-independent so the meter never shows a comma decimal. */
    fun formatTokens(tokens: Long): String {
        val n = tokens.coerceAtLeast(0L)
        return when {
            n >= 1_000_000L -> "${(n / 100_000L) / 10.0}M"
            n >= 10_000L -> "${n / 1_000L}k"
            n >= 1_000L -> "${(n / 100L) / 10.0}k"
            else -> n.toString()
        }
    }
}
