import React from 'react';
import { X, Check } from 'lucide-react';
import { Persona } from '../types';

interface PersonaModalProps {
  isOpen: boolean;
  onClose: () => void;
  activePersonaId: string;
  onSelectPersona: (persona: Persona) => void;
}

export const OFFICIAL_7_PERSONAS: Persona[] = [
  {
    id: 'celeste',
    name: 'Celeste',
    avatarSeed: 'celeste',
    accentColor: '#a855f7',
    defaultMood: 'happy',
    systemPrompt: 'You are Celeste, the ethereal, limitless ecosystem intelligence of Cellium.',
    description: '✨ Ethereal, limitless ecosystem intelligence'
  },
  {
    id: 'celene',
    name: 'Célene',
    avatarSeed: 'celene',
    accentColor: '#ec4899',
    defaultMood: 'smug',
    systemPrompt: 'You are Célene, the ultra-luxury, fancy, and impeccably polished companion.',
    description: '🍷 Ultra-luxury, fancy, and highly polished companion'
  },
  {
    id: 'celestia',
    name: 'Celestia',
    avatarSeed: 'celestia',
    accentColor: '#8b5cf6',
    defaultMood: 'thinking',
    systemPrompt: 'You are Celestia, the massive universe-level creative director.',
    description: '🌌 Massive, universe-level creative director'
  },
  {
    id: 'celysia',
    name: 'Celysia',
    avatarSeed: 'celysia',
    accentColor: '#06b6d4',
    defaultMood: 'smug',
    systemPrompt: 'You are Celysia, the VIP exclusive premium developer assistant.',
    description: '💎 VIP, exclusive, premium developer assistant'
  },
  {
    id: 'celanova',
    name: 'Celanova',
    avatarSeed: 'celanova',
    accentColor: '#3b82f6',
    defaultMood: 'derp',
    systemPrompt: 'You are Celanova, the futuristic hyper-fast modern UX architect.',
    description: '🚀 Futuristic, hyper-fast, modern UX architect'
  },
  {
    id: 'celumina',
    name: 'Celumina',
    avatarSeed: 'celumina',
    accentColor: '#eab308',
    defaultMood: 'happy',
    systemPrompt: 'You are Celumina, the brilliant, visually-focused graphics engine.',
    description: '💡 Brilliant, visually-focused graphics engine'
  },
  {
    id: 'celyra',
    name: 'Celyra',
    avatarSeed: 'celyra',
    accentColor: '#10b981',
    defaultMood: 'blushing',
    systemPrompt: 'You are Celyra, the sleek, poetic, and smooth-talking companion.',
    description: '🎵 Sleek, poetic, and smooth-talking companion'
  }
];

export const PersonaModal: React.FC<PersonaModalProps> = ({
  isOpen,
  onClose,
  activePersonaId,
  onSelectPersona
}) => {
  if (!isOpen) return null;

  return (
    <div
      style={{
        position: 'absolute',
        inset: 0,
        zIndex: 250,
        background: 'rgba(0, 0, 0, 0.75)',
        backdropFilter: 'blur(12px)',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '16px'
      }}
    >
      <div
        style={{
          width: '100%',
          maxHeight: '85%',
          background: 'rgba(18, 20, 32, 0.95)',
          border: '1px solid rgba(168, 85, 247, 0.35)',
          borderRadius: '24px',
          display: 'flex',
          flexDirection: 'column',
          boxShadow: '0 20px 50px rgba(0, 0, 0, 0.8)',
          overflow: 'hidden'
        }}
      >
        {/* Header */}
        <div
          style={{
            padding: '14px 18px',
            borderBottom: '1px solid rgba(255, 255, 255, 0.08)',
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center'
          }}
        >
          <div>
            <div style={{ fontSize: '15px', fontWeight: 700 }}>Choose AI Persona</div>
            <div style={{ fontSize: '11px', color: 'var(--text-muted)' }}>Official 7 Cellium Archetypes</div>
          </div>
          <button
            onClick={onClose}
            style={{ background: 'transparent', border: 'none', color: 'var(--text-dim)', cursor: 'pointer' }}
          >
            <X size={18} />
          </button>
        </div>

        {/* Persona list */}
        <div style={{ flex: 1, overflowY: 'auto', padding: '12px', display: 'flex', flexDirection: 'column', gap: '8px' }}>
          {OFFICIAL_7_PERSONAS.map(p => {
            const isSelected = p.id === activePersonaId;
            return (
              <div
                key={p.id}
                onClick={() => {
                  onSelectPersona(p);
                  onClose();
                }}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  padding: '10px 14px',
                  borderRadius: '14px',
                  background: isSelected ? 'rgba(168, 85, 247, 0.2)' : 'rgba(255, 255, 255, 0.03)',
                  border: isSelected ? `1px solid ${p.accentColor}` : '1px solid rgba(255, 255, 255, 0.06)',
                  cursor: 'pointer',
                  transition: 'all 0.2s ease'
                }}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                  <span
                    style={{
                      width: '12px',
                      height: '12px',
                      borderRadius: '50%',
                      background: p.accentColor,
                      boxShadow: `0 0 10px ${p.accentColor}`
                    }}
                  />
                  <div>
                    <div style={{ fontSize: '13px', fontWeight: 600 }}>{p.name}</div>
                    <div style={{ fontSize: '10.5px', color: 'var(--text-muted)' }}>{p.description}</div>
                  </div>
                </div>

                {isSelected && <Check size={16} color={p.accentColor} />}
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
};
