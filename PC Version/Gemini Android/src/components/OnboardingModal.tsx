import React, { useState } from 'react';
import {
  ShieldCheck,
  Download,
  Key,
  User,
  Check,
  ChevronRight,
  ChevronLeft,
  X,
  Sparkles,
  Camera,
  Upload
} from 'lucide-react';
import { OFFICIAL_7_PERSONAS } from './PersonaModal';
import { Persona } from '../types';

interface OnboardingModalProps {
  isOpen: boolean;
  onClose: () => void;
  onComplete: (profile: {
    userName: string;
    userAvatar: string | null;
    geminiApiKey: string;
    groqApiKey: string;
    selectedPersona: Persona;
  }) => void;
  initialUserName?: string;
}

export const OnboardingModal: React.FC<OnboardingModalProps> = ({
  isOpen,
  onClose,
  onComplete,
  initialUserName = ''
}) => {
  const [step, setStep] = useState<number>(1);
  const [termsAccepted, setTermsAccepted] = useState<boolean>(false);

  // Profile data
  const [userName, setUserName] = useState<string>(
    initialUserName || localStorage.getItem('cellium_user_name') || ''
  );
  const [userAvatar, setUserAvatar] = useState<string | null>(
    localStorage.getItem('cellium_user_avatar') || null
  );
  const [geminiApiKey, setGeminiApiKey] = useState<string>(
    localStorage.getItem('cellium_gemini_key') || ''
  );
  const [groqApiKey, setGroqApiKey] = useState<string>(
    localStorage.getItem('cellium_groq_key') || ''
  );
  const [selectedPersona, setSelectedPersona] = useState<Persona>(OFFICIAL_7_PERSONAS[0]);

  if (!isOpen) return null;

  const handleAvatarFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) {
      const reader = new FileReader();
      reader.onload = () => {
        const result = reader.result as string;
        setUserAvatar(result);
      };
      reader.readAsDataURL(file);
    }
  };

  const handleFinish = () => {
    const finalName = userName.trim() || 'Cel Friend';
    localStorage.setItem('cellium_user_name', finalName);
    if (userAvatar) localStorage.setItem('cellium_user_avatar', userAvatar);
    if (geminiApiKey) localStorage.setItem('cellium_gemini_key', geminiApiKey);
    if (groqApiKey) localStorage.setItem('cellium_groq_key', groqApiKey);
    localStorage.setItem('cellium_persona_id', selectedPersona.id);
    localStorage.setItem('cellium_terms_accepted', 'true');
    localStorage.setItem('cellium_onboarding_completed', 'true');

    onComplete({
      userName: finalName,
      userAvatar,
      geminiApiKey,
      groqApiKey,
      selectedPersona
    });
    onClose();
  };

  return (
    <div
      style={{
        position: 'absolute',
        inset: 0,
        zIndex: 400,
        background: 'rgba(7, 4, 15, 0.96)',
        backdropFilter: 'blur(25px)',
        display: 'flex',
        flexDirection: 'column',
        overflow: 'hidden'
      }}
    >
      {/* Header with Step Dots */}
      <div
        style={{
          padding: '16px 20px',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          borderBottom: '1px solid rgba(147, 51, 234, 0.25)'
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          <span style={{ fontSize: '18px' }}>🌀</span>
          <span style={{ fontSize: '15px', fontWeight: 800, color: '#E879F9', letterSpacing: '1px' }}>
            CELLIUM SETUP
          </span>
        </div>

        {/* Step Indicator Dots */}
        <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          {[1, 2, 3, 4].map((s) => (
            <div
              key={s}
              style={{
                width: s === step ? '20px' : '8px',
                height: '8px',
                borderRadius: '4px',
                background: s <= step ? '#C084FC' : 'rgba(255, 255, 255, 0.15)',
                transition: 'all 0.25s ease'
              }}
            />
          ))}
        </div>
      </div>

      {/* Content Area */}
      <div
        style={{
          flex: 1,
          overflowY: 'auto',
          padding: '20px',
          display: 'flex',
          flexDirection: 'column'
        }}
      >
        {/* STEP 1: TERMS & PRIVACY */}
        {step === 1 && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
            <div>
              <h2 style={{ fontSize: '22px', fontWeight: 800, color: '#FFFFFF', marginBottom: '6px' }}>
                Welcome to Cellium ✨
              </h2>
              <p style={{ fontSize: '12.5px', color: '#DDD6FE', lineHeight: 1.45 }}>
                Your private, offline-first AI studio, voice companion, and autonomous agent workspace.
                Review the core privacy covenant below to unlock the studio.
              </p>
            </div>

            {/* Feature Cards */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
              <div
                style={{
                  padding: '10px 14px',
                  borderRadius: '12px',
                  background: 'rgba(147, 51, 234, 0.15)',
                  border: '1px solid rgba(192, 132, 252, 0.3)',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '10px'
                }}
              >
                <span style={{ fontSize: '20px' }}>🔒</span>
                <div>
                  <div style={{ fontSize: '12px', fontWeight: 700, color: '#F5D0FE' }}>
                    100% Local Privacy
                  </div>
                  <div style={{ fontSize: '11px', color: '#C4B5FD' }}>
                    Chats, voice profiles, and API keys stay on your device with zero telemetry.
                  </div>
                </div>
              </div>

              <div
                style={{
                  padding: '10px 14px',
                  borderRadius: '12px',
                  background: 'rgba(147, 51, 234, 0.15)',
                  border: '1px solid rgba(192, 132, 252, 0.3)',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '10px'
                }}
              >
                <span style={{ fontSize: '20px' }}>🛡️</span>
                <div>
                  <div style={{ fontSize: '12px', fontWeight: 700, color: '#F5D0FE' }}>
                    Guarded Agent Tools
                  </div>
                  <div style={{ fontSize: '11px', color: '#C4B5FD' }}>
                    Shell and file operations require your authorization on privileged actions.
                  </div>
                </div>
              </div>

              <div
                style={{
                  padding: '10px 14px',
                  borderRadius: '12px',
                  background: 'rgba(147, 51, 234, 0.15)',
                  border: '1px solid rgba(192, 132, 252, 0.3)',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '10px'
                }}
              >
                <span style={{ fontSize: '20px' }}>⚡</span>
                <div>
                  <div style={{ fontSize: '12px', fontWeight: 700, color: '#F5D0FE' }}>
                    Hybrid Cloud + Offline
                  </div>
                  <div style={{ fontSize: '11px', color: '#C4B5FD' }}>
                    Seamlessly switch between local GGUF brains and Google Gemini / Groq.
                  </div>
                </div>
              </div>
            </div>

            {/* Terms Box */}
            <div
              style={{
                padding: '12px',
                borderRadius: '12px',
                background: 'rgba(8, 5, 18, 0.92)',
                border: '1px solid rgba(147, 51, 234, 0.4)',
                maxHeight: '120px',
                overflowY: 'auto',
                fontSize: '11px',
                color: '#E9D5FF',
                lineHeight: 1.5
              }}
            >
              <b>1. Local Data Ownership:</b> All conversations and keys remain private on this device.<br/>
              <b>2. Responsible AI:</b> Cellium connects to AI models that follow respective acceptable use policies.<br/>
              <b>3. Disclaimer:</b> Cellium is provided as-is under LGPLv3 / MIT open source licensing.
            </div>

            {/* Checkbox */}
            <label
              style={{
                display: 'flex',
                alignItems: 'center',
                gap: '10px',
                fontSize: '12px',
                fontWeight: 600,
                color: '#F5D0FE',
                cursor: 'pointer'
              }}
            >
              <input
                type="checkbox"
                checked={termsAccepted}
                onChange={(e) => setTermsAccepted(e.target.checked)}
                style={{
                  width: '18px',
                  height: '18px',
                  accentColor: '#A855F7',
                  borderRadius: '4px'
                }}
              />
              <span>I agree to the Cellium Terms of Use & Privacy Covenant</span>
            </label>
          </div>
        )}

        {/* STEP 2: OFFLINE DOWNLOADS */}
        {step === 2 && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
            <div>
              <h2 style={{ fontSize: '20px', fontWeight: 800, color: '#FFFFFF', marginBottom: '6px' }}>
                Offline Voice & AI (Optional)
              </h2>
              <p style={{ fontSize: '12px', color: '#DDD6FE', lineHeight: 1.45 }}>
                Cellium can run 100% offline with zero internet using local GGUF models and Whisper STT.
                You can download these now or add them anytime from Settings.
              </p>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
              <div
                style={{
                  padding: '12px',
                  borderRadius: '14px',
                  background: 'rgba(22, 15, 42, 0.88)',
                  border: '1px solid rgba(168, 85, 247, 0.35)'
                }}
              >
                <div style={{ fontSize: '12.5px', fontWeight: 700, color: '#F5D0FE' }}>
                  🔊 Kokoro-82M Offline Voice (TTS)
                </div>
                <div style={{ fontSize: '11px', color: '#C4B5FD', marginTop: '2px' }}>
                  Ultra-fast local voice synthesis ('kokoro-v1.0.fp16.onnx' + 'voices-v1.0.bin').
                </div>
              </div>

              <div
                style={{
                  padding: '12px',
                  borderRadius: '14px',
                  background: 'rgba(22, 15, 42, 0.88)',
                  border: '1px solid rgba(168, 85, 247, 0.35)'
                }}
              >
                <div style={{ fontSize: '12.5px', fontWeight: 700, color: '#F5D0FE' }}>
                  🎙️ Whisper.cpp Speech Recognition (STT)
                </div>
                <div style={{ fontSize: '11px', color: '#C4B5FD', marginTop: '2px' }}>
                  Instant offline voice typing on device with ggml-base.en model.
                </div>
              </div>

              <div
                style={{
                  padding: '12px',
                  borderRadius: '14px',
                  background: 'rgba(22, 15, 42, 0.88)',
                  border: '1px solid rgba(168, 85, 247, 0.35)'
                }}
              >
                <div style={{ fontSize: '12.5px', fontWeight: 700, color: '#F5D0FE' }}>
                  🧠 Offline Local GGUF Chat Models
                </div>
                <div style={{ fontSize: '11px', color: '#C4B5FD', marginTop: '2px' }}>
                  Run SmolLM2, Qwen2.5, or Llama-3.2 completely offline via mmap streaming.
                </div>
              </div>
            </div>
          </div>
        )}

        {/* STEP 3: API KEYS */}
        {step === 3 && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
            <div>
              <h2 style={{ fontSize: '20px', fontWeight: 800, color: '#FFFFFF', marginBottom: '6px' }}>
                Connect Cloud AI Providers
              </h2>
              <p style={{ fontSize: '12px', color: '#DDD6FE', lineHeight: 1.45 }}>
                Paste an API key below for instant online intelligence. Google Gemini has a free tier
                with zero credit card required! You can also skip and configure later.
              </p>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <div>
                <label style={{ fontSize: '12px', fontWeight: 700, color: '#F5D0FE', display: 'block', marginBottom: '4px' }}>
                  ✨ Google Gemini API Key (Free tier at aistudio.google.com)
                </label>
                <input
                  type="password"
                  placeholder="AIzaSy..."
                  value={geminiApiKey}
                  onChange={(e) => setGeminiApiKey(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '10px 12px',
                    borderRadius: '10px',
                    background: 'rgba(10, 7, 22, 0.92)',
                    border: '1.4px solid rgba(168, 85, 247, 0.55)',
                    color: '#F8F4FF',
                    fontSize: '13px',
                    outline: 'none'
                  }}
                />
              </div>

              <div>
                <label style={{ fontSize: '12px', fontWeight: 700, color: '#F5D0FE', display: 'block', marginBottom: '4px' }}>
                  🚀 Groq API Key (Ultra-fast Llama 3.3)
                </label>
                <input
                  type="password"
                  placeholder="gsk_..."
                  value={groqApiKey}
                  onChange={(e) => setGroqApiKey(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '10px 12px',
                    borderRadius: '10px',
                    background: 'rgba(10, 7, 22, 0.92)',
                    border: '1.4px solid rgba(168, 85, 247, 0.55)',
                    color: '#F8F4FF',
                    fontSize: '13px',
                    outline: 'none'
                  }}
                />
              </div>
            </div>
          </div>
        )}

        {/* STEP 4: PERSONALIZE COMPANION & USER PROFILE */}
        {step === 4 && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
            <div>
              <h2 style={{ fontSize: '20px', fontWeight: 800, color: '#FFFFFF', marginBottom: '6px' }}>
                Personalize Your Experience 👤
              </h2>
              <p style={{ fontSize: '12px', color: '#DDD6FE', lineHeight: 1.45 }}>
                Tell Cel what name to call you and customize your profile!
              </p>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
              {/* Display Name Input */}
              <div>
                <label style={{ fontSize: '12.5px', fontWeight: 700, color: '#F5D0FE', display: 'block', marginBottom: '6px' }}>
                  👤 Your Display Name (What Cel calls you)
                </label>
                <input
                  type="text"
                  placeholder="Enter your name (e.g. Alex, Maya, Henry)"
                  value={userName}
                  onChange={(e) => setUserName(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '12px 14px',
                    borderRadius: '12px',
                    background: 'rgba(10, 7, 22, 0.92)',
                    border: '1.5px solid #C084FC',
                    color: '#FFFFFF',
                    fontSize: '14px',
                    fontWeight: 600,
                    outline: 'none'
                  }}
                />
              </div>

              {/* Profile Picture Upload */}
              <div>
                <label style={{ fontSize: '12.5px', fontWeight: 700, color: '#F5D0FE', display: 'block', marginBottom: '6px' }}>
                  📸 Profile Picture (Shows beside your messages)
                </label>
                <div style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                  {userAvatar ? (
                    <img
                      src={userAvatar}
                      alt="Avatar Preview"
                      style={{
                        width: '48px',
                        height: '48px',
                        borderRadius: '50%',
                        border: '2px solid #C084FC',
                        objectFit: 'cover'
                      }}
                    />
                  ) : (
                    <div
                      style={{
                        width: '48px',
                        height: '48px',
                        borderRadius: '50%',
                        background: 'rgba(147, 51, 234, 0.3)',
                        border: '1.5px dashed #C084FC',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        color: '#E9D5FF'
                      }}
                    >
                      <User size={22} />
                    </div>
                  )}

                  <label
                    style={{
                      padding: '8px 14px',
                      borderRadius: '10px',
                      background: 'rgba(147, 51, 234, 0.35)',
                      border: '1px solid #9333EA',
                      color: '#E9D5FF',
                      fontSize: '12px',
                      fontWeight: 600,
                      cursor: 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      gap: '6px'
                    }}
                  >
                    <Upload size={14} /> Upload Photo
                    <input
                      type="file"
                      accept="image/*"
                      onChange={handleAvatarFile}
                      style={{ display: 'none' }}
                    />
                  </label>

                  {userAvatar && (
                    <button
                      onClick={() => setUserAvatar(null)}
                      style={{
                        padding: '8px 12px',
                        borderRadius: '10px',
                        background: 'rgba(239, 68, 68, 0.2)',
                        border: '1px solid rgba(239, 68, 68, 0.5)',
                        color: '#FCA5A5',
                        fontSize: '11px',
                        fontWeight: 600,
                        cursor: 'pointer'
                      }}
                    >
                      Remove
                    </button>
                  )}
                </div>
              </div>

              {/* Persona Selector */}
              <div>
                <label style={{ fontSize: '12.5px', fontWeight: 700, color: '#F5D0FE', display: 'block', marginBottom: '6px' }}>
                  🎭 Default Companion Persona
                </label>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '6px', maxHeight: '160px', overflowY: 'auto' }}>
                  {OFFICIAL_7_PERSONAS.map((p) => {
                    const isSelected = p.id === selectedPersona.id;
                    return (
                      <div
                        key={p.id}
                        onClick={() => setSelectedPersona(p)}
                        style={{
                          padding: '8px 12px',
                          borderRadius: '10px',
                          background: isSelected ? 'rgba(168, 85, 247, 0.25)' : 'rgba(255, 255, 255, 0.03)',
                          border: isSelected ? `1px solid ${p.accentColor}` : '1px solid rgba(255, 255, 255, 0.06)',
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
                              background: p.accentColor
                            }}
                          />
                          <div>
                            <span style={{ fontSize: '12px', fontWeight: 700, color: '#FFFFFF' }}>{p.name}</span>
                            <span style={{ fontSize: '10.5px', color: '#DDD6FE', marginLeft: '6px' }}>{p.description}</span>
                          </div>
                        </div>
                        {isSelected && <Check size={14} color={p.accentColor} />}
                      </div>
                    );
                  })}
                </div>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Navigation Footer */}
      <div
        style={{
          padding: '14px 20px',
          borderTop: '1px solid rgba(147, 51, 234, 0.25)',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between'
        }}
      >
        {step > 1 ? (
          <button
            onClick={() => setStep((s) => s - 1)}
            style={{
              padding: '8px 16px',
              borderRadius: '10px',
              background: 'rgba(255, 255, 255, 0.08)',
              border: '1px solid rgba(255, 255, 255, 0.15)',
              color: '#DDD6FE',
              fontSize: '12px',
              fontWeight: 600,
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              gap: '4px'
            }}
          >
            <ChevronLeft size={16} /> Back
          </button>
        ) : (
          <button
            onClick={onClose}
            style={{
              padding: '8px 14px',
              borderRadius: '10px',
              background: 'rgba(239, 68, 68, 0.15)',
              border: '1px solid rgba(239, 68, 68, 0.35)',
              color: '#FCA5A5',
              fontSize: '12px',
              fontWeight: 600,
              cursor: 'pointer'
            }}
          >
            ✕ Exit
          </button>
        )}

        <div style={{ display: 'flex', gap: '8px' }}>
          {step > 1 && step < 4 && (
            <button
              onClick={() => setStep((s) => s + 1)}
              style={{
                padding: '8px 14px',
                borderRadius: '10px',
                background: 'transparent',
                border: 'none',
                color: '#C084FC',
                fontSize: '12px',
                fontWeight: 600,
                cursor: 'pointer'
              }}
            >
              Skip
            </button>
          )}

          {step < 4 ? (
            <button
              onClick={() => setStep((s) => s + 1)}
              disabled={step === 1 && !termsAccepted}
              style={{
                padding: '9px 20px',
                borderRadius: '10px',
                background: step === 1 && !termsAccepted
                  ? 'rgba(147, 51, 234, 0.3)'
                  : 'linear-gradient(135deg, #A855F7, #7C3AED)',
                border: '1px solid #E879F9',
                color: '#FFFFFF',
                fontSize: '13px',
                fontWeight: 700,
                cursor: step === 1 && !termsAccepted ? 'not-allowed' : 'pointer',
                display: 'flex',
                alignItems: 'center',
                gap: '4px',
                boxShadow: step === 1 && !termsAccepted ? 'none' : '0 0 15px rgba(168, 85, 247, 0.4)'
              }}
            >
              Continue <ChevronRight size={16} />
            </button>
          ) : (
            <button
              onClick={handleFinish}
              style={{
                padding: '10px 24px',
                borderRadius: '12px',
                background: 'linear-gradient(135deg, #A855F7, #EC4899)',
                border: '1.5px solid #FFFFFF',
                color: '#FFFFFF',
                fontSize: '13.5px',
                fontWeight: 800,
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                gap: '6px',
                boxShadow: '0 0 20px rgba(236, 72, 153, 0.5)'
              }}
            >
              <Sparkles size={16} /> Launch Cellium
            </button>
          )}
        </div>
      </div>
    </div>
  );
};
