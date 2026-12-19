package CelSuite.HenryJayz.Cellium.ai

import CelSuite.HenryJayz.Cellium.data.local.ProviderProfileEntity

data class ProviderCatalogEntry(
    val id: String,
    val name: String,
    val iconKey: String,
    val category: String,
    val protocol: String = "openai",
    val baseUrl: String,
    val defaultModel: String,
    val sampleModels: List<String> = if (defaultModel.isBlank()) emptyList() else listOf(defaultModel),
    val requiresKey: Boolean = true,
    val popular: Boolean = false,
) {
    fun toEntity(existingKey: String = ""): ProviderProfileEntity = ProviderProfileEntity(
        id = id,
        name = name,
        badge = iconKey,
        protocol = protocol,
        baseUrl = baseUrl,
        apiKey = existingKey,
        selectedModel = if (requiresKey) "" else defaultModel,
        cachedModelsJson = if (requiresKey) "[]" else ProviderPresets.encodeModels(sampleModels),
        requiresKey = requiresKey,
        isCustom = id == ProviderPresets.ID_CUSTOM,
    )
}

/**
 * 210+ AI Provider Catalog for Cel.Cellium Android.
 * Keyed providers NEVER hardcode stale model presets - models are always live-fetched from the user's API key.
 */
object ProviderCatalog {

    val POPULAR_PROVIDERS: List<ProviderCatalogEntry> = listOf(
        ProviderCatalogEntry(
            id = ProviderPresets.ID_POLLINATIONS_FREE,
            name = "Pollinations AI (Free · No Key)",
            iconKey = "sparkle",
            category = "Free",
            baseUrl = "https://text.pollinations.ai/openai",
            defaultModel = "openai-fast",
            sampleModels = listOf("openai-fast"),
            requiresKey = false,
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_ON_DEVICE,
            name = "On-Device Offline AI (.gguf / .task)",
            iconKey = "phone",
            category = "Offline",
            protocol = "on_device",
            baseUrl = "local://on-device-llm",
            defaultModel = "No local model loaded",
            sampleModels = emptyList(),
            requiresKey = false,
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_OPENROUTER,
            name = "OpenRouter",
            iconKey = "globe",
            category = "Aggregator",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_GROQ,
            name = "Groq",
            iconKey = "bolt",
            category = "Fast",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_OPENAI,
            name = "OpenAI",
            iconKey = "brain",
            category = "Frontier",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_GEMINI,
            name = "Google AI (BYOK)",
            iconKey = "diamond",
            category = "Frontier",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_DEEPSEEK,
            name = "DeepSeek",
            iconKey = "code",
            category = "Frontier",
            baseUrl = "https://api.deepseek.com/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_ANTHROPIC,
            name = "Anthropic Claude",
            iconKey = "verified",
            category = "Frontier",
            protocol = "anthropic",
            baseUrl = "https://api.anthropic.com/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_MISTRAL,
            name = "Mistral AI",
            iconKey = "waves",
            category = "Frontier",
            baseUrl = "https://api.mistral.ai/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_XAI,
            name = "xAI Grok",
            iconKey = "rocket",
            category = "Frontier",
            baseUrl = "https://api.x.ai/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_TOGETHER,
            name = "Together AI",
            iconKey = "hub",
            category = "Fast",
            baseUrl = "https://api.together.xyz/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_CEREBRAS,
            name = "Cerebras",
            iconKey = "fire",
            category = "Fast",
            baseUrl = "https://api.cerebras.ai/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_SAMBANOVA,
            name = "SambaNova",
            iconKey = "server",
            category = "Fast",
            baseUrl = "https://api.sambanova.ai/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_HUGGINGFACE,
            name = "HuggingFace Router",
            iconKey = "bot",
            category = "Aggregator",
            baseUrl = "https://router.huggingface.co/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_fireworks",
            name = "Fireworks AI",
            iconKey = "fire",
            category = "Fast",
            baseUrl = "https://api.fireworks.ai/inference/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_perplexity",
            name = "Perplexity Sonar",
            iconKey = "explore",
            category = "Frontier",
            baseUrl = "https://api.perplexity.ai",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_nvidia_nim",
            name = "NVIDIA NIM",
            iconKey = "server",
            category = "Fast",
            baseUrl = "https://integrate.api.nvidia.com/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_sandbase",
            name = "SandBase",
            iconKey = "cloud",
            category = "Aggregator",
            baseUrl = "https://api.sandbase.ai/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_chatanywhere",
            name = "ChatAnywhere",
            iconKey = "hub",
            category = "Aggregator",
            baseUrl = "https://api.chatanywhere.tech/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_nova",
            name = "Amazon Nova",
            iconKey = "sparkle",
            category = "Frontier",
            baseUrl = "https://api.nova.amazon.com/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_sarvam",
            name = "Sarvam AI",
            iconKey = "language",
            category = "Regional",
            baseUrl = "https://api.sarvam.ai/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_zai",
            name = "Z.AI (GLM)",
            iconKey = "brain",
            category = "Frontier",
            baseUrl = "https://api.z.ai/api/paas/v4",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_kilo",
            name = "Kilo Gateway",
            iconKey = "hub",
            category = "Aggregator",
            baseUrl = "https://api.kilo.ai/api/gateway",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_ovhcloud",
            name = "OVHcloud AI Endpoints",
            iconKey = "cloud",
            category = "Regional",
            baseUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_github_models",
            name = "GitHub Models",
            iconKey = "code",
            category = "Free",
            baseUrl = "https://models.inference.ai.azure.com",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_cohere",
            name = "Cohere",
            iconKey = "hub",
            category = "Frontier",
            baseUrl = "https://api.cohere.ai/compatibility/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_ollama_lan",
            name = "Ollama (Local / LAN)",
            iconKey = "router",
            category = "Local",
            baseUrl = "http://127.0.0.1:11434/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            requiresKey = false,
            popular = true,
        ),
        ProviderCatalogEntry(
            id = "preset_lmstudio_lan",
            name = "LM Studio (Local / LAN)",
            iconKey = "computer",
            category = "Local",
            baseUrl = "http://127.0.0.1:1234/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            requiresKey = false,
            popular = true,
        ),
        ProviderCatalogEntry(
            id = ProviderPresets.ID_CUSTOM,
            name = "Custom OpenAI Endpoint",
            iconKey = "router",
            category = "Local",
            baseUrl = "http://127.0.0.1:11434/v1",
            defaultModel = "",
            sampleModels = emptyList(),
            requiresKey = false,
            popular = true,
        ),
    )

    private fun p(
        id: String,
        name: String,
        category: String,
        url: String,
        @Suppress("UNUSED_PARAMETER") model: String,
        icon: String = "hub",
        requiresKey: Boolean = true,
        protocol: String = "openai",
    ) = ProviderCatalogEntry(
        id = "cat_$id",
        name = name,
        iconKey = icon,
        category = category,
        protocol = protocol,
        baseUrl = url,
        defaultModel = "",
        sampleModels = emptyList(),
        requiresKey = requiresKey,
        popular = false,
    )

    private val EXTENDED_PROVIDERS: List<ProviderCatalogEntry> = listOf(
        // Fast Inference & Specialized Silicon (25)
        p("deepinfra", "DeepInfra", "Fast", "https://api.deepinfra.com/v1/openai", "meta-llama/Llama-3.3-70B-Instruct", "bolt"),
        p("hyperbolic", "Hyperbolic", "Fast", "https://api.hyperbolic.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct", "bolt"),
        p("novita", "Novita AI", "Fast", "https://api.novita.ai/v3/openai", "meta-llama/llama-3.3-70b-instruct", "bolt"),
        p("nebius", "Nebius AI Studio", "Fast", "https://api.studio.nebius.ai/v1", "meta-llama/Llama-3.3-70B-Instruct", "server"),
        p("lepton", "Lepton AI", "Fast", "https://llama3-1-70b.lepton.run/api/v1", "llama3-1-70b", "bolt"),
        p("baseten", "Baseten", "Fast", "https://inference.baseten.co/v1", "meta-llama/Llama-3.3-70B-Instruct", "server"),
        p("featherless", "Featherless AI", "Fast", "https://api.featherless.ai/v1", "meta-llama/Meta-Llama-3.1-70B-Instruct", "bolt"),
        p("kluster", "Kluster AI", "Fast", "https://api.kluster.ai/v1", "klusterai/Meta-Llama-3.3-70B-Instruct-Turbo", "bolt"),
        p("lambda_labs", "Lambda Labs", "Fast", "https://api.lambdalabs.com/v1", "llama3.3-70b-instruct-fp8", "server"),
        p("parasail", "Parasail", "Fast", "https://api.parasail.io/v1", "meta-llama/Llama-3.3-70B-Instruct", "bolt"),
        p("crusoe", "Crusoe Cloud", "Fast", "https://api.crusoe.ai/v1", "meta-llama/Llama-3.3-70B-Instruct", "server"),
        p("chutes", "Chutes AI", "Fast", "https://llm.chutes.ai/v1", "deepseek-ai/DeepSeek-V3-0324", "bolt"),
        p("friendli", "FriendliAI", "Fast", "https://inference.friendli.ai/v1", "meta-llama-3.3-70b-instruct", "bolt"),
        p("octoai", "OctoAI", "Fast", "https://text.octoai.run/v1", "meta-llama-3.1-70b-instruct", "bolt"),
        p("anyscale", "Anyscale Endpoints", "Fast", "https://api.endpoints.anyscale.com/v1", "meta-llama/Meta-Llama-3-70B-Instruct", "bolt"),
        p("modal", "Modal vLLM", "Fast", "https://api.modal.com/v1", "meta-llama/Llama-3.3-70B-Instruct", "server"),
        p("runpod", "RunPod Serverless", "Fast", "https://api.runpod.ai/v2/openai/v1", "meta-llama/Llama-3.3-70B-Instruct", "server"),
        p("replicate", "Replicate OpenAI Proxy", "Fast", "https://openai-proxy.replicate.com/v1", "meta/meta-llama-3-70b-instruct", "server"),
        p("fal_openrouter", "Fal.ai Any-LLM", "Fast", "https://fal.run/fal-ai/any-llm/v1", "google/gemini-2.5-flash", "bolt"),
        p("predibase", "Predibase", "Fast", "https://serving.app.predibase.com/v1", "llama-3-1-70b-instruct", "server"),
        p("vast_ai", "Vast.ai Serverless", "Fast", "https://run.vast.ai/v1", "llama-3.3-70b", "server"),
        p("tensordock", "TensorDock Inference", "Fast", "https://api.tensordock.com/v1", "llama-3.3-70b", "server"),
        p("cudo", "Cudo Compute AI", "Fast", "https://inference.cudocompute.com/v1", "llama-3.3-70b", "server"),
        p("vultr", "Vultr Serverless Inference", "Fast", "https://api.vultrinference.com/v1", "llama2-13b-chat-Q5_K_M", "server"),
        p("scaleway", "Scaleway Generative APIs", "Fast", "https://api.scaleway.ai/v1", "llama-3.3-70b-instruct", "cloud"),

        // Aggregators, Gateways & Routers (35)
        p("aimlapi", "AI/ML API", "Aggregator", "https://api.aimlapi.com/v1", "gpt-4o-mini", "hub"),
        p("siliconflow", "SiliconFlow", "Aggregator", "https://api.siliconflow.cn/v1", "deepseek-ai/DeepSeek-V3", "hub"),
        p("siliconflow_intl", "SiliconFlow Global", "Aggregator", "https://api.siliconflow.com/v1", "deepseek-ai/DeepSeek-V3", "hub"),
        p("requesty", "Requesty Router", "Aggregator", "https://router.requesty.ai/v1", "openai/gpt-4o-mini", "hub"),
        p("glama", "Glama Gateway", "Aggregator", "https://glama.ai/api/gateway/openai/v1", "gpt-4o-mini", "hub"),
        p("unify", "Unify AI Router", "Aggregator", "https://api.unify.ai/v0", "gpt-4o@openai", "hub"),
        p("portkey", "Portkey AI Gateway", "Aggregator", "https://api.portkey.ai/v1", "gpt-4o-mini", "hub"),
        p("helicone", "Helicone AI Gateway", "Aggregator", "https://ai-gateway.helicone.ai/v1", "gpt-4o-mini", "hub"),
        p("openpipe", "OpenPipe", "Aggregator", "https://app.openpipe.ai/api/v1", "gpt-4o-mini", "hub"),
        p("martian", "Martian Model Router", "Aggregator", "https://withmartian.com/api/openai/v1", "router", "hub"),
        p("notdiamond", "Not Diamond Router", "Aggregator", "https://api.notdiamond.ai/v2", "gpt-4o-mini", "hub"),
        p("edenai", "Eden AI", "Aggregator", "https://api.edenai.run/v2/llm", "openai/gpt-4o-mini", "hub"),
        p("avalai", "AvalAI", "Aggregator", "https://api.avalai.ir/v1", "gpt-4o-mini", "hub"),
        p("oneapi", "One-API Hub", "Aggregator", "https://api.one-api.dev/v1", "gpt-4o-mini", "hub"),
        p("newapi", "New-API Gateway", "Aggregator", "https://api.newapi.pro/v1", "gpt-4o-mini", "hub"),
        p("litellm_cloud", "LiteLLM Proxy", "Aggregator", "http://127.0.0.1:4000/v1", "gpt-4o-mini", "router", false),
        p("cloudflare_gw", "Cloudflare AI Gateway", "Aggregator", "https://gateway.ai.cloudflare.com/v1", "@cf/meta/llama-3.3-70b-instruct-fp8-fast", "cloud"),
        p("vercel_gw", "Vercel AI Gateway", "Aggregator", "https://ai-gateway.vercel.sh/v1", "openai/gpt-4o-mini", "cloud"),
        p("netlify_ai", "Netlify AI Gateway", "Aggregator", "https://api.netlify.com/ai/v1", "gpt-4o-mini", "cloud"),
        p("kong_ai", "Kong AI Gateway", "Aggregator", "http://127.0.0.1:8000/v1", "gpt-4o-mini", "router", false),
        p("bifrost", "Bifrost AI Gateway", "Aggregator", "https://api.bifrost.ai/v1", "gpt-4o-mini", "hub"),
        p("poe_api", "Poe Creator API", "Aggregator", "https://api.poe.com/v1", "Claude-Sonnet-4", "hub"),
        p("nano_gpt", "NanoGPT", "Aggregator", "https://nano-gpt.com/api/v1", "chatgpt-4o-latest", "hub"),
        p("venice", "Venice AI (Private)", "Aggregator", "https://api.venice.ai/api/v1", "llama-3.3-70b", "shield"),
        p("arliai", "ArliAI", "Aggregator", "https://api.arliai.com/v1", "Mistral-Nemo-12B-Instruct-2407", "hub"),
        p("mancer", "Mancer Tech", "Aggregator", "https://neuro.mancer.tech/oai/v1", "mytholite", "hub"),
        p("infermatic", "Infermatic AI", "Aggregator", "https://api.totalgpt.ai/v1", "Llama-3.3-70B-Instruct", "hub"),
        p("targon", "Targon (Bittensor)", "Aggregator", "https://api.targon.com/v1", "meta-llama/Llama-3.3-70B-Instruct", "hub"),
        p("corcel", "Corcel (Bittensor)", "Aggregator", "https://api.corcel.io/v1", "cortext-ultra", "hub"),
        p("akash_chat", "Akash Chat API", "Free", "https://chatapi.akash.network/api/v1", "Meta-Llama-3-3-70B-Instruct", "sparkle"),
        p("redpill", "RedPill AI", "Aggregator", "https://api.red-pill.ai/v1", "gpt-4o-mini", "hub"),
        p("api2d", "API2D", "Aggregator", "https://oa.api2d.net/v1", "gpt-4o-mini", "hub"),
        p("ohmygpt", "OhMyGPT", "Aggregator", "https://api.ohmygpt.com/v1", "gpt-4o-mini", "hub"),
        p("closeai", "CloseAI Proxy", "Aggregator", "https://api.openai-proxy.org/v1", "gpt-4o-mini", "hub"),

        // Frontier, Coding, Research & Specialized Models (35)
        p("ai21", "AI21 Labs (Jamba)", "Frontier", "https://api.ai21.com/studio/v1", "jamba-1.5-large", "brain"),
        p("reka", "Reka AI", "Frontier", "https://api.reka.ai/v1", "reka-core", "brain"),
        p("aleph_alpha", "Aleph Alpha (Pharia)", "Frontier", "https://api.aleph-alpha.com/v1", "luminous-supreme-control", "brain"),
        p("inflection", "Inflection Pi API", "Frontier", "https://api.inflection.ai/external/api/inference/v1", "inflection_3_pi", "sparkle"),
        p("inception", "Inception Labs (Mercury)", "Fast", "https://api.inceptionlabs.ai/v1", "mercury-coder-small", "bolt"),
        p("codestral_direct", "Mistral Codestral", "Frontier", "https://codestral.mistral.ai/v1", "codestral-latest", "code"),
        p("magic_dev", "Magic.dev", "Frontier", "https://api.magic.dev/v1", "ltm-2-mini", "code"),
        p("poolside", "Poolside AI", "Frontier", "https://api.poolside.ai/v1", "malibu", "code"),
        p("cognition", "Cognition Devin API", "Frontier", "https://api.cognition.ai/v1", "devin-v2", "code"),
        p("supermaven", "Supermaven", "Frontier", "https://api.supermaven.com/v1", "babble", "code"),
        p("morph", "Morph Fast Apply", "Fast", "https://api.morphllm.com/v1", "morph-v2", "code"),
        p("relace", "Relace Code Merge", "Fast", "https://instantapply.endpoint.relace.run/v1", "relace-apply-2.5", "code"),
        p("exa_chat", "Exa Answer API", "Frontier", "https://api.exa.ai/v1", "exa", "explore"),
        p("tavily_llm", "Tavily Research", "Frontier", "https://api.tavily.com/v1", "tavily-research", "explore"),
        p("you_com", "You.com Smart API", "Frontier", "https://chat-api.you.com/v1", "smart", "explore"),
        p("kagi_fastgpt", "Kagi FastGPT", "Frontier", "https://kagi.com/api/v0", "fastgpt", "explore"),
        p("allenai", "AllenAI (OLMo / Tulu)", "Frontier", "https://api.allenai.org/v1", "olmo-2-32b-instruct", "science"),
        p("writer_palmyra", "Writer Palmyra", "Enterprise", "https://api.writer.com/v1", "palmyra-x-004", "verified"),
        p("liquid_ai", "Liquid AI (LFM)", "Frontier", "https://labs.liquid.ai/api/v1", "lfm-7b", "waves"),
        p("cartesia", "Cartesia Reasoning", "Fast", "https://api.cartesia.ai/v1", "sonic-text", "music"),
        p("character_ai", "Character.AI OpenCompat", "Frontier", "https://api.character.ai/v1", "character-v2", "heart"),
        p("chai_research", "Chai Research", "Frontier", "https://api.chai-research.com/v1", "chai-1", "heart"),
        p("dreamgen", "DreamGen", "Frontier", "https://dreamgen.com/api/openai/v1", "lucid-v1-medium", "sparkle"),
        p("novelai", "NovelAI Text", "Frontier", "https://text.novelai.net/oa/v1", "kayra-v1", "brush"),
        p("sudowrite", "Sudowrite", "Frontier", "https://api.sudowrite.com/v1", "muse", "brush"),
        p("gooseai", "GooseAI", "Fast", "https://api.goose.ai/v1", "gpt-neo-20b", "bolt"),
        p("forefront", "Forefront AI", "Fast", "https://api.forefront.ai/v1", "llama-3-70b", "bolt"),
        p("monsterapi", "MonsterAPI", "Fast", "https://llm.monsterapi.ai/v1", "meta-llama/Meta-Llama-3-8B-Instruct", "bolt"),
        p("segmind", "Segmind LLM", "Fast", "https://api.segmind.com/v1", "llama-3-70b", "bolt"),
        p("deepgram_llm", "Deepgram Aura Agent", "Fast", "https://api.deepgram.com/v1", "nova-agent", "music"),
        p("assemblyai_lemur", "AssemblyAI LeMUR", "Frontier", "https://api.assemblyai.com/lemur/v3", "claude3_5_sonnet", "music"),
        p("elevenlabs_conv", "ElevenLabs Agent", "Frontier", "https://api.elevenlabs.io/v1", "eleven-agent", "music"),
        p("hume_evi", "Hume EVI", "Frontier", "https://api.hume.ai/v1", "evi-2", "heart"),
        p("vapi_llm", "Vapi Voice LLM", "Fast", "https://api.vapi.ai/v1", "gpt-4o-mini", "music"),
        p("livekit_llm", "LiveKit Agents", "Fast", "https://cloud.livekit.io/v1", "gpt-4o-mini", "wave"),

        // Regional & Global AI Leaders (50)
        p("qwen_intl", "Alibaba Qwen (DashScope Global)", "Regional", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", "qwen-max", "language"),
        p("qwen_cn", "Alibaba DashScope (CN)", "Regional", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus", "language"),
        p("moonshot_kimi", "Moonshot AI (Kimi)", "Regional", "https://api.moonshot.cn/v1", "moonshot-v1-8k", "language"),
        p("moonshot_global", "Moonshot AI Global", "Regional", "https://api.moonshot.ai/v1", "kimi-k2-0711-preview", "language"),
        p("zhipu_glm", "Zhipu AI (GLM-4)", "Regional", "https://open.bigmodel.cn/api/paas/v4", "glm-4-plus", "language"),
        p("zeroone_yi", "01.AI (Yi Lightning)", "Regional", "https://api.lingyiwanwu.com/v1", "yi-lightning", "language"),
        p("minimax_global", "MiniMax Global", "Regional", "https://api.minimaxi.chat/v1", "MiniMax-Text-01", "language"),
        p("minimax_cn", "MiniMax CN", "Regional", "https://api.minimax.chat/v1", "abab6.5s-chat", "language"),
        p("baichuan", "Baichuan AI", "Regional", "https://api.baichuan-ai.com/v1", "Baichuan4", "language"),
        p("stepfun", "StepFun (Step-2)", "Regional", "https://api.stepfun.com/v1", "step-2-16k", "language"),
        p("doubao_ark", "ByteDance Volcengine (Doubao)", "Regional", "https://ark.cn-beijing.volces.com/api/v3", "doubao-1-5-pro-32k", "language"),
        p("byteplus", "BytePlus ModelArk", "Regional", "https://ark.ap-southeast.bytepluses.com/api/v3", "skylark-pro", "language"),
        p("hunyuan", "Tencent Hunyuan", "Regional", "https://api.hunyuan.cloud.tencent.com/v1", "hunyuan-turbo", "language"),
        p("qianfan", "Baidu Qianfan (ERNIE)", "Regional", "https://qianfan.baidubce.com/v2", "ernie-4.0-turbo-8k", "language"),
        p("spark_xfyun", "iFlytek Spark", "Regional", "https://spark-api-open.xf-yun.com/v1", "generalv3.5", "language"),
        p("sensetime", "SenseTime SenseNova", "Regional", "https://api.sensenova.cn/compatible-mode/v1", "SenseChat-5", "language"),
        p("internlm", "Shanghai AI Lab (InternLM)", "Regional", "https://internlm-chat.intern-ai.org.cn/puyu/api/v1", "internlm2.5-latest", "science"),
        p("modelscope", "ModelScope Inference", "Regional", "https://api-inference.modelscope.cn/v1", "Qwen/Qwen2.5-72B-Instruct", "language"),
        p("ppinfra", "PPIO Cloud AI", "Regional", "https://api.ppinfra.com/v3/openai", "deepseek/deepseek-r1", "server"),
        p("infini_ai", "Infini-AI (GenStudio)", "Regional", "https://cloud.infini-ai.com/maas/v1", "deepseek-r1", "server"),
        p("qiniu_ai", "Qiniu AI", "Regional", "https://api.qnaigc.com/v1", "deepseek-v3", "cloud"),
        p("gitee_ai", "Gitee AI Serverless", "Regional", "https://ai.gitee.com/v1", "DeepSeek-R1", "code"),
        p("upstage_solar", "Upstage Solar (Korea)", "Regional", "https://api.upstage.ai/v1/solar", "solar-pro", "language"),
        p("naver_clova", "NAVER HyperCLOVA X", "Regional", "https://clovastudio.stream.ntruss.com/v1", "HCX-003", "language"),
        p("kakao_kanana", "Kakao Kanana", "Regional", "https://api.kakaobrain.com/v1", "kanana-instruct", "language"),
        p("sakana_ai", "Sakana AI (Japan)", "Regional", "https://api.sakana.ai/v1", "evo-llm-jp", "science"),
        p("elyza", "ELYZA (Japan)", "Regional", "https://api.elyza.ai/v1", "elyza-japanese-llama-3-70b", "language"),
        p("plamo", "Preferred Networks PLaMo", "Regional", "https://platform.preferredai.jp/api/completion/v1", "plamo-2.0-prime", "language"),
        p("rakuten_ai", "Rakuten AI", "Regional", "https://api.rakuten.ai/v1", "rakuten-ai-2.0", "language"),
        p("krutrim", "Ola Krutrim (India)", "Regional", "https://cloud.olakrutrim.com/v1", "Krutrim-spectre-v2", "language"),
        p("bharatgpt", "CoRover BharatGPT", "Regional", "https://api.bharatgpt.ai/v1", "bharatgpt-mini", "language"),
        p("jais_core42", "Core42 Jais (UAE)", "Regional", "https://api.core42.ai/v1", "jais-30b-chat", "language"),
        p("inception_uae", "G42 Inception", "Regional", "https://api.inceptionai.ae/v1", "jais-adapted-70b", "language"),
        p("allam_sdaia", "ALLaM (Saudi Arabia)", "Regional", "https://api.allam.sa/v1", "allam-2-7b", "language"),
        p("silo_ai", "AMD Silo AI (Nordics)", "Regional", "https://api.silo.ai/v1", "viking-33b", "language"),
        p("lighton", "LightOn Paradigm (EU)", "Regional", "https://api.lighton.ai/v1", "alfred-40b", "language"),
        p("ionos_ai", "IONOS AI Model Hub (DE)", "Regional", "https://openai.inference.de-txl.ionos.com/v1", "meta-llama/Meta-Llama-3.1-70B-Instruct", "cloud"),
        p("exoscale_ai", "Exoscale AI (Swiss)", "Regional", "https://api.exoscale.com/ai/v1", "llama-3.3-70b", "cloud"),
        p("infomaniak", "Infomaniak Swiss AI", "Regional", "https://api.infomaniak.com/1/ai/openai/v1", "llama3", "shield"),
        p("hetzner_ai", "Hetzner AI Proxy", "Regional", "https://ai.hetzner.cloud/v1", "llama-3.3-70b", "cloud"),
        p("maritaca_sabia", "Maritaca AI Sabiá (Brazil)", "Regional", "https://chat.maritaca.ai/api", "sabia-3", "language"),
        p("latam_gpt", "LatamGPT", "Regional", "https://api.latamgpt.org/v1", "latamgpt-70b", "language"),
        p("lelapa_ai", "Lelapa AI (Africa)", "Regional", "https://api.lelapa.ai/v1", "inkuba-lm", "language"),
        p("sealion", "AI Singapore SEA-LION", "Regional", "https://api.sea-lion.ai/v1", "aisingapore/gemma2-9b-cpt-sea-lionv3-instruct", "language"),
        p("typhoon", "SCB 10X Typhoon (Thailand)", "Regional", "https://api.opentyphoon.ai/v1", "typhoon-v2-70b-instruct", "language"),
        p("vinai_phogpt", "VinAI PhoGPT (Vietnam)", "Regional", "https://api.vinai.io/v1", "phogpt-4b-chat", "language"),
        p("yandex_gpt", "YandexGPT", "Regional", "https://llm.api.cloud.yandex.net/v1", "yandexgpt-latest", "language"),

        // Enterprise Clouds & Managed Infrastructure (40)
        p("azure_openai", "Microsoft Azure OpenAI", "Enterprise", "https://YOUR_RESOURCE.openai.azure.com/openai/v1", "gpt-4o", "cloud"),
        p("azure_foundry", "Azure AI Foundry", "Enterprise", "https://YOUR_PROJECT.services.ai.azure.com/models", "DeepSeek-R1", "cloud"),
        p("aws_bedrock", "AWS Bedrock Access Gateway", "Enterprise", "https://bedrock-runtime.us-east-1.amazonaws.com/openai/v1", "anthropic.claude-3-5-sonnet", "cloud"),
        p("vertex_ai", "Google Cloud Vertex AI", "Enterprise", "https://us-central1-aiplatform.googleapis.com/v1beta1/projects/PROJECT/locations/us-central1/endpoints/openapi", "google/gemini-2.5-flash", "cloud"),
        p("oracle_oci", "Oracle OCI GenAI", "Enterprise", "https://inference.generativeai.us-chicago-1.oci.oraclecloud.com/20231130", "cohere.command-r-plus", "cloud"),
        p("ibm_watsonx", "IBM watsonx.ai", "Enterprise", "https://us-south.ml.cloud.ibm.com/ml/v1", "ibm/granite-3-8b-instruct", "cloud"),
        p("databricks", "Databricks Foundation Models", "Enterprise", "https://YOUR_WORKSPACE.cloud.databricks.com/serving-endpoints", "databricks-meta-llama-3-3-70b-instruct", "cloud"),
        p("snowflake_cortex", "Snowflake Cortex", "Enterprise", "https://YOUR_ACCOUNT.snowflakecomputing.com/api/v2/cortex/inference:complete", "llama3.3-70b", "cloud"),
        p("cloudflare_workers", "Cloudflare Workers AI", "Enterprise", "https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1", "@cf/meta/llama-3.3-70b-instruct-fp8-fast", "cloud"),
        p("digitalocean_genai", "DigitalOcean GenAI", "Enterprise", "https://inference.do-ai.run/v1", "llama3.3-70b-instruct", "cloud"),
        p("linode_akamai", "Akamai Cloud AI", "Enterprise", "https://api.akamai.ai/v1", "llama-3.3-70b", "cloud"),
        p("heroku_ai", "Heroku Managed Inference", "Enterprise", "https://us.inference.heroku.com/v1", "claude-3-7-sonnet", "cloud"),
        p("fly_gpu", "Fly.io GPU Inference", "Enterprise", "https://api.fly.dev/ai/v1", "llama-3.3-70b", "cloud"),
        p("render_ai", "Render AI Endpoint", "Enterprise", "https://ai.onrender.com/v1", "llama-3.3-70b", "cloud"),
        p("railway_ai", "Railway Model Endpoint", "Enterprise", "https://ai.up.railway.app/v1", "llama-3.3-70b", "cloud"),
        p("supabase_ai", "Supabase Edge AI", "Enterprise", "https://YOUR_REF.supabase.co/functions/v1", "gte-small", "cloud"),
        p("fastly_ai", "Fastly AI Accelerator", "Enterprise", "https://api.fastly.com/ai/v1", "gpt-4o-mini", "cloud"),
        p("sap_ai_core", "SAP AI Core", "Enterprise", "https://api.ai.prod.eu-central-1.aws.ml.hana.ondemand.com/v2", "gpt-4o", "cloud"),
        p("salesforce_einstein", "Salesforce Models API", "Enterprise", "https://api.salesforce.com/einstein/platform/v1", "sfdc_ai__DefaultOpenAIGPT4Omni", "cloud"),
        p("palantir_aip", "Palantir AIP", "Enterprise", "https://YOUR_STACK.palantirfoundry.com/api/v2", "gpt-4o", "cloud"),
        p("coreweave", "CoreWeave Cloud", "Enterprise", "https://inference.coreweave.com/v1", "meta-llama/Llama-3.3-70B-Instruct", "server"),
        p("fluidstack", "Fluidstack Inference", "Enterprise", "https://api.fluidstack.io/v1", "llama-3.3-70b", "server"),
        p("paperspace", "Paperspace Gradient", "Enterprise", "https://api.paperspace.com/v1", "llama-3.3-70b", "server"),
        p("latitude_sh", "Latitude.sh AI", "Enterprise", "https://api.latitude.sh/v1", "llama-3.3-70b", "server"),
        p("gcore_ai", "Gcore Everywhere Inference", "Enterprise", "https://api.gcore.com/inference/v1", "llama-3.3-70b", "server"),
        p("gmi_cloud", "GMI Cloud Inference", "Enterprise", "https://api.gmi-serving.com/v1", "deepseek-ai/DeepSeek-R1", "server"),
        p("centml", "CentML Serverless", "Enterprise", "https://api.centml.com/openai/v1", "meta-llama/Llama-3.3-70B-Instruct", "server"),
        p("tensorwave", "TensorWave (AMD MI300X)", "Enterprise", "https://api.tensorwave.com/v1", "llama-3.3-70b", "server"),
        p("hot_aisle", "Hot Aisle MI300X", "Enterprise", "https://api.hotaisle.app/v1", "llama-3.3-70b", "server"),
        p("voltage_park", "Voltage Park", "Enterprise", "https://api.voltagepark.com/v1", "llama-3.3-70b", "server"),
        p("hyperstack", "Hyperstack AI", "Enterprise", "https://api.hyperstack.cloud/v1", "llama-3.3-70b", "server"),
        p("ori_global", "Ori Global Cloud", "Enterprise", "https://api.ori.co/v1", "llama-3.3-70b", "server"),
        p("taiga_cloud", "Northern Data Taiga", "Enterprise", "https://api.taigacloud.com/v1", "llama-3.3-70b", "server"),
        p("scale_egp", "Scale AI Enterprise", "Enterprise", "https://api.egp.scale.com/v1", "gpt-4o", "cloud"),
        p("martian_ent", "Martian Enterprise", "Enterprise", "https://enterprise.withmartian.com/v1", "router-v2", "cloud"),
        p("contextual_ai", "Contextual AI RAG", "Enterprise", "https://api.contextual.ai/v1", "grounded-v2", "science"),
        p("vectara", "Vectara Boomerang", "Enterprise", "https://api.vectara.io/v2", "mockingbird-2.0", "science"),
        p("fixie_ai", "Fixie Ultravox", "Enterprise", "https://api.ultravox.ai/api/v1", "ultravox-70b", "music"),
        p("abacus_route", "Abacus.AI RouteLLM", "Enterprise", "https://routellm.abacus.ai/v1", "route-llm", "hub"),
        p("poe_enterprise", "Quora Poe Enterprise", "Enterprise", "https://enterprise.poe.com/v1", "Claude-Sonnet-4", "cloud"),

        // Self-Hosted, Local LAN & Open-Source Servers (45)
        p("vllm_local", "vLLM Server (LAN)", "Local", "http://127.0.0.1:8000/v1", "meta-llama/Llama-3.3-70B-Instruct", "router", false),
        p("llamacpp_server", "llama.cpp server (LAN)", "Local", "http://127.0.0.1:8080/v1", "local-gguf", "router", false),
        p("koboldcpp", "KoboldCpp (LAN)", "Local", "http://127.0.0.1:5001/v1", "koboldcpp", "router", false),
        p("oobabooga", "Text Generation WebUI (Oobabooga)", "Local", "http://127.0.0.1:5000/v1", "local-model", "router", false),
        p("jan_ai", "Jan.ai Local Server", "Local", "http://127.0.0.1:1337/v1", "llama-3.2-3b-instruct", "router", false),
        p("gpt4all", "GPT4All API Server", "Local", "http://127.0.0.1:4891/v1", "Meta-Llama-3-8B-Instruct", "router", false),
        p("localai", "LocalAI", "Local", "http://127.0.0.1:8080/v1", "gpt-4", "router", false),
        p("sglang", "SGLang Server", "Local", "http://127.0.0.1:30000/v1", "default", "router", false),
        p("tabbyapi", "TabbyAPI (ExLlamaV2)", "Local", "http://127.0.0.1:5000/v1", "exl2-model", "router", false),
        p("aphrodite", "Aphrodite Engine", "Local", "http://127.0.0.1:2242/v1", "local-model", "router", false),
        p("tgi_hf", "HuggingFace TGI", "Local", "http://127.0.0.1:8080/v1", "tgi", "router", false),
        p("mlx_lm", "Apple MLX-LM Server", "Local", "http://127.0.0.1:8080/v1", "mlx-community/Llama-3.2-3B-Instruct-4bit", "router", false),
        p("llamafile", "Mozilla Llamafile", "Local", "http://127.0.0.1:8080/v1", "LLaMA_CPP", "router", false),
        p("msty_local", "Msty Local Server", "Local", "http://127.0.0.1:10000/v1", "llama3.2", "router", false),
        p("anythingllm", "AnythingLLM Workspace", "Local", "http://127.0.0.1:3001/api/v1/openai", "workspace", "router", false),
        p("openwebui", "Open WebUI API", "Local", "http://127.0.0.1:3000/api", "llama3.2", "router", false),
        p("librechat", "LibreChat Endpoint", "Local", "http://127.0.0.1:3080/v1", "gpt-4o-mini", "router", false),
        p("lobechat", "LobeChat Proxy", "Local", "http://127.0.0.1:3210/api/openai/v1", "gpt-4o-mini", "router", false),
        p("dify_api", "Dify Workflow API", "Local", "http://127.0.0.1/v1", "dify-app", "router", true),
        p("flowise", "Flowise AI", "Local", "http://127.0.0.1:3000/api/v1", "flowise", "router", false),
        p("n8n_ai", "n8n AI Webhook", "Local", "http://127.0.0.1:5678/webhook/v1", "n8n-agent", "router", false),
        p("xinference", "Xorbits Xinference", "Local", "http://127.0.0.1:9997/v1", "qwen2.5-instruct", "router", false),
        p("gpustack", "GPUStack", "Local", "http://127.0.0.1:80/v1-openai", "llama3.2", "router", false),
        p("lmdeploy", "LMDeploy TurboMind", "Local", "http://127.0.0.1:23333/v1", "internlm2_5-7b-chat", "router", false),
        p("tensorrt_llm", "NVIDIA TensorRT-LLM", "Local", "http://127.0.0.1:8000/v1", "trt-llm", "router", false),
        p("triton_server", "NVIDIA Triton Server", "Local", "http://127.0.0.1:8000/v1", "ensemble", "router", false),
        p("fastchat", "LMSYS FastChat", "Local", "http://127.0.0.1:8000/v1", "vicuna-7b-v1.5", "router", false),
        p("mistral_rs", "mistral.rs Server", "Local", "http://127.0.0.1:1234/v1", "default", "router", false),
        p("candle_vllm", "Candle-vLLM (Rust)", "Local", "http://127.0.0.1:2000/v1", "default", "router", false),
        p("ramalama", "RamaLama Server", "Local", "http://127.0.0.1:8080/v1", "default", "router", false),
        p("docker_model", "Docker Model Runner", "Local", "http://127.0.0.1:12434/engines/v1", "ai/smollm2", "router", false),
        p("foundry_local", "Microsoft Foundry Local", "Local", "http://127.0.0.1:5272/v1", "phi-3.5-mini", "router", false),
        p("exo_cluster", "Exo Distributed LAN", "Local", "http://127.0.0.1:52415/v1", "llama-3.2-3b", "router", false),
        p("termux_ollama", "Termux Ollama (Android)", "Local", "http://127.0.0.1:11434/v1", "qwen2.5:1.5b", "terminal", false),
        p("termux_llama", "Termux llama-server", "Local", "http://127.0.0.1:8080/v1", "local.gguf", "terminal", false),
        p("pocketpal_bridge", "Local GGUF HTTP Bridge", "Local", "http://127.0.0.1:8081/v1", "gguf-local", "phone", false),
        p("tailscale_ollama", "Tailscale Private Ollama", "Local", "http://100.64.0.1:11434/v1", "llama3.3", "shield", false),
        p("cloudflare_tunnel", "Cloudflare Tunnel LLM", "Local", "https://llm.example.com/v1", "llama3.3", "shield", false),
        p("ngrok_llm", "ngrok Local LLM Tunnel", "Local", "https://example.ngrok-free.app/v1", "llama3.2", "router", false),
        p("zerotier_llm", "ZeroTier LAN LLM", "Local", "http://192.168.192.10:11434/v1", "llama3.2", "router", false),
        p("ray_serve", "Ray Serve LLM", "Local", "http://127.0.0.1:8000/v1", "llama-3-8b", "router", false),
        p("bentoml", "BentoML OpenLLM", "Local", "http://127.0.0.1:3000/v1", "llama3.2", "router", false),
        p("kserve", "KServe OpenAI Endpoint", "Local", "http://127.0.0.1:8080/openai/v1", "default", "router", false),
        p("sky_pilot", "SkyPilot Serving", "Local", "http://127.0.0.1:30001/v1", "llama-3.3-70b", "router", false),
        p("cellium_pc_bridge", "Cel.Cellium PC Bridge (LAN)", "Local", "http://192.168.1.100:8080/v1", "cel-pc-bridge", "computer", false),
    )

    val ALL: List<ProviderCatalogEntry> = POPULAR_PROVIDERS + EXTENDED_PROVIDERS

    fun search(query: String): List<ProviderCatalogEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return ALL
        return ALL.filter {
            it.name.lowercase().contains(q) ||
                it.category.lowercase().contains(q) ||
                it.defaultModel.lowercase().contains(q) ||
                it.baseUrl.lowercase().contains(q)
        }
    }

    fun byId(id: String): ProviderCatalogEntry? = ALL.firstOrNull { it.id == id }

    /**
     * "Get API key" target for providers that issue keys, plus method metadata shown in the UI.
     * Returns an empty string for offline/no-key/local providers.
     */
    fun apiKeyUrl(id: String, name: String = ""): String {
        val key = (id + " " + name).lowercase()
        return when {
            key.contains("pollinations") || key.contains("on_device") -> ""
            key.contains("openrouter") -> "https://openrouter.ai/keys"
            key.contains("groq") -> "https://console.groq.com/keys"
            key.contains("openai") && !key.contains("custom") -> "https://platform.openai.com/api-keys"
            key.contains("gemini") || key.contains("google ai") -> "https://aistudio.google.com/apikey"
            key.contains("deepseek") -> "https://platform.deepseek.com/api_keys"
            key.contains("anthropic") -> "https://console.anthropic.com/settings/keys"
            key.contains("mistral") -> "https://console.mistral.ai/api-keys"
            key.contains("xai") || key.contains("x.ai") -> "https://console.x.ai"
            key.contains("together") -> "https://api.together.ai/settings/api-keys"
            key.contains("cerebras") -> "https://cloud.cerebras.ai"
            key.contains("sambanova") -> "https://cloud.sambanova.ai/apis"
            key.contains("hugging") -> "https://huggingface.co/settings/tokens"
            key.contains("fireworks") -> "https://fireworks.ai/account/api-keys"
            key.contains("perplexity") -> "https://www.perplexity.ai/settings/api"
            key.contains("nvidia") -> "https://build.nvidia.com"
            key.contains("github") -> "https://github.com/settings/tokens"
            key.contains("cohere") -> "https://dashboard.cohere.com/api-keys"
            key.contains("sandbase") -> "https://sandbase.ai"
            key.contains("chatanywhere") -> "https://github.com/chatanywhere/GPT_API_free"
            key.contains("nova") -> "https://nova.amazon.com/dev"
            key.contains("sarvam") -> "https://dashboard.sarvam.ai"
            key.contains("z.ai") || key.contains("zai") -> "https://z.ai/manage-apikey/apikey-list"
            key.contains("kilo") -> "https://app.kilo.ai"
            key.contains("ovhcloud") -> "https://endpoints.ai.cloud.ovh.net"
            key.contains("deepinfra") -> "https://deepinfra.com/dash/api_keys"
            key.contains("hyperbolic") -> "https://app.hyperbolic.xyz/settings"
            key.contains("novita") -> "https://novita.ai/settings/key-management"
            key.contains("nebius") -> "https://studio.nebius.com"
            key.contains("siliconflow") -> "https://cloud.siliconflow.cn/account/ak"
            key.contains("aimlapi") -> "https://aimlapi.com/app/keys"
            key.contains("scaleway") -> "https://console.scaleway.com"
            else -> "https://opencode.ai/docs/providers/"
        }
    }

    fun apiKeyUrl(entry: ProviderCatalogEntry): String = apiKeyUrl(entry.id, entry.name)

    fun methodLabel(entry: ProviderCatalogEntry): String = when {
        entry.protocol == "on_device" -> "Offline"
        !entry.requiresKey -> "No key needed"
        entry.baseUrl.contains("127.0.0.1") || entry.baseUrl.contains("localhost") -> "Local server"
        entry.protocol == "anthropic" -> "API key · Anthropic"
        else -> "API key · OpenAI-compatible"
    }
}
