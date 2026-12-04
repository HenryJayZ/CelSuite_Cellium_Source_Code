import React from 'react';
import { X, Check, Zap, Cpu, Sparkles, Globe, HardDrive } from 'lucide-react';

export interface ModelOption {
  id: string;
  name: string;
  provider: 'Google Gemini' | 'Groq' | 'OpenRouter' | 'Local GGUF';
  badge: string;
  icon: string;
  description: string;
}

export const AVAILABLE_MODELS: ModelOption[] = [
  {
    id: 'gemini-flash-lite-latest',
    name: 'Gemini 2.5 Flash Lite',
    provider: 'Google Gemini',
    badge: '⚡ FASTEST',
    icon: '⚡',
    description: 'Sub-second real-time streaming, lowest latency.'
  },
  {
    id: 'gemini-flash-latest',
    name: 'Gemini 2.5 Flash',
    provider: 'Google Gemini',
    badge: '✨ SMART',
    icon: '✨',
    description: 'High-intelligence multimodal reasoning & image analysis.'
  },
  {
    id: 'gemini-3.8-flash',
    name: 'Gemini 3.8 Flash',
    provider: 'Google Gemini',
    badge: '🔥 FLAGSHIP',
    icon: '✦',
    description: 'Next-gen agentic vision and deep thinking.'
  },
  {
    id: 'llama-3.3-70b-versatile',
    name: 'Llama 3.3 70B (Groq)',
    provider: 'Groq',
    badge: '🚀 500 T/S',
    icon: '🚀',
    description: 'Ultra-fast open-weight reasoning on LPUs.'
  },
  {
    id: 'google/gemini-2.0-flash-exp:free',
    name: 'Gemini Flash (OpenRouter Free)',
    provider: 'OpenRouter',
    badge: '🌐 FREE',
    icon: '🌐',
    description: 'Free tier routing via OpenRouter.'
  },
  {
    id: 'smollm2-360m',
    name: 'SmolLM2 360M (Local)',
    provider: 'Local GGUF',
    badge: '🧠 100% OFFLINE',
    icon: '🧠',
    description: 'Runs directly in phone RAM via mmap streaming.'
  }
];

interface ModelSelectorModalProps {
  isOpen: boolean;
  onClose: () => void;
  selectedModelId: string;
  onSelectModel: (model: ModelOption) => void;
}

export const ModelSelectorModal: React.FC<ModelSelectorModalProps> = ({
  isOpen,
  onClose,
  selectedModelId,
  onSelectModel
}) => {
  if (!isOpen) return null;

  return (
    <div
      style={{
        position: 'absolute',
        inset: 0,
        zIndex: 350,
        background: 'rgba(0, 0, 0, 0.75)',
        backdropFilter: 'blur(14px)',
        display: 'flex',
        alignItems: 'flex-end',
        justifyContent: 'center'
      }}
      onClick={onClose}
    >
      <div
        style={{
          width: '100%',
          maxHeight: '80%',
          background: 'rgba(14, 10, 24, 0.96)',
          borderTop: '1.5px solid rgba(147, 51, 234, 0.5)',
          borderRadius: '24px 24px 0 0',
          display: 'flex',
          flexDirection: 'column',
          boxShadow: '0 -10px 40px rgba(0, 0, 0, 0.8)',
          overflow: 'hidden',
          animation: 'sheetSlideUp 0.22s ease-out'
        }}
        onClick={(e) => e.stopPropagation()}
      >
        {/* Handle / Header */}
        <div
          style={{
            padding: '16px 20px',
            borderBottom: '1px solid rgba(255, 255, 255, 0.08)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between'
          }}
        >
          <div>
            <div style={{ fontSize: '15px', fontWeight: 800, color: '#FFFFFF' }}>
              Select Intelligence Brain
            </div>
            <div style={{ fontSize: '11px', color: '#C084FC' }}>
              Switch seamlessly between cloud APIs and offline GGUF weights
            </div>
          </div>
          <button
            onClick={onClose}
            style={{
              background: 'transparent',
              border: 'none',
              color: 'var(--text-dim)',
              cursor: 'pointer',
              padding: '4px'
            }}
          >
            <X size={18} />
          </button>
        </div>

        {/* Models List */}
        <div
          style={{
            flex: 1,
            overflowY: 'auto',
            padding: '12px 16px',
            display: 'flex',
            flexDirection: 'column',
            gap: '8px'
          }}
        >
          {AVAILABLE_MODELS.map((m) => {
            const isSelected = m.id === selectedModelId;
            return (
              <div
                key={m.id}
                onClick={() => {
                  onSelectModel(m);
                  onClose();
                }}
                style={{
                  padding: '12px 14px',
                  borderRadius: '14px',
                  background: isSelected
                    ? 'rgba(147, 51, 234, 0.22)'
                    : 'rgba(255, 255, 255, 0.03)',
                  border: isSelected
                    ? '1.5px solid #C084FC'
                    : '1px solid rgba(255, 255, 255, 0.06)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  cursor: 'pointer',
                  transition: 'all 0.15s ease'
                }}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
                  <span style={{ fontSize: '20px' }}>{m.icon}</span>
                  <div>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                      <span style={{ fontSize: '13px', fontWeight: 700, color: '#FFFFFF' }}>
                        {m.name}
                      </span>
                      <span
                        style={{
                          fontSize: '9px',
                          fontWeight: 800,
                          padding: '2px 6px',
                          borderRadius: '6px',
                          background: 'rgba(168, 85, 247, 0.3)',
                          color: '#F5D0FE'
                        }}
                      >
                        {m.badge}
                      </span>
                    </div>
                    <div style={{ fontSize: '11px', color: '#DDD6FE', marginTop: '2px' }}>
                      {m.description}
                    </div>
                  </div>
                </div>

                {isSelected && <Check size={18} color="#C084FC" />}
              </div>
            );
          })}
        </div>
      </div>

      <style>{`
        @keyframes sheetSlideUp {
          from { transform: translateY(100%); }
          to { transform: translateY(0); }
        }
      `}</style>
    </div>
  );
};
