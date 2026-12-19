"""Keyless + BYOK provider catalog shared by Cellium PC.

Ported 1:1 from Android `ai/ProviderCatalog.kt` (252 entries, 9 categories).
Pure data + tiny helpers; Qt-free and import-safe from `core/`.
"""
from __future__ import annotations

CATALOG_VERSION = "v2612.19.1"

PROVIDER_CATALOG: list[dict] = [
    {'popular': True, 'protocol': 'openai', 'requires_key': False, 'sample_models': ['openai-fast'], 'id': 'preset_pollinations_free', 'name': 'Pollinations AI (Free · No Key)', 'icon': 'sparkle', 'category': 'Free', 'base_url': 'https://text.pollinations.ai/openai', 'default_model': 'openai-fast'},
    {'popular': True, 'protocol': 'on_device', 'requires_key': False, 'sample_models': [], 'id': 'preset_on_device', 'name': 'On-Device Offline AI (.gguf / .task)', 'icon': 'phone', 'category': 'Offline', 'base_url': 'local://on-device-llm', 'default_model': 'No local model loaded'},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_openrouter', 'name': 'OpenRouter', 'icon': 'globe', 'category': 'Aggregator', 'base_url': 'https://openrouter.ai/api/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_groq', 'name': 'Groq', 'icon': 'bolt', 'category': 'Fast', 'base_url': 'https://api.groq.com/openai/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_openai', 'name': 'OpenAI', 'icon': 'brain', 'category': 'Frontier', 'base_url': 'https://api.openai.com/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_gemini', 'name': 'Google AI (BYOK)', 'icon': 'diamond', 'category': 'Frontier', 'base_url': 'https://generativelanguage.googleapis.com/v1beta/openai', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_deepseek', 'name': 'DeepSeek', 'icon': 'code', 'category': 'Frontier', 'base_url': 'https://api.deepseek.com/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'anthropic', 'requires_key': True, 'sample_models': [], 'id': 'preset_anthropic', 'name': 'Anthropic Claude', 'icon': 'verified', 'category': 'Frontier', 'base_url': 'https://api.anthropic.com/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_mistral', 'name': 'Mistral AI', 'icon': 'waves', 'category': 'Frontier', 'base_url': 'https://api.mistral.ai/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_xai', 'name': 'xAI Grok', 'icon': 'rocket', 'category': 'Frontier', 'base_url': 'https://api.x.ai/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_together', 'name': 'Together AI', 'icon': 'hub', 'category': 'Fast', 'base_url': 'https://api.together.xyz/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_cerebras', 'name': 'Cerebras', 'icon': 'fire', 'category': 'Fast', 'base_url': 'https://api.cerebras.ai/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_sambanova', 'name': 'SambaNova', 'icon': 'server', 'category': 'Fast', 'base_url': 'https://api.sambanova.ai/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_huggingface', 'name': 'HuggingFace Router', 'icon': 'bot', 'category': 'Aggregator', 'base_url': 'https://router.huggingface.co/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_fireworks', 'name': 'Fireworks AI', 'icon': 'fire', 'category': 'Fast', 'base_url': 'https://api.fireworks.ai/inference/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_perplexity', 'name': 'Perplexity Sonar', 'icon': 'explore', 'category': 'Frontier', 'base_url': 'https://api.perplexity.ai', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_nvidia_nim', 'name': 'NVIDIA NIM', 'icon': 'server', 'category': 'Fast', 'base_url': 'https://integrate.api.nvidia.com/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_sandbase', 'name': 'SandBase', 'icon': 'cloud', 'category': 'Aggregator', 'base_url': 'https://api.sandbase.ai/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_chatanywhere', 'name': 'ChatAnywhere', 'icon': 'hub', 'category': 'Aggregator', 'base_url': 'https://api.chatanywhere.tech/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_nova', 'name': 'Amazon Nova', 'icon': 'sparkle', 'category': 'Frontier', 'base_url': 'https://api.nova.amazon.com/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_sarvam', 'name': 'Sarvam AI', 'icon': 'language', 'category': 'Regional', 'base_url': 'https://api.sarvam.ai/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_zai', 'name': 'Z.AI (GLM)', 'icon': 'brain', 'category': 'Frontier', 'base_url': 'https://api.z.ai/api/paas/v4', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_kilo', 'name': 'Kilo Gateway', 'icon': 'hub', 'category': 'Aggregator', 'base_url': 'https://api.kilo.ai/api/gateway', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_ovhcloud', 'name': 'OVHcloud AI Endpoints', 'icon': 'cloud', 'category': 'Regional', 'base_url': 'https://oai.endpoints.kepler.ai.cloud.ovh.net/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_github_models', 'name': 'GitHub Models', 'icon': 'code', 'category': 'Free', 'base_url': 'https://models.inference.ai.azure.com', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': True, 'sample_models': [], 'id': 'preset_cohere', 'name': 'Cohere', 'icon': 'hub', 'category': 'Frontier', 'base_url': 'https://api.cohere.ai/compatibility/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': False, 'sample_models': [], 'id': 'preset_ollama_lan', 'name': 'Ollama (Local / LAN)', 'icon': 'router', 'category': 'Local', 'base_url': 'http://127.0.0.1:11434/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': False, 'sample_models': [], 'id': 'preset_lmstudio_lan', 'name': 'LM Studio (Local / LAN)', 'icon': 'computer', 'category': 'Local', 'base_url': 'http://127.0.0.1:1234/v1', 'default_model': ''},
    {'popular': True, 'protocol': 'openai', 'requires_key': False, 'sample_models': [], 'id': 'preset_custom', 'name': 'Custom OpenAI Endpoint', 'icon': 'router', 'category': 'Local', 'base_url': 'http://127.0.0.1:11434/v1', 'default_model': ''},
    {'id': 'cat_deepinfra', 'name': 'DeepInfra', 'category': 'Fast', 'base_url': 'https://api.deepinfra.com/v1/openai', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_hyperbolic', 'name': 'Hyperbolic', 'category': 'Fast', 'base_url': 'https://api.hyperbolic.xyz/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_novita', 'name': 'Novita AI', 'category': 'Fast', 'base_url': 'https://api.novita.ai/v3/openai', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_nebius', 'name': 'Nebius AI Studio', 'category': 'Fast', 'base_url': 'https://api.studio.nebius.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_lepton', 'name': 'Lepton AI', 'category': 'Fast', 'base_url': 'https://llama3-1-70b.lepton.run/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_baseten', 'name': 'Baseten', 'category': 'Fast', 'base_url': 'https://inference.baseten.co/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_featherless', 'name': 'Featherless AI', 'category': 'Fast', 'base_url': 'https://api.featherless.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_kluster', 'name': 'Kluster AI', 'category': 'Fast', 'base_url': 'https://api.kluster.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_lambda_labs', 'name': 'Lambda Labs', 'category': 'Fast', 'base_url': 'https://api.lambdalabs.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_parasail', 'name': 'Parasail', 'category': 'Fast', 'base_url': 'https://api.parasail.io/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_crusoe', 'name': 'Crusoe Cloud', 'category': 'Fast', 'base_url': 'https://api.crusoe.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_chutes', 'name': 'Chutes AI', 'category': 'Fast', 'base_url': 'https://llm.chutes.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_friendli', 'name': 'FriendliAI', 'category': 'Fast', 'base_url': 'https://inference.friendli.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_octoai', 'name': 'OctoAI', 'category': 'Fast', 'base_url': 'https://text.octoai.run/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_anyscale', 'name': 'Anyscale Endpoints', 'category': 'Fast', 'base_url': 'https://api.endpoints.anyscale.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_modal', 'name': 'Modal vLLM', 'category': 'Fast', 'base_url': 'https://api.modal.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_runpod', 'name': 'RunPod Serverless', 'category': 'Fast', 'base_url': 'https://api.runpod.ai/v2/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_replicate', 'name': 'Replicate OpenAI Proxy', 'category': 'Fast', 'base_url': 'https://openai-proxy.replicate.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_fal_openrouter', 'name': 'Fal.ai Any-LLM', 'category': 'Fast', 'base_url': 'https://fal.run/fal-ai/any-llm/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_predibase', 'name': 'Predibase', 'category': 'Fast', 'base_url': 'https://serving.app.predibase.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vast_ai', 'name': 'Vast.ai Serverless', 'category': 'Fast', 'base_url': 'https://run.vast.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_tensordock', 'name': 'TensorDock Inference', 'category': 'Fast', 'base_url': 'https://api.tensordock.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_cudo', 'name': 'Cudo Compute AI', 'category': 'Fast', 'base_url': 'https://inference.cudocompute.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vultr', 'name': 'Vultr Serverless Inference', 'category': 'Fast', 'base_url': 'https://api.vultrinference.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_scaleway', 'name': 'Scaleway Generative APIs', 'category': 'Fast', 'base_url': 'https://api.scaleway.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_aimlapi', 'name': 'AI/ML API', 'category': 'Aggregator', 'base_url': 'https://api.aimlapi.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_siliconflow', 'name': 'SiliconFlow', 'category': 'Aggregator', 'base_url': 'https://api.siliconflow.cn/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_siliconflow_intl', 'name': 'SiliconFlow Global', 'category': 'Aggregator', 'base_url': 'https://api.siliconflow.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_requesty', 'name': 'Requesty Router', 'category': 'Aggregator', 'base_url': 'https://router.requesty.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_glama', 'name': 'Glama Gateway', 'category': 'Aggregator', 'base_url': 'https://glama.ai/api/gateway/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_unify', 'name': 'Unify AI Router', 'category': 'Aggregator', 'base_url': 'https://api.unify.ai/v0', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_portkey', 'name': 'Portkey AI Gateway', 'category': 'Aggregator', 'base_url': 'https://api.portkey.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_helicone', 'name': 'Helicone AI Gateway', 'category': 'Aggregator', 'base_url': 'https://ai-gateway.helicone.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_openpipe', 'name': 'OpenPipe', 'category': 'Aggregator', 'base_url': 'https://app.openpipe.ai/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_martian', 'name': 'Martian Model Router', 'category': 'Aggregator', 'base_url': 'https://withmartian.com/api/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_notdiamond', 'name': 'Not Diamond Router', 'category': 'Aggregator', 'base_url': 'https://api.notdiamond.ai/v2', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_edenai', 'name': 'Eden AI', 'category': 'Aggregator', 'base_url': 'https://api.edenai.run/v2/llm', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_avalai', 'name': 'AvalAI', 'category': 'Aggregator', 'base_url': 'https://api.avalai.ir/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_oneapi', 'name': 'One-API Hub', 'category': 'Aggregator', 'base_url': 'https://api.one-api.dev/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_newapi', 'name': 'New-API Gateway', 'category': 'Aggregator', 'base_url': 'https://api.newapi.pro/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_litellm_cloud', 'name': 'LiteLLM Proxy', 'category': 'Aggregator', 'base_url': 'http://127.0.0.1:4000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_cloudflare_gw', 'name': 'Cloudflare AI Gateway', 'category': 'Aggregator', 'base_url': 'https://gateway.ai.cloudflare.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vercel_gw', 'name': 'Vercel AI Gateway', 'category': 'Aggregator', 'base_url': 'https://ai-gateway.vercel.sh/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_netlify_ai', 'name': 'Netlify AI Gateway', 'category': 'Aggregator', 'base_url': 'https://api.netlify.com/ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_kong_ai', 'name': 'Kong AI Gateway', 'category': 'Aggregator', 'base_url': 'http://127.0.0.1:8000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_bifrost', 'name': 'Bifrost AI Gateway', 'category': 'Aggregator', 'base_url': 'https://api.bifrost.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_poe_api', 'name': 'Poe Creator API', 'category': 'Aggregator', 'base_url': 'https://api.poe.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_nano_gpt', 'name': 'NanoGPT', 'category': 'Aggregator', 'base_url': 'https://nano-gpt.com/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_venice', 'name': 'Venice AI (Private)', 'category': 'Aggregator', 'base_url': 'https://api.venice.ai/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'shield', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_arliai', 'name': 'ArliAI', 'category': 'Aggregator', 'base_url': 'https://api.arliai.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_mancer', 'name': 'Mancer Tech', 'category': 'Aggregator', 'base_url': 'https://neuro.mancer.tech/oai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_infermatic', 'name': 'Infermatic AI', 'category': 'Aggregator', 'base_url': 'https://api.totalgpt.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_targon', 'name': 'Targon (Bittensor)', 'category': 'Aggregator', 'base_url': 'https://api.targon.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_corcel', 'name': 'Corcel (Bittensor)', 'category': 'Aggregator', 'base_url': 'https://api.corcel.io/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_akash_chat', 'name': 'Akash Chat API', 'category': 'Free', 'base_url': 'https://chatapi.akash.network/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'sparkle', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_redpill', 'name': 'RedPill AI', 'category': 'Aggregator', 'base_url': 'https://api.red-pill.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_api2d', 'name': 'API2D', 'category': 'Aggregator', 'base_url': 'https://oa.api2d.net/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ohmygpt', 'name': 'OhMyGPT', 'category': 'Aggregator', 'base_url': 'https://api.ohmygpt.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_closeai', 'name': 'CloseAI Proxy', 'category': 'Aggregator', 'base_url': 'https://api.openai-proxy.org/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ai21', 'name': 'AI21 Labs (Jamba)', 'category': 'Frontier', 'base_url': 'https://api.ai21.com/studio/v1', 'default_model': '', 'sample_models': [], 'icon': 'brain', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_reka', 'name': 'Reka AI', 'category': 'Frontier', 'base_url': 'https://api.reka.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'brain', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_aleph_alpha', 'name': 'Aleph Alpha (Pharia)', 'category': 'Frontier', 'base_url': 'https://api.aleph-alpha.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'brain', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_inflection', 'name': 'Inflection Pi API', 'category': 'Frontier', 'base_url': 'https://api.inflection.ai/external/api/inference/v1', 'default_model': '', 'sample_models': [], 'icon': 'sparkle', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_inception', 'name': 'Inception Labs (Mercury)', 'category': 'Fast', 'base_url': 'https://api.inceptionlabs.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_codestral_direct', 'name': 'Mistral Codestral', 'category': 'Frontier', 'base_url': 'https://codestral.mistral.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_magic_dev', 'name': 'Magic.dev', 'category': 'Frontier', 'base_url': 'https://api.magic.dev/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_poolside', 'name': 'Poolside AI', 'category': 'Frontier', 'base_url': 'https://api.poolside.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_cognition', 'name': 'Cognition Devin API', 'category': 'Frontier', 'base_url': 'https://api.cognition.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_supermaven', 'name': 'Supermaven', 'category': 'Frontier', 'base_url': 'https://api.supermaven.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_morph', 'name': 'Morph Fast Apply', 'category': 'Fast', 'base_url': 'https://api.morphllm.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_relace', 'name': 'Relace Code Merge', 'category': 'Fast', 'base_url': 'https://instantapply.endpoint.relace.run/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_exa_chat', 'name': 'Exa Answer API', 'category': 'Frontier', 'base_url': 'https://api.exa.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'explore', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_tavily_llm', 'name': 'Tavily Research', 'category': 'Frontier', 'base_url': 'https://api.tavily.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'explore', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_you_com', 'name': 'You.com Smart API', 'category': 'Frontier', 'base_url': 'https://chat-api.you.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'explore', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_kagi_fastgpt', 'name': 'Kagi FastGPT', 'category': 'Frontier', 'base_url': 'https://kagi.com/api/v0', 'default_model': '', 'sample_models': [], 'icon': 'explore', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_allenai', 'name': 'AllenAI (OLMo / Tulu)', 'category': 'Frontier', 'base_url': 'https://api.allenai.org/v1', 'default_model': '', 'sample_models': [], 'icon': 'science', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_writer_palmyra', 'name': 'Writer Palmyra', 'category': 'Enterprise', 'base_url': 'https://api.writer.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'verified', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_liquid_ai', 'name': 'Liquid AI (LFM)', 'category': 'Frontier', 'base_url': 'https://labs.liquid.ai/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'waves', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_cartesia', 'name': 'Cartesia Reasoning', 'category': 'Fast', 'base_url': 'https://api.cartesia.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'music', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_character_ai', 'name': 'Character.AI OpenCompat', 'category': 'Frontier', 'base_url': 'https://api.character.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'heart', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_chai_research', 'name': 'Chai Research', 'category': 'Frontier', 'base_url': 'https://api.chai-research.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'heart', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_dreamgen', 'name': 'DreamGen', 'category': 'Frontier', 'base_url': 'https://dreamgen.com/api/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'sparkle', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_novelai', 'name': 'NovelAI Text', 'category': 'Frontier', 'base_url': 'https://text.novelai.net/oa/v1', 'default_model': '', 'sample_models': [], 'icon': 'brush', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_sudowrite', 'name': 'Sudowrite', 'category': 'Frontier', 'base_url': 'https://api.sudowrite.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'brush', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_gooseai', 'name': 'GooseAI', 'category': 'Fast', 'base_url': 'https://api.goose.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_forefront', 'name': 'Forefront AI', 'category': 'Fast', 'base_url': 'https://api.forefront.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_monsterapi', 'name': 'MonsterAPI', 'category': 'Fast', 'base_url': 'https://llm.monsterapi.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_segmind', 'name': 'Segmind LLM', 'category': 'Fast', 'base_url': 'https://api.segmind.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'bolt', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_deepgram_llm', 'name': 'Deepgram Aura Agent', 'category': 'Fast', 'base_url': 'https://api.deepgram.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'music', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_assemblyai_lemur', 'name': 'AssemblyAI LeMUR', 'category': 'Frontier', 'base_url': 'https://api.assemblyai.com/lemur/v3', 'default_model': '', 'sample_models': [], 'icon': 'music', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_elevenlabs_conv', 'name': 'ElevenLabs Agent', 'category': 'Frontier', 'base_url': 'https://api.elevenlabs.io/v1', 'default_model': '', 'sample_models': [], 'icon': 'music', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_hume_evi', 'name': 'Hume EVI', 'category': 'Frontier', 'base_url': 'https://api.hume.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'heart', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vapi_llm', 'name': 'Vapi Voice LLM', 'category': 'Fast', 'base_url': 'https://api.vapi.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'music', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_livekit_llm', 'name': 'LiveKit Agents', 'category': 'Fast', 'base_url': 'https://cloud.livekit.io/v1', 'default_model': '', 'sample_models': [], 'icon': 'wave', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_qwen_intl', 'name': 'Alibaba Qwen (DashScope Global)', 'category': 'Regional', 'base_url': 'https://dashscope-intl.aliyuncs.com/compatible-mode/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_qwen_cn', 'name': 'Alibaba DashScope (CN)', 'category': 'Regional', 'base_url': 'https://dashscope.aliyuncs.com/compatible-mode/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_moonshot_kimi', 'name': 'Moonshot AI (Kimi)', 'category': 'Regional', 'base_url': 'https://api.moonshot.cn/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_moonshot_global', 'name': 'Moonshot AI Global', 'category': 'Regional', 'base_url': 'https://api.moonshot.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_zhipu_glm', 'name': 'Zhipu AI (GLM-4)', 'category': 'Regional', 'base_url': 'https://open.bigmodel.cn/api/paas/v4', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_zeroone_yi', 'name': '01.AI (Yi Lightning)', 'category': 'Regional', 'base_url': 'https://api.lingyiwanwu.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_minimax_global', 'name': 'MiniMax Global', 'category': 'Regional', 'base_url': 'https://api.minimaxi.chat/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_minimax_cn', 'name': 'MiniMax CN', 'category': 'Regional', 'base_url': 'https://api.minimax.chat/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_baichuan', 'name': 'Baichuan AI', 'category': 'Regional', 'base_url': 'https://api.baichuan-ai.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_stepfun', 'name': 'StepFun (Step-2)', 'category': 'Regional', 'base_url': 'https://api.stepfun.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_doubao_ark', 'name': 'ByteDance Volcengine (Doubao)', 'category': 'Regional', 'base_url': 'https://ark.cn-beijing.volces.com/api/v3', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_byteplus', 'name': 'BytePlus ModelArk', 'category': 'Regional', 'base_url': 'https://ark.ap-southeast.bytepluses.com/api/v3', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_hunyuan', 'name': 'Tencent Hunyuan', 'category': 'Regional', 'base_url': 'https://api.hunyuan.cloud.tencent.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_qianfan', 'name': 'Baidu Qianfan (ERNIE)', 'category': 'Regional', 'base_url': 'https://qianfan.baidubce.com/v2', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_spark_xfyun', 'name': 'iFlytek Spark', 'category': 'Regional', 'base_url': 'https://spark-api-open.xf-yun.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_sensetime', 'name': 'SenseTime SenseNova', 'category': 'Regional', 'base_url': 'https://api.sensenova.cn/compatible-mode/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_internlm', 'name': 'Shanghai AI Lab (InternLM)', 'category': 'Regional', 'base_url': 'https://internlm-chat.intern-ai.org.cn/puyu/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'science', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_modelscope', 'name': 'ModelScope Inference', 'category': 'Regional', 'base_url': 'https://api-inference.modelscope.cn/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ppinfra', 'name': 'PPIO Cloud AI', 'category': 'Regional', 'base_url': 'https://api.ppinfra.com/v3/openai', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_infini_ai', 'name': 'Infini-AI (GenStudio)', 'category': 'Regional', 'base_url': 'https://cloud.infini-ai.com/maas/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_qiniu_ai', 'name': 'Qiniu AI', 'category': 'Regional', 'base_url': 'https://api.qnaigc.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_gitee_ai', 'name': 'Gitee AI Serverless', 'category': 'Regional', 'base_url': 'https://ai.gitee.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'code', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_upstage_solar', 'name': 'Upstage Solar (Korea)', 'category': 'Regional', 'base_url': 'https://api.upstage.ai/v1/solar', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_naver_clova', 'name': 'NAVER HyperCLOVA X', 'category': 'Regional', 'base_url': 'https://clovastudio.stream.ntruss.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_kakao_kanana', 'name': 'Kakao Kanana', 'category': 'Regional', 'base_url': 'https://api.kakaobrain.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_sakana_ai', 'name': 'Sakana AI (Japan)', 'category': 'Regional', 'base_url': 'https://api.sakana.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'science', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_elyza', 'name': 'ELYZA (Japan)', 'category': 'Regional', 'base_url': 'https://api.elyza.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_plamo', 'name': 'Preferred Networks PLaMo', 'category': 'Regional', 'base_url': 'https://platform.preferredai.jp/api/completion/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_rakuten_ai', 'name': 'Rakuten AI', 'category': 'Regional', 'base_url': 'https://api.rakuten.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_krutrim', 'name': 'Ola Krutrim (India)', 'category': 'Regional', 'base_url': 'https://cloud.olakrutrim.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_bharatgpt', 'name': 'CoRover BharatGPT', 'category': 'Regional', 'base_url': 'https://api.bharatgpt.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_jais_core42', 'name': 'Core42 Jais (UAE)', 'category': 'Regional', 'base_url': 'https://api.core42.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_inception_uae', 'name': 'G42 Inception', 'category': 'Regional', 'base_url': 'https://api.inceptionai.ae/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_allam_sdaia', 'name': 'ALLaM (Saudi Arabia)', 'category': 'Regional', 'base_url': 'https://api.allam.sa/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_silo_ai', 'name': 'AMD Silo AI (Nordics)', 'category': 'Regional', 'base_url': 'https://api.silo.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_lighton', 'name': 'LightOn Paradigm (EU)', 'category': 'Regional', 'base_url': 'https://api.lighton.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ionos_ai', 'name': 'IONOS AI Model Hub (DE)', 'category': 'Regional', 'base_url': 'https://openai.inference.de-txl.ionos.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_exoscale_ai', 'name': 'Exoscale AI (Swiss)', 'category': 'Regional', 'base_url': 'https://api.exoscale.com/ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_infomaniak', 'name': 'Infomaniak Swiss AI', 'category': 'Regional', 'base_url': 'https://api.infomaniak.com/1/ai/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'shield', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_hetzner_ai', 'name': 'Hetzner AI Proxy', 'category': 'Regional', 'base_url': 'https://ai.hetzner.cloud/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_maritaca_sabia', 'name': 'Maritaca AI Sabiá (Brazil)', 'category': 'Regional', 'base_url': 'https://chat.maritaca.ai/api', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_latam_gpt', 'name': 'LatamGPT', 'category': 'Regional', 'base_url': 'https://api.latamgpt.org/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_lelapa_ai', 'name': 'Lelapa AI (Africa)', 'category': 'Regional', 'base_url': 'https://api.lelapa.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_sealion', 'name': 'AI Singapore SEA-LION', 'category': 'Regional', 'base_url': 'https://api.sea-lion.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_typhoon', 'name': 'SCB 10X Typhoon (Thailand)', 'category': 'Regional', 'base_url': 'https://api.opentyphoon.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vinai_phogpt', 'name': 'VinAI PhoGPT (Vietnam)', 'category': 'Regional', 'base_url': 'https://api.vinai.io/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_yandex_gpt', 'name': 'YandexGPT', 'category': 'Regional', 'base_url': 'https://llm.api.cloud.yandex.net/v1', 'default_model': '', 'sample_models': [], 'icon': 'language', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_azure_openai', 'name': 'Microsoft Azure OpenAI', 'category': 'Enterprise', 'base_url': 'https://YOUR_RESOURCE.openai.azure.com/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_azure_foundry', 'name': 'Azure AI Foundry', 'category': 'Enterprise', 'base_url': 'https://YOUR_PROJECT.services.ai.azure.com/models', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_aws_bedrock', 'name': 'AWS Bedrock Access Gateway', 'category': 'Enterprise', 'base_url': 'https://bedrock-runtime.us-east-1.amazonaws.com/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vertex_ai', 'name': 'Google Cloud Vertex AI', 'category': 'Enterprise', 'base_url': 'https://us-central1-aiplatform.googleapis.com/v1beta1/projects/PROJECT/locations/us-central1/endpoints/openapi', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_oracle_oci', 'name': 'Oracle OCI GenAI', 'category': 'Enterprise', 'base_url': 'https://inference.generativeai.us-chicago-1.oci.oraclecloud.com/20231130', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ibm_watsonx', 'name': 'IBM watsonx.ai', 'category': 'Enterprise', 'base_url': 'https://us-south.ml.cloud.ibm.com/ml/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_databricks', 'name': 'Databricks Foundation Models', 'category': 'Enterprise', 'base_url': 'https://YOUR_WORKSPACE.cloud.databricks.com/serving-endpoints', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_snowflake_cortex', 'name': 'Snowflake Cortex', 'category': 'Enterprise', 'base_url': 'https://YOUR_ACCOUNT.snowflakecomputing.com/api/v2/cortex/inference:complete', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_cloudflare_workers', 'name': 'Cloudflare Workers AI', 'category': 'Enterprise', 'base_url': 'https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_digitalocean_genai', 'name': 'DigitalOcean GenAI', 'category': 'Enterprise', 'base_url': 'https://inference.do-ai.run/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_linode_akamai', 'name': 'Akamai Cloud AI', 'category': 'Enterprise', 'base_url': 'https://api.akamai.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_heroku_ai', 'name': 'Heroku Managed Inference', 'category': 'Enterprise', 'base_url': 'https://us.inference.heroku.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_fly_gpu', 'name': 'Fly.io GPU Inference', 'category': 'Enterprise', 'base_url': 'https://api.fly.dev/ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_render_ai', 'name': 'Render AI Endpoint', 'category': 'Enterprise', 'base_url': 'https://ai.onrender.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_railway_ai', 'name': 'Railway Model Endpoint', 'category': 'Enterprise', 'base_url': 'https://ai.up.railway.app/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_supabase_ai', 'name': 'Supabase Edge AI', 'category': 'Enterprise', 'base_url': 'https://YOUR_REF.supabase.co/functions/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_fastly_ai', 'name': 'Fastly AI Accelerator', 'category': 'Enterprise', 'base_url': 'https://api.fastly.com/ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_sap_ai_core', 'name': 'SAP AI Core', 'category': 'Enterprise', 'base_url': 'https://api.ai.prod.eu-central-1.aws.ml.hana.ondemand.com/v2', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_salesforce_einstein', 'name': 'Salesforce Models API', 'category': 'Enterprise', 'base_url': 'https://api.salesforce.com/einstein/platform/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_palantir_aip', 'name': 'Palantir AIP', 'category': 'Enterprise', 'base_url': 'https://YOUR_STACK.palantirfoundry.com/api/v2', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_coreweave', 'name': 'CoreWeave Cloud', 'category': 'Enterprise', 'base_url': 'https://inference.coreweave.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_fluidstack', 'name': 'Fluidstack Inference', 'category': 'Enterprise', 'base_url': 'https://api.fluidstack.io/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_paperspace', 'name': 'Paperspace Gradient', 'category': 'Enterprise', 'base_url': 'https://api.paperspace.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_latitude_sh', 'name': 'Latitude.sh AI', 'category': 'Enterprise', 'base_url': 'https://api.latitude.sh/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_gcore_ai', 'name': 'Gcore Everywhere Inference', 'category': 'Enterprise', 'base_url': 'https://api.gcore.com/inference/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_gmi_cloud', 'name': 'GMI Cloud Inference', 'category': 'Enterprise', 'base_url': 'https://api.gmi-serving.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_centml', 'name': 'CentML Serverless', 'category': 'Enterprise', 'base_url': 'https://api.centml.com/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_tensorwave', 'name': 'TensorWave (AMD MI300X)', 'category': 'Enterprise', 'base_url': 'https://api.tensorwave.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_hot_aisle', 'name': 'Hot Aisle MI300X', 'category': 'Enterprise', 'base_url': 'https://api.hotaisle.app/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_voltage_park', 'name': 'Voltage Park', 'category': 'Enterprise', 'base_url': 'https://api.voltagepark.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_hyperstack', 'name': 'Hyperstack AI', 'category': 'Enterprise', 'base_url': 'https://api.hyperstack.cloud/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ori_global', 'name': 'Ori Global Cloud', 'category': 'Enterprise', 'base_url': 'https://api.ori.co/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_taiga_cloud', 'name': 'Northern Data Taiga', 'category': 'Enterprise', 'base_url': 'https://api.taigacloud.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'server', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_scale_egp', 'name': 'Scale AI Enterprise', 'category': 'Enterprise', 'base_url': 'https://api.egp.scale.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_martian_ent', 'name': 'Martian Enterprise', 'category': 'Enterprise', 'base_url': 'https://enterprise.withmartian.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_contextual_ai', 'name': 'Contextual AI RAG', 'category': 'Enterprise', 'base_url': 'https://api.contextual.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'science', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vectara', 'name': 'Vectara Boomerang', 'category': 'Enterprise', 'base_url': 'https://api.vectara.io/v2', 'default_model': '', 'sample_models': [], 'icon': 'science', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_fixie_ai', 'name': 'Fixie Ultravox', 'category': 'Enterprise', 'base_url': 'https://api.ultravox.ai/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'music', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_abacus_route', 'name': 'Abacus.AI RouteLLM', 'category': 'Enterprise', 'base_url': 'https://routellm.abacus.ai/v1', 'default_model': '', 'sample_models': [], 'icon': 'hub', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_poe_enterprise', 'name': 'Quora Poe Enterprise', 'category': 'Enterprise', 'base_url': 'https://enterprise.poe.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'cloud', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_vllm_local', 'name': 'vLLM Server (LAN)', 'category': 'Local', 'base_url': 'http://127.0.0.1:8000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_llamacpp_server', 'name': 'llama.cpp server (LAN)', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_koboldcpp', 'name': 'KoboldCpp (LAN)', 'category': 'Local', 'base_url': 'http://127.0.0.1:5001/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_oobabooga', 'name': 'Text Generation WebUI (Oobabooga)', 'category': 'Local', 'base_url': 'http://127.0.0.1:5000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_jan_ai', 'name': 'Jan.ai Local Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:1337/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_gpt4all', 'name': 'GPT4All API Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:4891/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_localai', 'name': 'LocalAI', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_sglang', 'name': 'SGLang Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:30000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_tabbyapi', 'name': 'TabbyAPI (ExLlamaV2)', 'category': 'Local', 'base_url': 'http://127.0.0.1:5000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_aphrodite', 'name': 'Aphrodite Engine', 'category': 'Local', 'base_url': 'http://127.0.0.1:2242/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_tgi_hf', 'name': 'HuggingFace TGI', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_mlx_lm', 'name': 'Apple MLX-LM Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_llamafile', 'name': 'Mozilla Llamafile', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_msty_local', 'name': 'Msty Local Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:10000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_anythingllm', 'name': 'AnythingLLM Workspace', 'category': 'Local', 'base_url': 'http://127.0.0.1:3001/api/v1/openai', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_openwebui', 'name': 'Open WebUI API', 'category': 'Local', 'base_url': 'http://127.0.0.1:3000/api', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_librechat', 'name': 'LibreChat Endpoint', 'category': 'Local', 'base_url': 'http://127.0.0.1:3080/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_lobechat', 'name': 'LobeChat Proxy', 'category': 'Local', 'base_url': 'http://127.0.0.1:3210/api/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_dify_api', 'name': 'Dify Workflow API', 'category': 'Local', 'base_url': 'http://127.0.0.1/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': True, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_flowise', 'name': 'Flowise AI', 'category': 'Local', 'base_url': 'http://127.0.0.1:3000/api/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_n8n_ai', 'name': 'n8n AI Webhook', 'category': 'Local', 'base_url': 'http://127.0.0.1:5678/webhook/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_xinference', 'name': 'Xorbits Xinference', 'category': 'Local', 'base_url': 'http://127.0.0.1:9997/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_gpustack', 'name': 'GPUStack', 'category': 'Local', 'base_url': 'http://127.0.0.1:80/v1-openai', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_lmdeploy', 'name': 'LMDeploy TurboMind', 'category': 'Local', 'base_url': 'http://127.0.0.1:23333/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_tensorrt_llm', 'name': 'NVIDIA TensorRT-LLM', 'category': 'Local', 'base_url': 'http://127.0.0.1:8000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_triton_server', 'name': 'NVIDIA Triton Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:8000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_fastchat', 'name': 'LMSYS FastChat', 'category': 'Local', 'base_url': 'http://127.0.0.1:8000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_mistral_rs', 'name': 'mistral.rs Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:1234/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_candle_vllm', 'name': 'Candle-vLLM (Rust)', 'category': 'Local', 'base_url': 'http://127.0.0.1:2000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ramalama', 'name': 'RamaLama Server', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_docker_model', 'name': 'Docker Model Runner', 'category': 'Local', 'base_url': 'http://127.0.0.1:12434/engines/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_foundry_local', 'name': 'Microsoft Foundry Local', 'category': 'Local', 'base_url': 'http://127.0.0.1:5272/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_exo_cluster', 'name': 'Exo Distributed LAN', 'category': 'Local', 'base_url': 'http://127.0.0.1:52415/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_termux_ollama', 'name': 'Termux Ollama (Android)', 'category': 'Local', 'base_url': 'http://127.0.0.1:11434/v1', 'default_model': '', 'sample_models': [], 'icon': 'terminal', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_termux_llama', 'name': 'Termux llama-server', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'terminal', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_pocketpal_bridge', 'name': 'Local GGUF HTTP Bridge', 'category': 'Local', 'base_url': 'http://127.0.0.1:8081/v1', 'default_model': '', 'sample_models': [], 'icon': 'phone', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_tailscale_ollama', 'name': 'Tailscale Private Ollama', 'category': 'Local', 'base_url': 'http://100.64.0.1:11434/v1', 'default_model': '', 'sample_models': [], 'icon': 'shield', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_cloudflare_tunnel', 'name': 'Cloudflare Tunnel LLM', 'category': 'Local', 'base_url': 'https://llm.example.com/v1', 'default_model': '', 'sample_models': [], 'icon': 'shield', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ngrok_llm', 'name': 'ngrok Local LLM Tunnel', 'category': 'Local', 'base_url': 'https://example.ngrok-free.app/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_zerotier_llm', 'name': 'ZeroTier LAN LLM', 'category': 'Local', 'base_url': 'http://192.168.192.10:11434/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_ray_serve', 'name': 'Ray Serve LLM', 'category': 'Local', 'base_url': 'http://127.0.0.1:8000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_bentoml', 'name': 'BentoML OpenLLM', 'category': 'Local', 'base_url': 'http://127.0.0.1:3000/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_kserve', 'name': 'KServe OpenAI Endpoint', 'category': 'Local', 'base_url': 'http://127.0.0.1:8080/openai/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_sky_pilot', 'name': 'SkyPilot Serving', 'category': 'Local', 'base_url': 'http://127.0.0.1:30001/v1', 'default_model': '', 'sample_models': [], 'icon': 'router', 'requires_key': False, 'protocol': 'openai', 'popular': False},
    {'id': 'cat_cellium_pc_bridge', 'name': 'Cel.Cellium PC Bridge (LAN)', 'category': 'Local', 'base_url': 'http://192.168.1.100:8080/v1', 'default_model': '', 'sample_models': [], 'icon': 'computer', 'requires_key': False, 'protocol': 'openai', 'popular': False},
]

CATEGORIES = ["All", "Popular", "Free", "Frontier", "Fast", "Aggregator", "Regional", "Enterprise", "Local", "Offline"]

_ICON_EMOJI = {
    "sparkle": "✨", "phone": "📱", "globe": "🌐", "bolt": "⚡", "brain": "🧠",
    "diamond": "💎", "code": "💻", "verified": "✅", "waves": "🌊", "rocket": "🚀",
    "hub": "🛰️", "fire": "🔥", "server": "🖥️", "bot": "🤖", "explore": "🔎",
    "router": "🔀", "cloud": "☁️", "computer": "🖥️", "shield": "🛡️", "language": "🌍",
    "science": "🔬", "music": "🎵", "terminal": "⌨️",
}

_CATEGORY_COLOR = {
    "Free": "#22C55E", "Frontier": "#A855F7", "Fast": "#F97316",
    "Aggregator": "#3B82F6", "Regional": "#14B8A6", "Enterprise": "#6366F1",
    "Local": "#10B981", "Offline": "#8B5CF6", "Other": "#9CA3AF",
}

# Names that must resolve to the PC app's existing provider keys so saved keys,
# custom URLs and favourites survive the merge untouched.
NAME_OVERRIDES = {
    "preset_gemini": "Google Gemini",
    "preset_mistral": "Mistral",
    "preset_custom": "Custom (OpenAI)",
    "preset_cerebras": "Cerebras",
    "preset_sambanova": "SambaNova",
    "preset_together": "Together AI",
    "preset_groq": "Groq",
    "preset_openrouter": "OpenRouter",
    "preset_deepseek": "DeepSeek",
    "preset_fireworks": "Fireworks AI",
    "preset_huggingface": "HuggingFace Router",
}

# The PC app has its own Offline GGUF manager; keep on-device out of the HTTP
# provider picker but still visible in the catalog browser.
NO_HTTP_PROVIDER_IDS = {"preset_on_device"}


def catalog_name(entry: dict, existing_defs: dict | None = None) -> str:
    """Canonical PC provider name for a catalog entry."""
    eid = str(entry.get("id") or "")
    if eid in NAME_OVERRIDES:
        return NAME_OVERRIDES[eid]
    name = str(entry.get("name") or eid)
    # Existing defs win by name so e.g. SiliconFlow never forks into two rows.
    if existing_defs and name in existing_defs:
        return name
    return name


def search_catalog(query: str = "", category: str = "All") -> list[dict]:
    q = str(query or "").strip().lower()
    cat = str(category or "All").strip().lower()
    out = []
    for entry in PROVIDER_CATALOG:
        if cat not in ("", "all"):
            if cat == "popular":
                if not entry.get("popular"):
                    continue
            elif str(entry.get("category", "")).lower() != cat:
                continue
        if q:
            hay = " ".join(str(entry.get(k, "")) for k in ("id", "name", "category", "base_url", "default_model", "protocol")).lower()
            if q not in hay:
                continue
        out.append(entry)
    return out


def find_catalog_entry(query: str) -> dict | None:
    q = str(query or "").strip().lower()
    if not q:
        return None
    for entry in PROVIDER_CATALOG:
        if q in (str(entry.get("id", "")).lower(), str(entry.get("name", "")).lower()):
            return entry
    return None


def provider_defs_from_catalog(existing_defs: dict | None = None) -> dict:
    """Return new PROVIDER_DEFS-compatible entries from the catalog.

    Existing providers are preserved untouched (existing provider names and
    saved keys win); catalog entries only fill in providers PC did not have.
    """
    existing = dict(existing_defs or {})
    extra: dict[str, dict] = {}
    for entry in PROVIDER_CATALOG:
        eid = str(entry.get("id") or "")
        if eid in NO_HTTP_PROVIDER_IDS:
            continue
        name = catalog_name(entry, existing)
        if name in existing or name in extra:
            # Preserve keyless/extra metadata for an already-known provider
            # without renaming it (e.g. existing Custom (OpenAI)).
            if name in extra:
                continue
            continue
        emoji = _ICON_EMOJI.get(str(entry.get("icon") or "hub"), "🛰️")
        sample = list(entry.get("sample_models") or [])
        if not sample and entry.get("default_model"):
            sample = [str(entry["default_model"])]
        extra[name] = {
            "base_url": str(entry.get("base_url") or ""),
            "icon": emoji,
            "color": _CATEGORY_COLOR.get(str(entry.get("category") or ""), "#9CA3AF"),
            "default_models": sample if not entry.get("requires_key") else [],
            "sample_models": sample,
            "requires_key": bool(entry.get("requires_key", True)),
            "protocol": str(entry.get("protocol") or "openai"),
            "category": str(entry.get("category") or "Other"),
            "catalog_id": eid,
        }
    return extra


def provider_requires_key(provider: str, provider_defs: dict | None = None) -> bool:
    """False for keyless catalog entries (Pollinations, local servers, custom)."""
    if provider_defs and provider in provider_defs:
        return bool(provider_defs[provider].get("requires_key", True))
    entry = find_catalog_entry(provider)
    if entry is not None:
        return bool(entry.get("requires_key", True))
    return True


def provider_protocol(provider: str, provider_defs: dict | None = None) -> str:
    if provider_defs and provider in provider_defs:
        return str(provider_defs[provider].get("protocol") or "openai")
    entry = find_catalog_entry(provider)
    if entry is not None:
        return str(entry.get("protocol") or "openai")
    return "openai"


def api_key_url(provider: str) -> str:
    """Where to get an API key for a provider name."""
    k = str(provider or "").strip().lower()
    mapping = {
        "openrouter": "https://openrouter.ai/keys",
        "groq": "https://console.groq.com/keys",
        "openai": "https://platform.openai.com/api-keys",
        "google gemini": "https://aistudio.google.com/apikey",
        "google ai": "https://aistudio.google.com/apikey",
        "deepseek": "https://platform.deepseek.com/api_keys",
        "anthropic": "https://console.anthropic.com/settings/keys",
        "mistral": "https://console.mistral.ai/api-keys",
        "xai": "https://console.x.ai",
        "together": "https://api.together.ai/settings/api-keys",
        "cerebras": "https://cloud.cerebras.ai",
        "sambanova": "https://cloud.sambanova.ai/apis",
        "huggingface": "https://huggingface.co/settings/tokens",
        "fireworks": "https://fireworks.ai/account/api-keys",
        "perplexity": "https://www.perplexity.ai/settings/api",
        "nvidia": "https://build.nvidia.com",
        "github": "https://github.com/settings/tokens",
        "cohere": "https://dashboard.cohere.com/api-keys",
        "sandbase": "https://sandbase.ai",
        "chatanywhere": "https://github.com/chatanywhere/GPT_API_free",
        "amazon nova": "https://nova.amazon.com/dev",
        "sarvam": "https://dashboard.sarvam.ai",
        "z.ai": "https://z.ai/manage-apikey/apikey-list",
        "kilo": "https://app.kilo.ai",
        "ovhcloud": "https://endpoints.ai.cloud.ovh.net",
    }
    for needle, url in mapping.items():
        if needle in k:
            return url
    return "https://opencode.ai/docs/providers/"


def catalog_stats() -> dict:
    cats = {}
    for entry in PROVIDER_CATALOG:
        cats[entry.get("category", "Other")] = cats.get(entry.get("category", "Other"), 0) + 1
    return {"total": len(PROVIDER_CATALOG), "popular": sum(1 for e in PROVIDER_CATALOG if e.get("popular")), "categories": cats}
