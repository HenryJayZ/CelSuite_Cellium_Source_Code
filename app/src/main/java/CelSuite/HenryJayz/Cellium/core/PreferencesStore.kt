package CelSuite.HenryJayz.Cellium.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.celliumDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cellium_prefs_v2"
)

@Serializable
data class RegisteredLocalModel(
    val uriOrPath: String,
    val displayName: String,
    val sizeBytes: Long = 0L,
    val isContentUri: Boolean = false,
)

@Serializable
data class StarredModelEntry(
    val providerId: String,
    val providerName: String,
    val modelName: String,
)

data class ContextModifyConfig(
    val includePersona: Boolean = true,
    val includeMemories: Boolean = true,
    val includeIllumeInstructions: Boolean = true,
    val includeAgentInstructions: Boolean = true,
    val includeMoodInstructions: Boolean = true,
    val historyLimit: Int = 120,
    val ggufContextLength: Int = 1024,
    val ggufMaxTokens: Int = 512,
    val ggufTemperature: Float = 0.7f,
    val ggufTopP: Float = 0.90f,
    val ggufTopK: Int = 40,
    val ggufRepeatPenalty: Float = 1.12f,
    val ggufThreads: Int = 4,
    val ggufUseMmap: Boolean = true,
    val ggufFlashAttention: Boolean = false,
    val ggufGpuLayers: Int = 0,
)

data class CelliumPreferences(
    // Onboarding & Profile
    val termsAccepted: Boolean = false,
    val guestMode: Boolean = true,
    val userName: String = "",
    val onboardingCompleted: Boolean = false,
    val personasSeeded: Boolean = false,

    // Defaults (Pollinations keyless free provider by default so instant testing works; Female Cel default)
    val avatarGender: String = "Female",
    val defaultPersonaId: String = "default",
    val activeProviderId: String = "preset_pollinations_free",
    val settingsAdvancedMode: Boolean = false,
    val showAvatarAnimName: Boolean = false,
    val showKolabTab: Boolean = true,
    val settingsVisitCountsJson: String = "{}",

    // Theme & Liquid Glass Visuals
    val mainThemeMode: String = "cellium", // "cellium" (cosmic liquid glass) | "normal" (clean flat Gemini/Claude style)
    val normalThemeTone: String = "system", // "system" | "dark" | "light"
    val themePresetId: String = "neon_violet",
    val customPrimaryHex: String = "#A855F7",
    val customWallpaperUri: String = "",
    val wallpaperDim: Float = 0.50f,
    val glassOpacity: Float = 0.84f,
    val borderGlow: Float = 0.62f,
    val particlesEnabled: Boolean = true,
    val particleDensity: Int = 18,
    val highFpsMode: Boolean = true,
    val fontScale: Float = 1.0f,
    val floatingMiniCel: Boolean = false,
    val floatingTipsShown: Boolean = false,
    val floatingIdlePeekEnabled: Boolean = true,
    val codeWordWrap: Boolean = true,

    // Shizuku, Agent, Assistant & Tools
    val shizukuAutoGuard: Boolean = true,
    val ramGuardThresholdMb: Int = 1536,
    val agentModeEnabled: Boolean = false,
    val agentAutoContinue: Boolean = false, // Auto-Run: ping Cel after every reply until [Cel_Agent_End]
    val agentModeOnboardingSeen: Boolean = false,
    val agentAutoApproveSafe: Boolean = false,
    val agentWorkspacePath: String = "/sdcard/Documents/CelliumProjects",
    val agentWorkspacePrompted: Boolean = false,
    val webSearchAutoEnabled: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val imageGenEnabled: Boolean = true,
    val assistantAutoAttachScreenshot: Boolean = true,
    val appIndexIntervalDays: Int = 7, // 1 = Daily, 7 = Weekly, 0 = Manual
    val lastAppIndexMs: Long = 0L,
    val appIndexCacheJson: String = "[]",

    // Cloud Storage Tier, Exclusions & Owner Override
    val cloudStorageTier: String = "free", // "free" | "cellium_plus"
    val ownerUnlimitedStorage: Boolean = false,
    val excludedSyncSessionIds: Set<String> = emptySet(),

    // Mood Engine, Retry & Providers UX
    val moodMethod: String = "inline_tag", // "inline_tag" (Method 1 default) or "background_ai" (Method 2)
    val autoCompactEnabled: Boolean = false, // Smart auto-compact at 90% context, keeping the last 7 messages verbatim
    val maxAutoRetries: Int = 10,
    val hiddenProviderIds: Set<String> = emptySet(),
    val starredModelsJson: String = "[]",

    // Voice, TTS, STT, Typing Speed, SFX, Haptics, Start-up Sound & Wake Word
    val soundsEnabled: Boolean = true,
    val animaleseEnabled: Boolean = true,
    val typingSoundStyle: String = "scratchin_melodii", // "scratchin_melodii" (Groove Synth default) or "animal_crossing" (Cozy Chatter)
    val typingSoundPitch: Float = 1.0f, // 0.25f..2.50f
    val typingSoundCadence: String = "word", // "word" or "letter"
    val typingSpeed: String = "medium", // "super_slow", "slow", "medium", "fast", "very_fast", "instant"
    val hapticsEnabled: Boolean = true,
    val sfxVolume: Float = 0.80f,
    // Normal Chat Voice (Speaker button / Auto-read in Chat)
    val ttsEngine: String = "edge", // "synth", "edge", "polly", "tiktok", "google", "system"
    val ttsVoiceName: String = "en-US-AvaMultilingualNeural",
    val ttsPitch: Float = 1.0f, // 0.25f..2.50f
    val ttsSpeechRate: Float = 1.04f, // 0.50f..2.20f
    // Live Mode, Floating Cel & Assistant Pop-up Voice
    val liveTtsEngine: String = "edge",
    val liveTtsVoiceName: String = "en-US-AvaMultilingualNeural",
    val liveTtsPitch: Float = 1.0f, // 0.25f..2.50f
    val liveTtsSpeechRate: Float = 1.04f, // 0.50f..2.20f
    // Customizable Assistant Start-up Sound (22 presets + custom audio + Shuffle ON/OFF + Exclude pool)
    val startupSoundId: String = "soft_celesta",
    val startupSoundCustomPath: String = "",
    val deletedStartupSoundIds: Set<String> = emptySet(),
    val startupSoundShuffleEnabled: Boolean = false,
    val startupSoundExcludedIds: Set<String> = emptySet(),
    val sttEngine: String = "device", // "device", "groq_whisper", "pollinations_audio", "openai_whisper", "huggingface_whisper"
    val sttApiKey: String = "",
    val sttModel: String = "",
    val voiceAiFilterEnabled: Boolean = true,
    val autoReadReplies: Boolean = false,
    val liveHandsFreeLoop: Boolean = true,
    val liveAuroraSmoke: Boolean = true,
    val liveBackgroundWave: Boolean = true,
    val wakeWordEnabled: Boolean = false,
    val wakeWordCustomPath: String = "",
    val wakeWordSensitivity: Float = 0.25f, // Internal threshold 0.05..0.90 (UI displays intuitive 1.0 - threshold)
    val wakeWordScreenOnOnly: Boolean = true,
    val wakeWordShizukuHideDot: Boolean = false,

    // Locked Chats Vault & Sync Timestamp
    val vaultPinHash: String = "",
    val prefsUpdatedAtMs: Long = 0L,

    // Arena Mode Remembered Slots (synced with Cloud)
    val arenaProviderA: String = "preset_pollinations_free",
    val arenaModelA: String = "openai-fast",
    val arenaPersonaA: String = "default",
    val arenaProviderB: String = "preset_pollinations_free",
    val arenaModelB: String = "openai-fast",
    val arenaPersonaB: String = "celeste",

    // Multi-Provider Illume Image Studio + Full Kaggle Cloud GPU Pipeline
    val imagineProvider: String = "aihorde",
    val imagineModel: String = "Auto (Fastest)",
    val imagineApiKey: String = "",
    val imagineCustomUrl: String = "",
    val imagineAskEngineInChat: Boolean = true,
    val kaggleUsername: String = "",
    val kaggleKey: String = "",
    val kaggleKernelSlug: String = "cellium-imagine",
    val kaggleModelId: String = "lykon/dreamshaper-xl-v2-turbo",
    val kagglePreset: String = "✨ DreamShaper XL Turbo v2 (fast, public HF)",
    val kaggleModelMode: String = "huggingface", // "huggingface" | "civitai"
    val kaggleHfModel: String = "lykon/dreamshaper-xl-v2-turbo",
    val kaggleCivitaiUrl: String = "",
    val kaggleLoraUrl: String = "",
    val kaggleLoraStrength: Float = 0.9f,
    val kaggleSteps: Int = 8,
    val kaggleSize: String = "832x1216 (9:16)",
    val kaggleGuidance: Float = 2.0f,
    val kaggleNegativePrompt: String = "worst quality, low quality, ugly, blurry, deformed, bad anatomy, watermark, signature",
    val kaggleAutoClean: Boolean = true,
    val kaggleEnhancerModel: String = "",
    val kagglePrompt: String = "",
    val kaggleStickyPrompt: String = "",
    val kaggleBatch: Int = 1,
    val kaggleSeed: Long = -1L,
    val kaggleDialogMode: String = "simple", // "simple" | "advanced"
    val kaggleCacheMapJson: String = "{}",

    // On-Device Local Model Path & Zero-Copy Mounted Registry
    val localModelPath: String = "",
    val localModelName: String = "",
    val localMaxTokens: Int = 512,
    val localUseGpu: Boolean = true,
    val registeredLocalModelsJson: String = "[]",

    // Context & GGUF Modify Menu
    val contextModify: ContextModifyConfig = ContextModifyConfig(),
)

class PreferencesStore(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.celliumDataStore
    private val bootCache = appContext.getSharedPreferences("cellium_boot_cache", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun readCachedInitialPreferences(): CelliumPreferences = CelliumPreferences(
        termsAccepted = bootCache.getBoolean("terms_accepted", false),
        guestMode = bootCache.getBoolean("guest_mode", true),
        onboardingCompleted = bootCache.getBoolean("onboarding_completed", false),
        activeProviderId = bootCache.getString("active_provider_id", "preset_pollinations_free") ?: "preset_pollinations_free",
        themePresetId = bootCache.getString("theme_preset", "neon_violet") ?: "neon_violet",
        mainThemeMode = bootCache.getString("main_theme_mode", "cellium") ?: "cellium",
        normalThemeTone = bootCache.getString("normal_theme_tone", "system") ?: "system",
    )

    private object Keys {
        val TERMS_ACCEPTED = booleanPreferencesKey("terms_accepted")
        val GUEST_MODE = booleanPreferencesKey("guest_mode")
        val USER_NAME = stringPreferencesKey("user_name")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PERSONAS_SEEDED = booleanPreferencesKey("personas_seeded")
        val AVATAR_GENDER = stringPreferencesKey("avatar_gender")
        val AVATAR_GENDER_MIGRATED = booleanPreferencesKey("avatar_gender_female_v2")
        val DEFAULT_PERSONA = stringPreferencesKey("default_persona")
        val ACTIVE_PROVIDER_ID = stringPreferencesKey("active_provider_id")
        val MAIN_THEME_MODE = stringPreferencesKey("main_theme_mode")
        val NORMAL_THEME_TONE = stringPreferencesKey("normal_theme_tone")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val CUSTOM_PRIMARY_HEX = stringPreferencesKey("custom_primary_hex")
        val CUSTOM_WALLPAPER_URI = stringPreferencesKey("custom_wallpaper_uri")
        val WALLPAPER_DIM = floatPreferencesKey("wallpaper_dim")
        val GLASS_OPACITY = floatPreferencesKey("glass_opacity")
        val BORDER_GLOW = floatPreferencesKey("border_glow")
        val PARTICLES_ENABLED = booleanPreferencesKey("particles_enabled")
        val PARTICLE_DENSITY = intPreferencesKey("particle_density")
        val HIGH_FPS = booleanPreferencesKey("high_fps")
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val FLOATING_MINI_CEL = booleanPreferencesKey("floating_mini_cel")
        val CODE_WORD_WRAP = booleanPreferencesKey("code_word_wrap")
        val SHIZUKU_AUTO_GUARD = booleanPreferencesKey("shizuku_auto_guard")
        val RAM_GUARD_THRESHOLD_MB = intPreferencesKey("ram_guard_threshold_mb")
        val AGENT_MODE = booleanPreferencesKey("agent_mode")
        val AGENT_AUTO_CONTINUE = booleanPreferencesKey("agent_auto_continue")
        val AGENT_MODE_ONBOARDING_SEEN = booleanPreferencesKey("agent_mode_onboarding_seen")
        val AGENT_AUTO_APPROVE_SAFE = booleanPreferencesKey("agent_auto_approve_safe")
        val AGENT_WORKSPACE_PATH = stringPreferencesKey("agent_workspace_path")
        val AGENT_WORKSPACE_PROMPTED = booleanPreferencesKey("agent_workspace_prompted")
        val WEB_SEARCH_AUTO = booleanPreferencesKey("web_search_auto")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val ASSISTANT_AUTO_SCREENSHOT = booleanPreferencesKey("assistant_auto_screenshot")
        val APP_INDEX_INTERVAL_DAYS = intPreferencesKey("app_index_interval_days")
        val LAST_APP_INDEX_MS = longPreferencesKey("last_app_index_ms")
        val APP_INDEX_CACHE_JSON = stringPreferencesKey("app_index_cache_json")
        val CLOUD_STORAGE_TIER = stringPreferencesKey("cloud_storage_tier")
        val OWNER_UNLIMITED_STORAGE = booleanPreferencesKey("owner_unlimited_storage")
        val EXCLUDED_SYNC_SESSION_IDS = stringSetPreferencesKey("excluded_sync_session_ids")
        val MOOD_METHOD = stringPreferencesKey("mood_method")
        val AUTO_COMPACT = booleanPreferencesKey("auto_compact")
        val MAX_AUTO_RETRIES = intPreferencesKey("max_auto_retries")
        val HIDDEN_PROVIDER_IDS = stringSetPreferencesKey("hidden_provider_ids")
        val STARRED_MODELS_JSON = stringPreferencesKey("starred_models_json")
        val SOUNDS_ENABLED = booleanPreferencesKey("sounds_enabled")
        val ANIMALESE_ENABLED = booleanPreferencesKey("animalese_enabled")
        val TYPING_SOUND_STYLE = stringPreferencesKey("typing_sound_style")
        val TYPING_SOUND_PITCH = floatPreferencesKey("typing_sound_pitch")
        val TYPING_SOUND_CADENCE = stringPreferencesKey("typing_sound_cadence")
        val TYPING_SPEED = stringPreferencesKey("typing_speed")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val SFX_VOLUME = floatPreferencesKey("sfx_volume")
        val TTS_ENGINE = stringPreferencesKey("tts_engine")
        val TTS_VOICE = stringPreferencesKey("tts_voice")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val LIVE_TTS_ENGINE = stringPreferencesKey("live_tts_engine")
        val LIVE_TTS_VOICE = stringPreferencesKey("live_tts_voice")
        val LIVE_TTS_PITCH = floatPreferencesKey("live_tts_pitch")
        val LIVE_TTS_RATE = floatPreferencesKey("live_tts_rate")
        val STARTUP_SOUND_ID = stringPreferencesKey("startup_sound_id")
        val STARTUP_SOUND_CUSTOM_PATH = stringPreferencesKey("startup_sound_custom_path")
        val DELETED_STARTUP_SOUND_IDS = stringSetPreferencesKey("deleted_startup_sound_ids")
        val STARTUP_SOUND_SHUFFLE = booleanPreferencesKey("startup_sound_shuffle")
        val STARTUP_SOUND_EXCLUDED_IDS = stringSetPreferencesKey("startup_sound_excluded_ids")
        val STT_ENGINE = stringPreferencesKey("stt_engine")
        val STT_API_KEY = stringPreferencesKey("stt_api_key")
        val STT_MODEL = stringPreferencesKey("stt_model")
        val VOICE_AI_FILTER = booleanPreferencesKey("voice_ai_filter")
        val AUTO_READ = booleanPreferencesKey("auto_read")
        val LIVE_HANDS_FREE = booleanPreferencesKey("live_hands_free")
        val LIVE_AURORA_SMOKE = booleanPreferencesKey("live_aurora_smoke")
        val LIVE_BACKGROUND_WAVE = booleanPreferencesKey("live_background_wave")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val WAKE_WORD_CUSTOM_PATH = stringPreferencesKey("wake_word_custom_path")
        val WAKE_WORD_SENSITIVITY = floatPreferencesKey("wake_word_sensitivity")
        val WAKE_WORD_SCREEN_ON_ONLY = booleanPreferencesKey("wake_word_screen_on_only")
        val WAKE_WORD_SHIZUKU_HIDE_DOT = booleanPreferencesKey("wake_word_shizuku_hide_dot")
        val SETTINGS_ADVANCED_MODE = booleanPreferencesKey("settings_advanced_mode")
        val SHOW_AVATAR_ANIM_NAME = booleanPreferencesKey("show_avatar_anim_name")
        val SHOW_KOLAB_TAB = booleanPreferencesKey("show_kolab_tab")
        val SETTINGS_VISIT_COUNTS_JSON = stringPreferencesKey("settings_visit_counts_json")
        val FLOATING_IDLE_PEEK_ENABLED = booleanPreferencesKey("floating_idle_peek_enabled")
        val IMAGE_GEN_ENABLED = booleanPreferencesKey("image_gen_enabled")
        val VAULT_PIN_HASH = stringPreferencesKey("vault_pin_hash")
        val PREFS_UPDATED_AT_MS = longPreferencesKey("prefs_updated_at_ms")
        val FLOATING_TIPS_SHOWN = booleanPreferencesKey("floating_tips_shown")
        val ARENA_PROVIDER_A = stringPreferencesKey("arena_provider_a")
        val ARENA_MODEL_A = stringPreferencesKey("arena_model_a")
        val ARENA_PERSONA_A = stringPreferencesKey("arena_persona_a")
        val ARENA_PROVIDER_B = stringPreferencesKey("arena_provider_b")
        val ARENA_MODEL_B = stringPreferencesKey("arena_model_b")
        val ARENA_PERSONA_B = stringPreferencesKey("arena_persona_b")
        val IMAGINE_PROVIDER = stringPreferencesKey("imagine_provider")
        val IMAGINE_MODEL = stringPreferencesKey("imagine_model")
        val IMAGINE_API_KEY = stringPreferencesKey("imagine_api_key")
        val IMAGINE_CUSTOM_URL = stringPreferencesKey("imagine_custom_url")
        val IMAGINE_ASK_ENGINE_IN_CHAT = booleanPreferencesKey("imagine_ask_engine_in_chat")
        val KAGGLE_USERNAME = stringPreferencesKey("kaggle_username")
        val KAGGLE_KEY = stringPreferencesKey("kaggle_key")
        val KAGGLE_SLUG = stringPreferencesKey("kaggle_slug")
        val KAGGLE_MODEL = stringPreferencesKey("kaggle_model")
        val KAGGLE_PRESET = stringPreferencesKey("kaggle_preset")
        val KAGGLE_MODEL_MODE = stringPreferencesKey("kaggle_model_mode")
        val KAGGLE_HF_MODEL = stringPreferencesKey("kaggle_hf_model")
        val KAGGLE_CIVITAI_URL = stringPreferencesKey("kaggle_civitai_url")
        val KAGGLE_LORA_URL = stringPreferencesKey("kaggle_lora_url")
        val KAGGLE_LORA_STRENGTH = floatPreferencesKey("kaggle_lora_strength")
        val KAGGLE_STEPS = intPreferencesKey("kaggle_steps")
        val KAGGLE_SIZE = stringPreferencesKey("kaggle_size")
        val KAGGLE_GUIDANCE = floatPreferencesKey("kaggle_guidance")
        val KAGGLE_NEGATIVE_PROMPT = stringPreferencesKey("kaggle_negative_prompt")
        val KAGGLE_AUTO_CLEAN = booleanPreferencesKey("kaggle_auto_clean")
        val KAGGLE_ENHANCER_MODEL = stringPreferencesKey("kaggle_enhancer_model")
        val KAGGLE_PROMPT = stringPreferencesKey("kaggle_prompt")
        val KAGGLE_STICKY_PROMPT = stringPreferencesKey("kaggle_sticky_prompt")
        val KAGGLE_BATCH = intPreferencesKey("kaggle_batch")
        val KAGGLE_SEED = longPreferencesKey("kaggle_seed")
        val KAGGLE_DIALOG_MODE = stringPreferencesKey("kaggle_dialog_mode")
        val KAGGLE_CACHE_MAP_JSON = stringPreferencesKey("kaggle_cache_map_json")
        val LOCAL_MODEL_PATH = stringPreferencesKey("local_model_path")
        val LOCAL_MODEL_NAME = stringPreferencesKey("local_model_name")
        val LOCAL_MAX_TOKENS = intPreferencesKey("local_max_tokens")
        val LOCAL_USE_GPU = booleanPreferencesKey("local_use_gpu")
        val REGISTERED_LOCAL_MODELS = stringPreferencesKey("registered_local_models_json")

        // Context Modify & GGUF Params
        val CTX_PERSONA = booleanPreferencesKey("ctx_persona")
        val CTX_MEMORIES = booleanPreferencesKey("ctx_memories")
        val CTX_ILLUME = booleanPreferencesKey("ctx_illume")
        val CTX_AGENT = booleanPreferencesKey("ctx_agent")
        val CTX_MOOD = booleanPreferencesKey("ctx_mood")
        val CTX_HISTORY_LIMIT = intPreferencesKey("ctx_history_limit")
        val CTX_HISTORY_V25_SET = booleanPreferencesKey("ctx_history_v25_set")
        val GGUF_CTX_LEN = intPreferencesKey("gguf_ctx_len")
        val GGUF_MAX_TOKENS = intPreferencesKey("gguf_max_tokens")
        val GGUF_TEMP = floatPreferencesKey("gguf_temp")
        val GGUF_TOP_P = floatPreferencesKey("gguf_top_p")
        val GGUF_TOP_K = intPreferencesKey("gguf_top_k")
        val GGUF_REPEAT_PENALTY = floatPreferencesKey("gguf_repeat_penalty")
        val GGUF_THREADS = intPreferencesKey("gguf_threads")
        val GGUF_USE_MMAP = booleanPreferencesKey("gguf_use_mmap")
        val GGUF_FLASH_ATTN = booleanPreferencesKey("gguf_flash_attn")
        val GGUF_GPU_LAYERS = intPreferencesKey("gguf_gpu_layers")
    }

    val preferencesFlow: Flow<CelliumPreferences> = dataStore.data.map { p ->
        val savedImagineProv = p[Keys.IMAGINE_PROVIDER]
        val savedImagineKey = p[Keys.IMAGINE_API_KEY].orEmpty()
        // Auto-upgrade legacy keyless Pollinations default (which now returns 402/503) to keyless AI Horde
        val effectiveImagineProv = when {
            savedImagineProv.isNullOrBlank() -> "aihorde"
            savedImagineProv == "pollinations" && savedImagineKey.isBlank() -> "aihorde"
            else -> savedImagineProv
        }
        val rawImagineModel = p[Keys.IMAGINE_MODEL]
        val safeImagineModel = when {
            effectiveImagineProv == "aihorde" && (rawImagineModel.isNullOrBlank() || rawImagineModel == "sana" || rawImagineModel == "flux") -> "Auto (Fastest)"
            rawImagineModel.isNullOrBlank() -> "Auto (Fastest)"
            else -> rawImagineModel
        }
        val rawAvatarGender = p[Keys.AVATAR_GENDER]
        val avatarMigrated = p[Keys.AVATAR_GENDER_MIGRATED] ?: false
        val effectiveAvatarGender = when {
            rawAvatarGender.isNullOrBlank() -> "Female"
            rawAvatarGender == "Chibi" && !avatarMigrated -> "Female"
            else -> rawAvatarGender
        }
        CelliumPreferences(
            termsAccepted = p[Keys.TERMS_ACCEPTED] ?: false,
            guestMode = p[Keys.GUEST_MODE] ?: true,
            userName = p[Keys.USER_NAME] ?: "",
            onboardingCompleted = p[Keys.ONBOARDING_COMPLETED] ?: false,
            personasSeeded = p[Keys.PERSONAS_SEEDED] ?: false,
            avatarGender = effectiveAvatarGender,
            defaultPersonaId = p[Keys.DEFAULT_PERSONA] ?: "default",
            activeProviderId = p[Keys.ACTIVE_PROVIDER_ID] ?: "preset_pollinations_free",
            settingsAdvancedMode = p[Keys.SETTINGS_ADVANCED_MODE] ?: false,
            showAvatarAnimName = p[Keys.SHOW_AVATAR_ANIM_NAME] ?: false,
            showKolabTab = p[Keys.SHOW_KOLAB_TAB] ?: true,
            settingsVisitCountsJson = p[Keys.SETTINGS_VISIT_COUNTS_JSON] ?: "{}",
            mainThemeMode = p[Keys.MAIN_THEME_MODE] ?: "cellium",
            normalThemeTone = p[Keys.NORMAL_THEME_TONE] ?: "system",
            themePresetId = p[Keys.THEME_PRESET] ?: "neon_violet",
            customPrimaryHex = p[Keys.CUSTOM_PRIMARY_HEX] ?: "#A855F7",
            customWallpaperUri = p[Keys.CUSTOM_WALLPAPER_URI] ?: "",
            wallpaperDim = p[Keys.WALLPAPER_DIM] ?: 0.50f,
            glassOpacity = p[Keys.GLASS_OPACITY] ?: 0.84f,
            borderGlow = p[Keys.BORDER_GLOW] ?: 0.62f,
            particlesEnabled = p[Keys.PARTICLES_ENABLED] ?: true,
            particleDensity = p[Keys.PARTICLE_DENSITY] ?: 18,
            highFpsMode = p[Keys.HIGH_FPS] ?: true,
            fontScale = p[Keys.FONT_SCALE] ?: 1.0f,
            floatingMiniCel = p[Keys.FLOATING_MINI_CEL] ?: false,
            floatingTipsShown = p[Keys.FLOATING_TIPS_SHOWN] ?: false,
            floatingIdlePeekEnabled = p[Keys.FLOATING_IDLE_PEEK_ENABLED] ?: true,
            codeWordWrap = p[Keys.CODE_WORD_WRAP] ?: true,
            shizukuAutoGuard = p[Keys.SHIZUKU_AUTO_GUARD] ?: true,
            ramGuardThresholdMb = p[Keys.RAM_GUARD_THRESHOLD_MB] ?: 1536,
            agentModeEnabled = p[Keys.AGENT_MODE] ?: false,
            agentAutoContinue = p[Keys.AGENT_AUTO_CONTINUE] ?: false,
            agentModeOnboardingSeen = p[Keys.AGENT_MODE_ONBOARDING_SEEN] ?: false,
            agentAutoApproveSafe = p[Keys.AGENT_AUTO_APPROVE_SAFE] ?: false,
            agentWorkspacePath = p[Keys.AGENT_WORKSPACE_PATH] ?: "/sdcard/Documents/CelliumProjects",
            agentWorkspacePrompted = p[Keys.AGENT_WORKSPACE_PROMPTED] ?: false,
            webSearchAutoEnabled = p[Keys.WEB_SEARCH_AUTO] ?: false,
            notificationsEnabled = p[Keys.NOTIFICATIONS_ENABLED] ?: true,
            imageGenEnabled = p[Keys.IMAGE_GEN_ENABLED] ?: true,
            assistantAutoAttachScreenshot = p[Keys.ASSISTANT_AUTO_SCREENSHOT] ?: true,
            appIndexIntervalDays = (p[Keys.APP_INDEX_INTERVAL_DAYS] ?: 7).coerceIn(0, 30),
            lastAppIndexMs = p[Keys.LAST_APP_INDEX_MS] ?: 0L,
            appIndexCacheJson = p[Keys.APP_INDEX_CACHE_JSON] ?: "[]",
            cloudStorageTier = p[Keys.CLOUD_STORAGE_TIER] ?: "free",
            ownerUnlimitedStorage = p[Keys.OWNER_UNLIMITED_STORAGE] ?: false,
            excludedSyncSessionIds = p[Keys.EXCLUDED_SYNC_SESSION_IDS] ?: emptySet(),
            moodMethod = p[Keys.MOOD_METHOD] ?: "inline_tag",
            autoCompactEnabled = p[Keys.AUTO_COMPACT] ?: false,
            maxAutoRetries = (p[Keys.MAX_AUTO_RETRIES] ?: 10).let { if (it < 0) -1 else it.coerceIn(0, 999) },
            hiddenProviderIds = p[Keys.HIDDEN_PROVIDER_IDS] ?: emptySet(),
            starredModelsJson = p[Keys.STARRED_MODELS_JSON] ?: "[]",
            soundsEnabled = p[Keys.SOUNDS_ENABLED] ?: true,
            animaleseEnabled = p[Keys.ANIMALESE_ENABLED] ?: true,
            typingSoundStyle = p[Keys.TYPING_SOUND_STYLE] ?: "scratchin_melodii",
            typingSoundPitch = (p[Keys.TYPING_SOUND_PITCH] ?: 1.0f).coerceIn(0.25f, 2.50f),
            typingSoundCadence = p[Keys.TYPING_SOUND_CADENCE] ?: "word",
            typingSpeed = p[Keys.TYPING_SPEED] ?: "medium",
            hapticsEnabled = p[Keys.HAPTICS_ENABLED] ?: true,
            sfxVolume = p[Keys.SFX_VOLUME] ?: 0.80f,
            ttsEngine = p[Keys.TTS_ENGINE] ?: "edge",
            ttsVoiceName = p[Keys.TTS_VOICE] ?: "en-US-AvaMultilingualNeural",
            ttsPitch = (p[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.25f, 2.50f),
            ttsSpeechRate = (p[Keys.TTS_RATE] ?: 1.04f).coerceIn(0.50f, 2.20f),
            liveTtsEngine = p[Keys.LIVE_TTS_ENGINE] ?: (p[Keys.TTS_ENGINE] ?: "edge"),
            liveTtsVoiceName = p[Keys.LIVE_TTS_VOICE] ?: (p[Keys.TTS_VOICE] ?: "en-US-AvaMultilingualNeural"),
            liveTtsPitch = (p[Keys.LIVE_TTS_PITCH] ?: (p[Keys.TTS_PITCH] ?: 1.0f)).coerceIn(0.25f, 2.50f),
            liveTtsSpeechRate = (p[Keys.LIVE_TTS_RATE] ?: (p[Keys.TTS_RATE] ?: 1.04f)).coerceIn(0.50f, 2.20f),
            startupSoundId = p[Keys.STARTUP_SOUND_ID] ?: "soft_celesta",
            startupSoundCustomPath = p[Keys.STARTUP_SOUND_CUSTOM_PATH] ?: "",
            deletedStartupSoundIds = p[Keys.DELETED_STARTUP_SOUND_IDS] ?: emptySet(),
            startupSoundShuffleEnabled = p[Keys.STARTUP_SOUND_SHUFFLE] ?: false,
            startupSoundExcludedIds = p[Keys.STARTUP_SOUND_EXCLUDED_IDS] ?: emptySet(),
            sttEngine = p[Keys.STT_ENGINE] ?: "device",
            sttApiKey = p[Keys.STT_API_KEY] ?: "",
            sttModel = p[Keys.STT_MODEL] ?: "",
            voiceAiFilterEnabled = p[Keys.VOICE_AI_FILTER] ?: true,
            autoReadReplies = p[Keys.AUTO_READ] ?: false,
            liveHandsFreeLoop = p[Keys.LIVE_HANDS_FREE] ?: true,
            liveAuroraSmoke = p[Keys.LIVE_AURORA_SMOKE] ?: true,
            liveBackgroundWave = p[Keys.LIVE_BACKGROUND_WAVE] ?: true,
            wakeWordEnabled = p[Keys.WAKE_WORD_ENABLED] ?: false,
            wakeWordCustomPath = p[Keys.WAKE_WORD_CUSTOM_PATH] ?: "",
            wakeWordSensitivity = (p[Keys.WAKE_WORD_SENSITIVITY] ?: 0.25f).coerceIn(0.05f, 0.90f),
            wakeWordScreenOnOnly = p[Keys.WAKE_WORD_SCREEN_ON_ONLY] ?: true,
            wakeWordShizukuHideDot = p[Keys.WAKE_WORD_SHIZUKU_HIDE_DOT] ?: false,
            vaultPinHash = p[Keys.VAULT_PIN_HASH] ?: "",
            prefsUpdatedAtMs = p[Keys.PREFS_UPDATED_AT_MS] ?: 0L,
            arenaProviderA = p[Keys.ARENA_PROVIDER_A] ?: "preset_pollinations_free",
            arenaModelA = p[Keys.ARENA_MODEL_A] ?: "openai-fast",
            arenaPersonaA = p[Keys.ARENA_PERSONA_A] ?: "default",
            arenaProviderB = p[Keys.ARENA_PROVIDER_B] ?: "preset_pollinations_free",
            arenaModelB = p[Keys.ARENA_MODEL_B] ?: "openai-fast",
            arenaPersonaB = p[Keys.ARENA_PERSONA_B] ?: "celeste",
            imagineProvider = effectiveImagineProv,
            imagineModel = safeImagineModel,
            imagineApiKey = savedImagineKey,
            imagineCustomUrl = p[Keys.IMAGINE_CUSTOM_URL] ?: "",
            imagineAskEngineInChat = p[Keys.IMAGINE_ASK_ENGINE_IN_CHAT] ?: true,
            kaggleUsername = p[Keys.KAGGLE_USERNAME] ?: "",
            kaggleKey = p[Keys.KAGGLE_KEY] ?: "",
            kaggleKernelSlug = p[Keys.KAGGLE_SLUG] ?: "cellium-imagine",
            kaggleModelId = p[Keys.KAGGLE_MODEL] ?: "lykon/dreamshaper-xl-v2-turbo",
            kagglePreset = p[Keys.KAGGLE_PRESET] ?: "✨ DreamShaper XL Turbo v2 (fast, public HF)",
            kaggleModelMode = p[Keys.KAGGLE_MODEL_MODE] ?: "huggingface",
            kaggleHfModel = p[Keys.KAGGLE_HF_MODEL] ?: "lykon/dreamshaper-xl-v2-turbo",
            kaggleCivitaiUrl = p[Keys.KAGGLE_CIVITAI_URL] ?: "",
            kaggleLoraUrl = p[Keys.KAGGLE_LORA_URL] ?: "",
            kaggleLoraStrength = (p[Keys.KAGGLE_LORA_STRENGTH] ?: 0.9f).coerceIn(0.1f, 2.0f),
            kaggleSteps = (p[Keys.KAGGLE_STEPS] ?: 8).coerceIn(1, 100),
            kaggleSize = p[Keys.KAGGLE_SIZE] ?: "832x1216 (9:16)",
            kaggleGuidance = (p[Keys.KAGGLE_GUIDANCE] ?: 2.0f).coerceIn(0f, 20f),
            kaggleNegativePrompt = p[Keys.KAGGLE_NEGATIVE_PROMPT]
                ?: "worst quality, low quality, ugly, blurry, deformed, bad anatomy, watermark, signature",
            kaggleAutoClean = p[Keys.KAGGLE_AUTO_CLEAN] ?: true,
            kaggleEnhancerModel = p[Keys.KAGGLE_ENHANCER_MODEL] ?: "",
            kagglePrompt = p[Keys.KAGGLE_PROMPT] ?: "",
            kaggleStickyPrompt = p[Keys.KAGGLE_STICKY_PROMPT] ?: "",
            kaggleBatch = (p[Keys.KAGGLE_BATCH] ?: 1).coerceIn(1, 20),
            kaggleSeed = p[Keys.KAGGLE_SEED] ?: -1L,
            kaggleDialogMode = p[Keys.KAGGLE_DIALOG_MODE] ?: "simple",
            kaggleCacheMapJson = p[Keys.KAGGLE_CACHE_MAP_JSON] ?: "{}",
            localModelPath = p[Keys.LOCAL_MODEL_PATH] ?: "",
            localModelName = p[Keys.LOCAL_MODEL_NAME] ?: "",
            localMaxTokens = p[Keys.LOCAL_MAX_TOKENS] ?: 512,
            localUseGpu = p[Keys.LOCAL_USE_GPU] ?: true,
            registeredLocalModelsJson = p[Keys.REGISTERED_LOCAL_MODELS] ?: "[]",
            contextModify = ContextModifyConfig(
                includePersona = p[Keys.CTX_PERSONA] ?: true,
                includeMemories = p[Keys.CTX_MEMORIES] ?: true,
                includeIllumeInstructions = p[Keys.CTX_ILLUME] ?: true,
                includeAgentInstructions = p[Keys.CTX_AGENT] ?: true,
                includeMoodInstructions = p[Keys.CTX_MOOD] ?: true,
                historyLimit = run {
                    val saved = p[Keys.CTX_HISTORY_LIMIT]
                    val v25Set = p[Keys.CTX_HISTORY_V25_SET] ?: false
                    // Auto-upgrade legacy v24 untouched default (12 msgs = 6 turns) to 120 msgs so Cel remembers full chats!
                    val effective = if (!v25Set && (saved == null || saved == 12)) 120 else (saved ?: 120)
                    effective.coerceIn(2, 200)
                },
                ggufContextLength = (p[Keys.GGUF_CTX_LEN] ?: 1024).coerceIn(256, 32768),
                ggufMaxTokens = (p[Keys.GGUF_MAX_TOKENS] ?: 512).coerceIn(64, 16384),
                ggufTemperature = (p[Keys.GGUF_TEMP] ?: 0.7f).coerceIn(0f, 2f),
                ggufTopP = (p[Keys.GGUF_TOP_P] ?: 0.90f).coerceIn(0.1f, 1f),
                ggufTopK = (p[Keys.GGUF_TOP_K] ?: 40).coerceIn(1, 128),
                ggufRepeatPenalty = (p[Keys.GGUF_REPEAT_PENALTY] ?: 1.12f).coerceIn(1.0f, 1.5f),
                ggufThreads = (p[Keys.GGUF_THREADS] ?: 4).coerceIn(1, 16),
                ggufUseMmap = p[Keys.GGUF_USE_MMAP] ?: true,
                ggufFlashAttention = p[Keys.GGUF_FLASH_ATTN] ?: false,
                ggufGpuLayers = (p[Keys.GGUF_GPU_LAYERS] ?: 0).coerceIn(0, 99),
            ),
        )
    }

    fun decodeStarredModels(raw: String): List<StarredModelEntry> =
        runCatching { json.decodeFromString<List<StarredModelEntry>>(raw) }.getOrDefault(emptyList())

    fun encodeStarredModels(list: List<StarredModelEntry>): String =
        runCatching { json.encodeToString(list) }.getOrDefault("[]")

    fun decodeRegisteredLocalModels(raw: String): List<RegisteredLocalModel> =
        runCatching { json.decodeFromString<List<RegisteredLocalModel>>(raw) }.getOrDefault(emptyList())

    fun encodeRegisteredLocalModels(list: List<RegisteredLocalModel>): String =
        runCatching { json.encodeToString(list) }.getOrDefault("[]")

    suspend fun acceptTerms() {
        bootCache.edit().putBoolean("terms_accepted", true).apply()
        dataStore.edit { it[Keys.TERMS_ACCEPTED] = true }
    }
    suspend fun setGuestMode(guest: Boolean) {
        bootCache.edit().putBoolean("guest_mode", guest).apply()
        dataStore.edit { it[Keys.GUEST_MODE] = guest }
    }
    suspend fun updateUserName(name: String) {
        dataStore.edit {
            it[Keys.USER_NAME] = name.trim().take(40)
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun completeOnboarding() {
        bootCache.edit()
            .putBoolean("terms_accepted", true)
            .putBoolean("onboarding_completed", true)
            .apply()
        dataStore.edit {
            it[Keys.TERMS_ACCEPTED] = true
            it[Keys.ONBOARDING_COMPLETED] = true
        }
    }
    suspend fun markPersonasSeeded() { dataStore.edit { it[Keys.PERSONAS_SEEDED] = true } }
    suspend fun updateAvatarGender(gender: String) {
        dataStore.edit {
            it[Keys.AVATAR_GENDER] = gender
            it[Keys.AVATAR_GENDER_MIGRATED] = true
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun restartSetupWizard() {
        bootCache.edit()
            .putBoolean("terms_accepted", true)
            .putBoolean("onboarding_completed", false)
            .apply()
        dataStore.edit {
            it[Keys.TERMS_ACCEPTED] = true
            it[Keys.ONBOARDING_COMPLETED] = false
        }
    }
    suspend fun updateDefaultPersona(id: String) {
        dataStore.edit {
            it[Keys.DEFAULT_PERSONA] = id
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateActiveProviderId(id: String) {
        bootCache.edit().putString("active_provider_id", id).apply()
        dataStore.edit { it[Keys.ACTIVE_PROVIDER_ID] = id }
    }
    suspend fun updateMainThemeMode(mode: String, normalTone: String? = null) {
        val safeMode = if (mode == "normal") "normal" else "cellium"
        bootCache.edit().putString("main_theme_mode", safeMode).apply()
        if (normalTone != null) bootCache.edit().putString("normal_theme_tone", normalTone).apply()
        dataStore.edit {
            it[Keys.MAIN_THEME_MODE] = safeMode
            if (normalTone != null) it[Keys.NORMAL_THEME_TONE] = normalTone
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateThemePreset(id: String) {
        bootCache.edit().putString("theme_preset", id).apply()
        dataStore.edit {
            it[Keys.THEME_PRESET] = id
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateAssistantAutoScreenshot(enabled: Boolean) {
        dataStore.edit {
            it[Keys.ASSISTANT_AUTO_SCREENSHOT] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateAppIndexSettings(intervalDays: Int) {
        dataStore.edit { it[Keys.APP_INDEX_INTERVAL_DAYS] = intervalDays.coerceIn(0, 30) }
    }
    suspend fun saveAppIndexCache(jsonString: String, scannedAtMs: Long) {
        dataStore.edit {
            it[Keys.APP_INDEX_CACHE_JSON] = jsonString
            it[Keys.LAST_APP_INDEX_MS] = scannedAtMs
        }
    }
    suspend fun markAgentModeOnboardingSeen() {
        dataStore.edit { it[Keys.AGENT_MODE_ONBOARDING_SEEN] = true }
    }
    suspend fun updateCloudStorageTier(tier: String) {
        dataStore.edit {
            it[Keys.CLOUD_STORAGE_TIER] = tier
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateOwnerUnlimitedStorage(enabled: Boolean) {
        dataStore.edit {
            it[Keys.OWNER_UNLIMITED_STORAGE] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun toggleExcludedSyncSession(sessionId: String, excluded: Boolean) {
        dataStore.edit { prefs ->
            val next = (prefs[Keys.EXCLUDED_SYNC_SESSION_IDS] ?: emptySet()).toMutableSet()
            if (excluded) next.add(sessionId) else next.remove(sessionId)
            prefs[Keys.EXCLUDED_SYNC_SESSION_IDS] = next
            prefs[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateCustomPrimaryHex(hex: String) {
        dataStore.edit {
            it[Keys.CUSTOM_PRIMARY_HEX] = hex
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateCustomWallpaperUri(uri: String) { dataStore.edit { it[Keys.CUSTOM_WALLPAPER_URI] = uri } }
    suspend fun updateGlassVisuals(dim: Float, opacity: Float, glow: Float, density: Int, fontScale: Float) {
        dataStore.edit {
            it[Keys.WALLPAPER_DIM] = dim.coerceIn(0.15f, 0.88f)
            it[Keys.GLASS_OPACITY] = opacity.coerceIn(0.35f, 0.96f)
            it[Keys.BORDER_GLOW] = glow.coerceIn(0.15f, 1.0f)
            it[Keys.PARTICLE_DENSITY] = density.coerceIn(0, 48)
            it[Keys.FONT_SCALE] = fontScale.coerceIn(0.85f, 1.30f)
        }
    }
    suspend fun updateParticlesEnabled(enabled: Boolean) { dataStore.edit { it[Keys.PARTICLES_ENABLED] = enabled } }
    suspend fun updateHighFpsMode(enabled: Boolean) { dataStore.edit { it[Keys.HIGH_FPS] = enabled } }
    suspend fun updateFloatingMiniCel(enabled: Boolean) { dataStore.edit { it[Keys.FLOATING_MINI_CEL] = enabled } }
    suspend fun updateShowKolabTab(enabled: Boolean) {
        dataStore.edit {
            it[Keys.SHOW_KOLAB_TAB] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateCodeWordWrap(enabled: Boolean) {
        dataStore.edit {
            it[Keys.CODE_WORD_WRAP] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateMoodMethod(method: String) {
        dataStore.edit {
            it[Keys.MOOD_METHOD] = method
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateAutoCompact(enabled: Boolean) {
        dataStore.edit {
            it[Keys.AUTO_COMPACT] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateMaxAutoRetries(count: Int) {
        dataStore.edit {
            it[Keys.MAX_AUTO_RETRIES] = if (count < 0) -1 else count.coerceIn(0, 999)
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateHiddenProviderIds(ids: Set<String>) {
        dataStore.edit {
            it[Keys.HIDDEN_PROVIDER_IDS] = ids
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateStarredModelsJson(rawJson: String) {
        dataStore.edit {
            it[Keys.STARRED_MODELS_JSON] = rawJson
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateRegisteredLocalModelsJson(rawJson: String) { dataStore.edit { it[Keys.REGISTERED_LOCAL_MODELS] = rawJson } }
    suspend fun updateAgentWorkspace(path: String, prompted: Boolean = true) {
        dataStore.edit {
            it[Keys.AGENT_WORKSPACE_PATH] = path.trim().ifBlank { "/sdcard/Documents/CelliumProjects" }
            it[Keys.AGENT_WORKSPACE_PROMPTED] = prompted
        }
    }
    suspend fun updateContextModify(cfg: ContextModifyConfig) {
        dataStore.edit {
            it[Keys.CTX_PERSONA] = cfg.includePersona
            it[Keys.CTX_MEMORIES] = cfg.includeMemories
            it[Keys.CTX_ILLUME] = cfg.includeIllumeInstructions
            it[Keys.CTX_AGENT] = cfg.includeAgentInstructions
            it[Keys.CTX_MOOD] = cfg.includeMoodInstructions
            it[Keys.CTX_HISTORY_LIMIT] = cfg.historyLimit.coerceIn(2, 200)
            it[Keys.CTX_HISTORY_V25_SET] = true
            it[Keys.GGUF_CTX_LEN] = cfg.ggufContextLength.coerceIn(256, 32768)
            it[Keys.GGUF_MAX_TOKENS] = cfg.ggufMaxTokens.coerceIn(64, 16384)
            it[Keys.GGUF_TEMP] = cfg.ggufTemperature.coerceIn(0f, 2f)
            it[Keys.GGUF_TOP_P] = cfg.ggufTopP.coerceIn(0.1f, 1f)
            it[Keys.GGUF_TOP_K] = cfg.ggufTopK.coerceIn(1, 128)
            it[Keys.GGUF_REPEAT_PENALTY] = cfg.ggufRepeatPenalty.coerceIn(1.0f, 1.5f)
            it[Keys.GGUF_THREADS] = cfg.ggufThreads.coerceIn(1, 16)
            it[Keys.GGUF_USE_MMAP] = cfg.ggufUseMmap
            it[Keys.GGUF_FLASH_ATTN] = cfg.ggufFlashAttention
            it[Keys.GGUF_GPU_LAYERS] = cfg.ggufGpuLayers.coerceIn(0, 99)
        }
    }
    suspend fun updateShizukuSettings(autoGuard: Boolean, thresholdMb: Int, autoApproveSafe: Boolean) {
        dataStore.edit {
            it[Keys.SHIZUKU_AUTO_GUARD] = autoGuard
            it[Keys.RAM_GUARD_THRESHOLD_MB] = thresholdMb.coerceIn(512, 16384)
            it[Keys.AGENT_AUTO_APPROVE_SAFE] = autoApproveSafe
        }
    }
    suspend fun updateAgentMode(enabled: Boolean) { dataStore.edit { it[Keys.AGENT_MODE] = enabled } }
    suspend fun updateAgentAutoContinue(enabled: Boolean) {
        dataStore.edit {
            it[Keys.AGENT_AUTO_CONTINUE] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateWebSearchAuto(enabled: Boolean) { dataStore.edit { it[Keys.WEB_SEARCH_AUTO] = enabled } }
    suspend fun updateNotificationsEnabled(enabled: Boolean) {
        dataStore.edit {
            it[Keys.NOTIFICATIONS_ENABLED] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateTypingSpeed(speed: String) {
        dataStore.edit {
            it[Keys.TYPING_SPEED] = speed
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateAudioSettings(
        sounds: Boolean,
        animalese: Boolean,
        haptics: Boolean,
        volume: Float,
        typingStyle: String? = null,
        typingPitch: Float? = null,
        typingCadence: String? = null,
    ) {
        dataStore.edit {
            it[Keys.SOUNDS_ENABLED] = sounds
            it[Keys.ANIMALESE_ENABLED] = animalese
            it[Keys.HAPTICS_ENABLED] = haptics
            it[Keys.SFX_VOLUME] = volume.coerceIn(0f, 1f)
            if (typingStyle != null) it[Keys.TYPING_SOUND_STYLE] = typingStyle
            if (typingPitch != null) it[Keys.TYPING_SOUND_PITCH] = typingPitch.coerceIn(0.25f, 2.50f)
            if (typingCadence != null) it[Keys.TYPING_SOUND_CADENCE] = typingCadence
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateVaultPinHash(hash: String) {
        dataStore.edit { it[Keys.VAULT_PIN_HASH] = hash }
    }
    suspend fun updateWakeWordSettings(
        enabled: Boolean,
        customPath: String? = null,
        sensitivity: Float? = null,
        screenOnOnly: Boolean? = null,
        shizukuHideDot: Boolean? = null,
    ) {
        dataStore.edit {
            it[Keys.WAKE_WORD_ENABLED] = enabled
            if (customPath != null) it[Keys.WAKE_WORD_CUSTOM_PATH] = customPath
            if (sensitivity != null) it[Keys.WAKE_WORD_SENSITIVITY] = sensitivity.coerceIn(0.05f, 0.90f)
            if (screenOnOnly != null) it[Keys.WAKE_WORD_SCREEN_ON_ONLY] = screenOnOnly
            if (shizukuHideDot != null) it[Keys.WAKE_WORD_SHIZUKU_HIDE_DOT] = shizukuHideDot
        }
    }
    suspend fun updateSettingsAdvancedMode(advanced: Boolean) {
        dataStore.edit { it[Keys.SETTINGS_ADVANCED_MODE] = advanced }
    }
    suspend fun updateShowAvatarAnimName(enabled: Boolean) {
        dataStore.edit { it[Keys.SHOW_AVATAR_ANIM_NAME] = enabled }
    }
    fun decodeSettingsVisitCounts(raw: String): Map<String, Int> =
        runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrDefault(emptyMap())

    suspend fun recordSettingsCategoryVisit(categoryKey: String) {
        dataStore.edit { prefs ->
            val current = decodeSettingsVisitCounts(prefs[Keys.SETTINGS_VISIT_COUNTS_JSON] ?: "{}").toMutableMap()
            current[categoryKey] = (current[categoryKey] ?: 0) + 1
            prefs[Keys.SETTINGS_VISIT_COUNTS_JSON] = runCatching { json.encodeToString(current) }.getOrDefault("{}")
        }
    }
    suspend fun updateFloatingIdlePeekEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.FLOATING_IDLE_PEEK_ENABLED] = enabled }
    }
    suspend fun updateImageGenEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.IMAGE_GEN_ENABLED] = enabled }
    }
    suspend fun updateVoiceSettings(
        voice: String,
        pitch: Float,
        rate: Float,
        autoRead: Boolean,
        handsFree: Boolean,
        ttsEngine: String? = null,
    ) {
        dataStore.edit {
            if (ttsEngine != null) it[Keys.TTS_ENGINE] = ttsEngine
            it[Keys.TTS_VOICE] = voice
            it[Keys.TTS_PITCH] = pitch.coerceIn(0.25f, 2.50f)
            it[Keys.TTS_RATE] = rate.coerceIn(0.50f, 2.20f)
            it[Keys.AUTO_READ] = autoRead
            it[Keys.LIVE_HANDS_FREE] = handsFree
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateLiveVisualSettings(smoke: Boolean, wave: Boolean) {
        dataStore.edit {
            it[Keys.LIVE_AURORA_SMOKE] = smoke
            it[Keys.LIVE_BACKGROUND_WAVE] = wave
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }

    suspend fun updateLiveVoiceSettings(
        engine: String,
        voice: String,
        pitch: Float,
        rate: Float,
    ) {
        dataStore.edit {
            it[Keys.LIVE_TTS_ENGINE] = engine
            it[Keys.LIVE_TTS_VOICE] = voice
            it[Keys.LIVE_TTS_PITCH] = pitch.coerceIn(0.25f, 2.50f)
            it[Keys.LIVE_TTS_RATE] = rate.coerceIn(0.50f, 2.20f)
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateStartupSound(soundId: String, customPath: String? = null) {
        dataStore.edit {
            it[Keys.STARTUP_SOUND_ID] = soundId
            if (customPath != null) it[Keys.STARTUP_SOUND_CUSTOM_PATH] = customPath
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateDeletedStartupSounds(deletedIds: Set<String>) {
        dataStore.edit {
            it[Keys.DELETED_STARTUP_SOUND_IDS] = deletedIds
        }
    }
    suspend fun updateStartupSoundShuffle(enabled: Boolean, excludedIds: Set<String>? = null) {
        dataStore.edit {
            it[Keys.STARTUP_SOUND_SHUFFLE] = enabled
            if (excludedIds != null) it[Keys.STARTUP_SOUND_EXCLUDED_IDS] = excludedIds
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateVoiceAiFilter(enabled: Boolean) {
        dataStore.edit {
            it[Keys.VOICE_AI_FILTER] = enabled
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateSttSettings(engine: String, apiKey: String? = null, model: String? = null) {
        dataStore.edit {
            it[Keys.STT_ENGINE] = engine
            if (apiKey != null) it[Keys.STT_API_KEY] = apiKey.trim()
            if (model != null) it[Keys.STT_MODEL] = model.trim()
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateArenaDefaults(
        providerA: String,
        modelA: String,
        personaA: String,
        providerB: String,
        modelB: String,
        personaB: String,
    ) {
        dataStore.edit {
            it[Keys.ARENA_PROVIDER_A] = providerA
            it[Keys.ARENA_MODEL_A] = modelA
            it[Keys.ARENA_PERSONA_A] = personaA
            it[Keys.ARENA_PROVIDER_B] = providerB
            it[Keys.ARENA_MODEL_B] = modelB
            it[Keys.ARENA_PERSONA_B] = personaB
        }
    }
    suspend fun markFloatingTipsShown() {
        dataStore.edit { it[Keys.FLOATING_TIPS_SHOWN] = true }
    }
    suspend fun updateImagineConfig(provider: String, model: String, apiKey: String, customUrl: String) {
        dataStore.edit {
            it[Keys.IMAGINE_PROVIDER] = provider
            it[Keys.IMAGINE_MODEL] = model
            it[Keys.IMAGINE_API_KEY] = apiKey
            it[Keys.IMAGINE_CUSTOM_URL] = customUrl
        }
    }
    suspend fun updateImagineAskEngineInChat(askInChat: Boolean) {
        dataStore.edit {
            it[Keys.IMAGINE_ASK_ENGINE_IN_CHAT] = askInChat
            it[Keys.PREFS_UPDATED_AT_MS] = System.currentTimeMillis()
        }
    }
    suspend fun updateKaggleConfig(username: String, key: String, slug: String, modelId: String) {
        dataStore.edit {
            it[Keys.KAGGLE_USERNAME] = username.trim()
            it[Keys.KAGGLE_KEY] = key.trim()
            it[Keys.KAGGLE_SLUG] = slug.trim().ifBlank { "cellium-imagine" }
            it[Keys.KAGGLE_MODEL] = modelId.trim().ifBlank { "lykon/dreamshaper-xl-v2-turbo" }
        }
    }
    suspend fun updateKaggleFullSettings(
        preset: String? = null,
        modelMode: String? = null,
        hfModel: String? = null,
        civitaiUrl: String? = null,
        loraUrl: String? = null,
        loraStrength: Float? = null,
        steps: Int? = null,
        size: String? = null,
        guidance: Float? = null,
        negativePrompt: String? = null,
        autoClean: Boolean? = null,
        enhancerModel: String? = null,
        prompt: String? = null,
        stickyPrompt: String? = null,
        batch: Int? = null,
        seed: Long? = null,
        dialogMode: String? = null,
        cacheMapJson: String? = null,
    ) {
        dataStore.edit {
            if (preset != null) it[Keys.KAGGLE_PRESET] = preset
            if (modelMode != null) it[Keys.KAGGLE_MODEL_MODE] = modelMode
            if (hfModel != null) it[Keys.KAGGLE_HF_MODEL] = hfModel.trim()
            if (civitaiUrl != null) it[Keys.KAGGLE_CIVITAI_URL] = civitaiUrl.trim()
            if (loraUrl != null) it[Keys.KAGGLE_LORA_URL] = loraUrl.trim()
            if (loraStrength != null) it[Keys.KAGGLE_LORA_STRENGTH] = loraStrength.coerceIn(0.1f, 2.0f)
            if (steps != null) it[Keys.KAGGLE_STEPS] = steps.coerceIn(1, 100)
            if (size != null) it[Keys.KAGGLE_SIZE] = size
            if (guidance != null) it[Keys.KAGGLE_GUIDANCE] = guidance.coerceIn(0f, 20f)
            if (negativePrompt != null) it[Keys.KAGGLE_NEGATIVE_PROMPT] = negativePrompt
            if (autoClean != null) it[Keys.KAGGLE_AUTO_CLEAN] = autoClean
            if (enhancerModel != null) it[Keys.KAGGLE_ENHANCER_MODEL] = enhancerModel
            if (prompt != null) it[Keys.KAGGLE_PROMPT] = prompt
            if (stickyPrompt != null) it[Keys.KAGGLE_STICKY_PROMPT] = stickyPrompt
            if (batch != null) it[Keys.KAGGLE_BATCH] = batch.coerceIn(1, 20)
            if (seed != null) it[Keys.KAGGLE_SEED] = seed
            if (dialogMode != null) it[Keys.KAGGLE_DIALOG_MODE] = dialogMode
            if (cacheMapJson != null) it[Keys.KAGGLE_CACHE_MAP_JSON] = cacheMapJson
        }
    }
    suspend fun updateLocalModel(path: String, name: String, maxTokens: Int, useGpu: Boolean) {
        dataStore.edit {
            it[Keys.LOCAL_MODEL_PATH] = path
            it[Keys.LOCAL_MODEL_NAME] = name
            it[Keys.LOCAL_MAX_TOKENS] = maxTokens.coerceIn(256, 16384)
            it[Keys.LOCAL_USE_GPU] = useGpu
        }
    }

    suspend fun applyCloudSnapshot(
        activeProviderId: String?,
        defaultPersonaId: String?,
        themePresetId: String?,
        customPrimaryHex: String?,
        avatarGender: String?,
        imagineProvider: String?,
        imagineModel: String?,
        imagineApiKey: String?,
        imagineCustomUrl: String?,
        imagineAskEngineInChat: Boolean? = null,
        kaggleUsername: String?,
        kaggleKey: String?,
        kaggleKernelSlug: String?,
        kaggleModelId: String?,
        soundsEnabled: Boolean?,
        animaleseEnabled: Boolean?,
        hapticsEnabled: Boolean?,
        notificationsEnabled: Boolean?,
        starredModelsJson: String? = null,
        hiddenProviderIds: Set<String>? = null,
        moodMethod: String? = null,
        typingSoundStyle: String? = null,
        typingSoundPitch: Float? = null,
        typingSoundCadence: String? = null,
        typingSpeed: String? = null,
        ttsEngine: String? = null,
        ttsVoiceName: String? = null,
        sttEngine: String? = null,
        sttApiKey: String? = null,
        sttModel: String? = null,
        arenaProviderA: String? = null,
        arenaModelA: String? = null,
        arenaPersonaA: String? = null,
        arenaProviderB: String? = null,
        arenaModelB: String? = null,
        arenaPersonaB: String? = null,
        maxAutoRetries: Int? = null,
        codeWordWrap: Boolean? = null,
        mainThemeMode: String? = null,
        normalThemeTone: String? = null,
        assistantAutoAttachScreenshot: Boolean? = null,
        cloudStorageTier: String? = null,
        excludedSyncSessionIds: Set<String>? = null,
        remoteUpdatedAtMs: Long? = null,
    ) {
        if (!activeProviderId.isNullOrBlank()) {
            bootCache.edit().putString("active_provider_id", activeProviderId).apply()
        }
        if (!themePresetId.isNullOrBlank()) {
            bootCache.edit().putString("theme_preset", themePresetId).apply()
        }
        if (!mainThemeMode.isNullOrBlank()) {
            bootCache.edit().putString("main_theme_mode", mainThemeMode).apply()
        }
        if (!normalThemeTone.isNullOrBlank()) {
            bootCache.edit().putString("normal_theme_tone", normalThemeTone).apply()
        }
        dataStore.edit { p ->
            if (!activeProviderId.isNullOrBlank()) p[Keys.ACTIVE_PROVIDER_ID] = activeProviderId
            if (!defaultPersonaId.isNullOrBlank()) p[Keys.DEFAULT_PERSONA] = defaultPersonaId
            if (!themePresetId.isNullOrBlank()) p[Keys.THEME_PRESET] = themePresetId
            if (!mainThemeMode.isNullOrBlank()) p[Keys.MAIN_THEME_MODE] = mainThemeMode
            if (!normalThemeTone.isNullOrBlank()) p[Keys.NORMAL_THEME_TONE] = normalThemeTone
            if (!customPrimaryHex.isNullOrBlank()) p[Keys.CUSTOM_PRIMARY_HEX] = customPrimaryHex
            if (!avatarGender.isNullOrBlank()) p[Keys.AVATAR_GENDER] = avatarGender
            if (!imagineProvider.isNullOrBlank()) p[Keys.IMAGINE_PROVIDER] = imagineProvider
            if (!imagineModel.isNullOrBlank()) p[Keys.IMAGINE_MODEL] = imagineModel
            if (!imagineApiKey.isNullOrBlank()) p[Keys.IMAGINE_API_KEY] = imagineApiKey
            if (!imagineCustomUrl.isNullOrBlank()) p[Keys.IMAGINE_CUSTOM_URL] = imagineCustomUrl
            if (imagineAskEngineInChat != null) p[Keys.IMAGINE_ASK_ENGINE_IN_CHAT] = imagineAskEngineInChat
            if (!kaggleUsername.isNullOrBlank()) p[Keys.KAGGLE_USERNAME] = kaggleUsername
            if (!kaggleKey.isNullOrBlank()) p[Keys.KAGGLE_KEY] = kaggleKey
            if (!kaggleKernelSlug.isNullOrBlank()) p[Keys.KAGGLE_SLUG] = kaggleKernelSlug
            if (!kaggleModelId.isNullOrBlank()) p[Keys.KAGGLE_MODEL] = kaggleModelId
            if (soundsEnabled != null) p[Keys.SOUNDS_ENABLED] = soundsEnabled
            if (animaleseEnabled != null) p[Keys.ANIMALESE_ENABLED] = animaleseEnabled
            if (hapticsEnabled != null) p[Keys.HAPTICS_ENABLED] = hapticsEnabled
            if (notificationsEnabled != null) p[Keys.NOTIFICATIONS_ENABLED] = notificationsEnabled
            if (!starredModelsJson.isNullOrBlank()) p[Keys.STARRED_MODELS_JSON] = starredModelsJson
            if (hiddenProviderIds != null) p[Keys.HIDDEN_PROVIDER_IDS] = hiddenProviderIds
            if (!moodMethod.isNullOrBlank()) p[Keys.MOOD_METHOD] = moodMethod
            if (!typingSoundStyle.isNullOrBlank()) p[Keys.TYPING_SOUND_STYLE] = typingSoundStyle
            if (typingSoundPitch != null) p[Keys.TYPING_SOUND_PITCH] = typingSoundPitch.coerceIn(0.25f, 2.50f)
            if (!typingSoundCadence.isNullOrBlank()) p[Keys.TYPING_SOUND_CADENCE] = typingSoundCadence
            if (!typingSpeed.isNullOrBlank()) p[Keys.TYPING_SPEED] = typingSpeed
            if (!ttsEngine.isNullOrBlank()) p[Keys.TTS_ENGINE] = ttsEngine
            if (!ttsVoiceName.isNullOrBlank()) p[Keys.TTS_VOICE] = ttsVoiceName
            if (!sttEngine.isNullOrBlank()) p[Keys.STT_ENGINE] = sttEngine
            if (!sttApiKey.isNullOrBlank()) p[Keys.STT_API_KEY] = sttApiKey
            if (!sttModel.isNullOrBlank()) p[Keys.STT_MODEL] = sttModel
            if (!arenaProviderA.isNullOrBlank()) p[Keys.ARENA_PROVIDER_A] = arenaProviderA
            if (!arenaModelA.isNullOrBlank()) p[Keys.ARENA_MODEL_A] = arenaModelA
            if (!arenaPersonaA.isNullOrBlank()) p[Keys.ARENA_PERSONA_A] = arenaPersonaA
            if (!arenaProviderB.isNullOrBlank()) p[Keys.ARENA_PROVIDER_B] = arenaProviderB
            if (!arenaModelB.isNullOrBlank()) p[Keys.ARENA_MODEL_B] = arenaModelB
            if (!arenaPersonaB.isNullOrBlank()) p[Keys.ARENA_PERSONA_B] = arenaPersonaB
            if (maxAutoRetries != null) p[Keys.MAX_AUTO_RETRIES] = if (maxAutoRetries < 0) -1 else maxAutoRetries.coerceIn(0, 999)
            if (codeWordWrap != null) p[Keys.CODE_WORD_WRAP] = codeWordWrap
            if (assistantAutoAttachScreenshot != null) p[Keys.ASSISTANT_AUTO_SCREENSHOT] = assistantAutoAttachScreenshot
            if (!cloudStorageTier.isNullOrBlank()) p[Keys.CLOUD_STORAGE_TIER] = cloudStorageTier
            if (excludedSyncSessionIds != null) p[Keys.EXCLUDED_SYNC_SESSION_IDS] = excludedSyncSessionIds
            if (remoteUpdatedAtMs != null && remoteUpdatedAtMs > 0L) p[Keys.PREFS_UPDATED_AT_MS] = remoteUpdatedAtMs
        }
    }
}
