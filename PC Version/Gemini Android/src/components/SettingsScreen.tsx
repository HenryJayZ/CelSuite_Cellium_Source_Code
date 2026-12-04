import React, { useState } from 'react';
import {
  User,
  Key,
  Volume2,
  Palette,
  Sparkles,
  Check,
  Upload,
  Shield,
  Save,
  RotateCcw
} from 'lucide-react';
import { OFFICIAL_7_PERSONAS } from './PersonaModal';
import { Persona } from '../types';

interface SettingsScreenProps {
  userName: string;
  onUpdateUserName: (name: string) => void;
  userAvatar: string | null;
  onUpdateUserAvatar: (avatar: string | null) => void;
  activePersona: Persona;
  onSelectPersona: (p: Persona) => void;
  onOpenSetupWizard: () => void;
}

export const SettingsScreen: React.FC<SettingsScreenProps> = ({
  userName,
  onUpdateUserName,
  userAvatar,
  onUpdateUserAvatar,
  activePersona,
  onSelectPersona,
  onOpenSetupWizard
}) => {
  const [activeTab, setActiveTab] = useState<'profile' | 'keys' | 'audio' | 'appearance'>('profile');

  // Staged profile state
  const [tempName, setTempName] = useState(userName);
  const [tempPersona, setTempPersona] = useState(activePersona);
  const [memoryRules, setMemoryRules] = useState(() => {
    return localStorage.getItem('cellium_memory_rules') || 'Always use Kaomojis which are Japanese Emoticons made of Keyboard Symbols';
  });

  // Staged API keys
  const [geminiKey, setGeminiKey] = useState(() => {
    return localStorage.getItem('cellium_gemini_key') || 'REDACTED_GEMINI_KEY';
  });
  const [groqKey, setGroqKey] = useState(() => {
    return localStorage.getItem('cellium_groq_key') || '';
  });
  const [openRouterKey, setOpenRouterKey] = useState(() => {
    return localStorage.getItem('cellium_openrouter_key') || '';
  });

  // Audio settings
  const [chirpsEnabled, setChirpsEnabled] = useState(() => {
    return localStorage.getItem('cellium_chirps') !== 'false';
  });
  const [soundVolume, setSoundVolume] = useState(() => {
    return Number(localStorage.getItem('cellium_volume') || '80');
  });

  // Appearance
  const [wallpaperTint, setWallpaperTint] = useState(() => {
    return Number(localStorage.getItem('cellium_tint') || '35');
  });

  const [savedBanner, setSavedBanner] = useState(false);
  const [testResult, setTestResult] = useState<string | null>(null);

  const handleAvatarFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) {
      const reader = new FileReader();
      reader.onload = () => {
        const result = reader.result as string;
        onUpdateUserAvatar(result);
        localStorage.setItem('cellium_user_avatar', result);
      };
      reader.readAsDataURL(file);
    }
  };

  const handleSaveAll = () => {
    const finalName = tempName.trim() || 'Henry';
    onUpdateUserName(finalName);
    localStorage.setItem('cellium_user_name', finalName);

    onSelectPersona(tempPersona);
    localStorage.setItem('cellium_persona_id', tempPersona.id);

    localStorage.setItem('cellium_gemini_key', geminiKey);
    localStorage.setItem('cellium_groq_key', groqKey);
    localStorage.setItem('cellium_openrouter_key', openRouterKey);
    localStorage.setItem('cellium_memory_rules', memoryRules);
    localStorage.setItem('cellium_chirps', String(chirpsEnabled));
    localStorage.setItem('cellium_volume', String(soundVolume));
    localStorage.setItem('cellium_tint', String(wallpaperTint));

    setSavedBanner(true);
    setTimeout(() => setSavedBanner(false), 2500);
  };

  const handleTestGeminiKey = async () => {
    setTestResult('Testing key...');
    try {
      const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models?key=${geminiKey}`);
      if (res.ok) {
        setTestResult('✓ Key Valid! Connected to Google Gemini successfully.');
      } else {
        const err = await res.text();
        setTestResult(`✕ Key Error (${res.status}): Invalid API Key`);
      }
    } catch (e) {
      setTestResult('✕ Network request failed. Check internet connectivity.');
    }
  };

  return (
    <div
      style={{
        flex: 1,
        display: 'flex',
        flexDirection: 'column',
        height: '100%',
        overflowY: 'auto',
        padding: '12px 14px',
        gap: '12px',
        position: 'relative'
      }}
    >
      {/* Settings Navigation Tabs */}
      <div
        style={{
          display: 'flex',
          background: 'rgba(14, 10, 24, 0.85)',
          padding: '4px',
          borderRadius: '16px',
          border: '1px solid rgba(147, 51, 234, 0.35)',
          gap: '4px'
        }}
      >
        <button
          onClick={() => setActiveTab('profile')}
          style={{
            flex: 1,
            padding: '8px 4px',
            borderRadius: '12px',
            background: activeTab === 'profile' ? 'rgba(168, 85, 247, 0.3)' : 'transparent',
            border: activeTab === 'profile' ? '1px solid #C084FC' : 'none',
            color: activeTab === 'profile' ? '#FFFFFF' : '#C9B8E8',
            fontSize: '11px',
            fontWeight: 700,
            cursor: 'pointer',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            gap: '4px'
          }}
        >
          <User size={13} /> Profile
        </button>

        <button
          onClick={() => setActiveTab('keys')}
          style={{
            flex: 1,
            padding: '8px 4px',
            borderRadius: '12px',
            background: activeTab === 'keys' ? 'rgba(168, 85, 247, 0.3)' : 'transparent',
            border: activeTab === 'keys' ? '1px solid #C084FC' : 'none',
            color: activeTab === 'keys' ? '#FFFFFF' : '#C9B8E8',
            fontSize: '11px',
            fontWeight: 700,
            cursor: 'pointer',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            gap: '4px'
          }}
        >
          <Key size={13} /> API Keys
        </button>

        <button
          onClick={() => setActiveTab('audio')}
          style={{
            flex: 1,
            padding: '8px 4px',
            borderRadius: '12px',
            background: activeTab === 'audio' ? 'rgba(168, 85, 247, 0.3)' : 'transparent',
            border: activeTab === 'audio' ? '1px solid #C084FC' : 'none',
            color: activeTab === 'audio' ? '#FFFFFF' : '#C9B8E8',
            fontSize: '11px',
            fontWeight: 700,
            cursor: 'pointer',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            gap: '4px'
          }}
        >
          <Volume2 size={13} /> Audio
        </button>

        <button
          onClick={() => setActiveTab('appearance')}
          style={{
            flex: 1,
            padding: '8px 4px',
            borderRadius: '12px',
            background: activeTab === 'appearance' ? 'rgba(168, 85, 247, 0.3)' : 'transparent',
            border: activeTab === 'appearance' ? '1px solid #C084FC' : 'none',
            color: activeTab === 'appearance' ? '#FFFFFF' : '#C9B8E8',
            fontSize: '11px',
            fontWeight: 700,
            cursor: 'pointer',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            gap: '4px'
          }}
        >
          <Palette size={13} /> Styling
        </button>
      </div>

      {/* Save Success Banner */}
      {savedBanner && (
        <div
          style={{
            padding: '10px 14px',
            borderRadius: '12px',
            background: 'rgba(34, 197, 94, 0.25)',
            border: '1px solid #22c55e',
            color: '#86efac',
            fontSize: '12px',
            fontWeight: 700,
            display: 'flex',
            alignItems: 'center',
            gap: '6px'
          }}
        >
          <Check size={16} /> Settings saved and synced to Cellium storage!
        </div>
      )}

      {/* ── TAB 1: PROFILE & PERSONA ── */}
      {activeTab === 'profile' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
          {/* Display Name Card */}
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '8px'
            }}
          >
            <label style={{ fontSize: '13px', fontWeight: 800, color: '#FFFFFF' }}>
              👤 Your Display Name
            </label>
            <p style={{ fontSize: '11px', color: '#DDD6FE' }}>
              Cel uses this name to address you across chats and notifications. Friends can type their own name here!
            </p>
            <input
              type="text"
              value={tempName}
              onChange={(e) => setTempName(e.target.value)}
              placeholder="e.g. Alex, Sarah, Henry"
              style={{
                width: '100%',
                padding: '10px 12px',
                borderRadius: '10px',
                background: 'rgba(0, 0, 0, 0.4)',
                border: '1.5px solid #C084FC',
                color: '#FFFFFF',
                fontSize: '14px',
                fontWeight: 600,
                outline: 'none'
              }}
            />
          </div>

          {/* Profile Picture Card */}
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '10px'
            }}
          >
            <label style={{ fontSize: '13px', fontWeight: 800, color: '#FFFFFF' }}>
              📸 Your Profile Picture
            </label>
            <div style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
              {userAvatar ? (
                <img
                  src={userAvatar}
                  alt="Avatar"
                  style={{
                    width: '52px',
                    height: '52px',
                    borderRadius: '50%',
                    border: '2px solid #C084FC',
                    objectFit: 'cover'
                  }}
                />
              ) : (
                <div
                  style={{
                    width: '52px',
                    height: '52px',
                    borderRadius: '50%',
                    background: 'rgba(147, 51, 234, 0.25)',
                    border: '1.5px dashed #C084FC',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    color: '#C084FC'
                  }}
                >
                  <User size={24} />
                </div>
              )}

              <div style={{ display: 'flex', gap: '8px' }}>
                <label
                  style={{
                    padding: '8px 14px',
                    borderRadius: '10px',
                    background: 'linear-gradient(135deg, #a855f7, #7e22ce)',
                    color: '#FFFFFF',
                    fontSize: '11.5px',
                    fontWeight: 700,
                    cursor: 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '4px'
                  }}
                >
                  <Upload size={13} /> Change Photo
                  <input
                    type="file"
                    accept="image/*"
                    onChange={handleAvatarFile}
                    style={{ display: 'none' }}
                  />
                </label>

                {userAvatar && (
                  <button
                    onClick={() => {
                      onUpdateUserAvatar(null);
                      localStorage.removeItem('cellium_user_avatar');
                    }}
                    style={{
                      padding: '8px 12px',
                      borderRadius: '10px',
                      background: 'rgba(239, 68, 68, 0.2)',
                      border: '1px solid rgba(239, 68, 68, 0.4)',
                      color: '#FCA5A5',
                      fontSize: '11.5px',
                      fontWeight: 600,
                      cursor: 'pointer'
                    }}
                  >
                    Reset
                  </button>
                )}
              </div>
            </div>
          </div>

          {/* Active Companion Persona */}
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '10px'
            }}
          >
            <label style={{ fontSize: '13px', fontWeight: 800, color: '#FFFFFF' }}>
              🎭 Companion Persona
            </label>
            <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
              {OFFICIAL_7_PERSONAS.map((p) => {
                const isSelected = p.id === tempPersona.id;
                return (
                  <div
                    key={p.id}
                    onClick={() => setTempPersona(p)}
                    style={{
                      padding: '10px 12px',
                      borderRadius: '12px',
                      background: isSelected ? 'rgba(168, 85, 247, 0.25)' : 'rgba(255, 255, 255, 0.03)',
                      border: isSelected ? `1.5px solid ${p.accentColor}` : '1px solid rgba(255, 255, 255, 0.06)',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      cursor: 'pointer'
                    }}
                  >
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                      <span
                        style={{
                          width: '10px',
                          height: '10px',
                          borderRadius: '50%',
                          background: p.accentColor,
                          boxShadow: `0 0 8px ${p.accentColor}`
                        }}
                      />
                      <div>
                        <div style={{ fontSize: '12.5px', fontWeight: 700, color: '#FFFFFF' }}>{p.name}</div>
                        <div style={{ fontSize: '10px', color: '#C9B8E8' }}>{p.description}</div>
                      </div>
                    </div>
                    {isSelected && <Check size={16} color={p.accentColor} />}
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      )}

      {/* ── TAB 2: API KEYS & NETWORK ── */}
      {activeTab === 'keys' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
          {/* Gemini Key */}
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '8px'
            }}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <label style={{ fontSize: '13px', fontWeight: 800, color: '#FFFFFF' }}>
                ✨ Google Gemini API Key
              </label>
              <button
                onClick={handleTestGeminiKey}
                style={{
                  padding: '4px 10px',
                  borderRadius: '8px',
                  background: 'rgba(168, 85, 247, 0.3)',
                  border: '1px solid #C084FC',
                  color: '#FFFFFF',
                  fontSize: '10.5px',
                  fontWeight: 700,
                  cursor: 'pointer'
                }}
              >
                Test Key
              </button>
            </div>
            <p style={{ fontSize: '11px', color: '#DDD6FE' }}>
              Free tier supported with no credit card required at aistudio.google.com!
            </p>
            <input
              type="password"
              value={geminiKey}
              onChange={(e) => setGeminiKey(e.target.value)}
              placeholder="AIzaSy..."
              style={{
                width: '100%',
                padding: '10px 12px',
                borderRadius: '10px',
                background: 'rgba(0, 0, 0, 0.4)',
                border: '1.5px solid #C084FC',
                color: '#FFFFFF',
                fontSize: '13px',
                outline: 'none'
              }}
            />
            {testResult && (
              <div
                style={{
                  fontSize: '11px',
                  fontWeight: 600,
                  color: testResult.startsWith('✓') ? '#4ade80' : '#f87171',
                  marginTop: '4px'
                }}
              >
                {testResult}
              </div>
            )}
          </div>

          {/* Groq Key */}
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '8px'
            }}
          >
            <label style={{ fontSize: '13px', fontWeight: 800, color: '#FFFFFF' }}>
              🚀 Groq Cloud API Key
            </label>
            <p style={{ fontSize: '11px', color: '#DDD6FE' }}>
              Powerhouse ultra-fast inference for Llama 3.3 70B (500 tokens/sec).
            </p>
            <input
              type="password"
              value={groqKey}
              onChange={(e) => setGroqKey(e.target.value)}
              placeholder="gsk_..."
              style={{
                width: '100%',
                padding: '10px 12px',
                borderRadius: '10px',
                background: 'rgba(0, 0, 0, 0.4)',
                border: '1.5px solid rgba(147, 51, 234, 0.4)',
                color: '#FFFFFF',
                fontSize: '13px',
                outline: 'none'
              }}
            />
          </div>

          {/* OpenRouter Key */}
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '8px'
            }}
          >
            <label style={{ fontSize: '13px', fontWeight: 800, color: '#FFFFFF' }}>
              🌐 OpenRouter API Key (Optional)
            </label>
            <input
              type="password"
              value={openRouterKey}
              onChange={(e) => setOpenRouterKey(e.target.value)}
              placeholder="sk-or-v1-..."
              style={{
                width: '100%',
                padding: '10px 12px',
                borderRadius: '10px',
                background: 'rgba(0, 0, 0, 0.4)',
                border: '1.5px solid rgba(147, 51, 234, 0.4)',
                color: '#FFFFFF',
                fontSize: '13px',
                outline: 'none'
              }}
            />
          </div>
        </div>
      )}

      {/* ── TAB 3: AUDIO ── */}
      {activeTab === 'audio' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between'
            }}
          >
            <div>
              <div style={{ fontSize: '13px', fontWeight: 700, color: '#FFFFFF' }}>
                Cel Typing Chirps
              </div>
              <div style={{ fontSize: '11px', color: '#DDD6FE' }}>
                Animal Crossing / Melodii synthesizer audio as tokens stream in
              </div>
            </div>
            <input
              type="checkbox"
              checked={chirpsEnabled}
              onChange={(e) => setChirpsEnabled(e.target.checked)}
              style={{ width: '18px', height: '18px', accentColor: '#C084FC' }}
            />
          </div>

          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '8px'
            }}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '12.5px', fontWeight: 700, color: '#FFFFFF' }}>
              <span>Audio Volume</span>
              <span style={{ color: '#C084FC' }}>{soundVolume}%</span>
            </div>
            <input
              type="range"
              min="0"
              max="100"
              value={soundVolume}
              onChange={(e) => setSoundVolume(Number(e.target.value))}
              style={{ accentColor: '#C084FC', width: '100%' }}
            />
          </div>
        </div>
      )}

      {/* ── TAB 4: APPEARANCE & WIZARD ── */}
      {activeTab === 'appearance' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
          <div
            style={{
              padding: '14px',
              borderRadius: '18px',
              background: 'rgba(22, 16, 38, 0.85)',
              border: '1px solid rgba(147, 51, 234, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              gap: '8px'
            }}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '12.5px', fontWeight: 700, color: '#FFFFFF' }}>
              <span>Woven Wallpaper Tint</span>
              <span style={{ color: '#C084FC' }}>{wallpaperTint}%</span>
            </div>
            <input
              type="range"
              min="10"
              max="80"
              value={wallpaperTint}
              onChange={(e) => setWallpaperTint(Number(e.target.value))}
              style={{ accentColor: '#C084FC', width: '100%' }}
            />
          </div>

          {/* Setup Wizard Launcher */}
          <div
            style={{
              padding: '16px',
              borderRadius: '18px',
              background: 'linear-gradient(135deg, rgba(147, 51, 234, 0.25), rgba(236, 72, 153, 0.25))',
              border: '1.5px solid rgba(192, 132, 252, 0.5)',
              display: 'flex',
              flexDirection: 'column',
              gap: '8px'
            }}
          >
            <div style={{ fontSize: '13.5px', fontWeight: 800, color: '#FFFFFF' }}>
              🌀 Cellium 4-Step Setup Wizard
            </div>
            <p style={{ fontSize: '11px', color: '#DDD6FE' }}>
              Want to re-run the full first-time welcome & onboarding wizard? Tap below anytime!
            </p>
            <button
              onClick={onOpenSetupWizard}
              style={{
                marginTop: '6px',
                padding: '10px 16px',
                borderRadius: '12px',
                background: 'linear-gradient(135deg, #a855f7, #ec4899)',
                border: 'none',
                color: '#FFFFFF',
                fontSize: '12.5px',
                fontWeight: 700,
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                gap: '6px',
                boxShadow: '0 0 15px rgba(168, 85, 247, 0.4)'
              }}
            >
              <Sparkles size={16} /> Run Full Setup Wizard
            </button>
          </div>
        </div>
      )}

      {/* Save Button Floating Toolbar */}
      <div
        style={{
          marginTop: 'auto',
          paddingTop: '10px',
          display: 'flex',
          gap: '8px'
        }}
      >
        <button
          onClick={handleSaveAll}
          style={{
            flex: 1,
            padding: '12px',
            borderRadius: '14px',
            background: 'linear-gradient(135deg, #a855f7, #7e22ce)',
            border: '1px solid #FFFFFF',
            color: '#FFFFFF',
            fontSize: '13px',
            fontWeight: 800,
            cursor: 'pointer',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            gap: '6px',
            boxShadow: '0 0 15px rgba(168, 85, 247, 0.5)'
          }}
        >
          <Save size={16} /> Save All Settings
        </button>
      </div>
    </div>
  );
};
