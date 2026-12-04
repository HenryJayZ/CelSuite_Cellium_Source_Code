export type PointTuple = [number, number, string, boolean];

export interface MoodData {
  points: PointTuple[];
  blink_enabled?: boolean;
  fade_opacity?: number;
}

export type FaceMoodsMap = Record<string, MoodData>;

export interface Message {
  id: string;
  role: 'user' | 'assistant' | 'system';
  content: string;
  timestamp: number;
  mood?: string;
  image?: string;
}

export interface Persona {
  id: string;
  name: string;
  avatarSeed: string;
  systemPrompt: string;
  defaultMood: string;
  accentColor: string;
  description: string;
}

export type ScreenType = 'chat' | 'arena' | 'models' | 'settings' | 'voice_setup';

export interface ModelInfo {
  id: string;
  name: string;
  size: string;
  type: 'gguf' | 'api';
  loaded: boolean;
  contextWindow: number;
  mmapEnabled: boolean;
}

export interface AntiCrashShieldState {
  layer1MmapNativeHeap: boolean;
  layer2ForegroundServiceLock: boolean;
  layer3ShizukuImmortalMode: boolean;
  shizukuAvailable: boolean;
  memoryUsedMb: number;
  memoryTotalMb: number;
}

export interface VoiceEngineConfig {
  activeEngine: 'android_native' | 'whisper_offline';
  whisperModelInstalled: boolean;
  micMuted: boolean;
  speechSensitivity: number;
}

export interface AppSettings {
  moodDetectionMode: 'tag_injection' | 'dual_ai_classifier';
  accentTheme: 'purple_neon' | 'cyan_cyber' | 'emerald_matrix';
  hapticFeedback: boolean;
  virtualizationThreshold: number;
}
