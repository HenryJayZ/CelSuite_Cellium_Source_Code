import React from 'react';
import { X, Sparkles } from 'lucide-react';

interface EmojiPickerProps {
  isOpen: boolean;
  onClose: () => void;
  onSelectEmoji: (emoji: string) => void;
  onSelectMood?: (mood: string) => void;
}

const KAOMOJI_LIST = [
  '≽^•⩊•^≼', '(˶˃ᆺ˂˶)', '(｡♥‿♥｡)', '(๑>ᴗ<๑)', '🥺', '(>_<)',
  '(⁄ ⁄>⁄ ▽ ⁄<⁄ ⁄)', '(¬_¬)', 'ᗜ⩊ᗜ', '(/ω＼)', '(≧◡≦)', '(づ｡◕‿‿◕｡)づ'
];

const ANIME_EMOJIS = [
  '✨', '🚀', '💖', '🍷', '🌌', '💎', '💡', '🎵',
  '🌸', '⚡', '👑', '☕', '🔥', '💜', '🎮', '🌙',
  '🗡️', '🐱', '🎀', '🎧', '💫', '🧁', '🍭', '🍓'
];

const QUICK_MOODS = [
  { name: 'happy', label: 'Happy 🌸' },
  { name: 'smug', label: 'Smug 😏' },
  { name: 'angry', label: 'Angry 💢' },
  { name: 'baka', label: 'Baka 😳' },
  { name: 'crying', label: 'Crying 😭' },
  { name: 'derp', label: 'Derp 🤪' },
  { name: 'blushing', label: 'Blushing 🙈' },
  { name: 'thinking', label: 'Thinking 🤔' }
];

export const EmojiPicker: React.FC<EmojiPickerProps> = ({
  isOpen,
  onClose,
  onSelectEmoji,
  onSelectMood
}) => {
  if (!isOpen) return null;

  return (
    <div
      style={{
        position: 'absolute',
        bottom: '60px',
        left: 0,
        right: 0,
        height: '240px',
        background: 'rgba(15, 17, 28, 0.95)',
        backdropFilter: 'blur(24px)',
        borderTop: '1px solid rgba(168, 85, 247, 0.3)',
        zIndex: 100,
        display: 'flex',
        flexDirection: 'column',
        padding: '12px',
        gap: '10px',
        boxShadow: '0 -10px 30px rgba(0, 0, 0, 0.5)',
        animation: 'slideUp 0.25s ease-out'
      }}
    >
      {/* Header */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
          <Sparkles size={14} color="var(--accent-purple)" />
          <span style={{ fontSize: '12px', fontWeight: 700 }}>Cellium Emoji & Kaomoji Vault</span>
        </div>
        <button
          onClick={onClose}
          style={{ background: 'transparent', border: 'none', color: 'var(--text-dim)', cursor: 'pointer' }}
        >
          <X size={16} />
        </button>
      </div>

      <div style={{ flex: 1, overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '10px' }}>
        {/* Kaomoji row */}
        <div>
          <div style={{ fontSize: '10px', color: 'var(--accent-purple)', fontWeight: 600, marginBottom: '4px' }}>
            GEN-Z KAOMOJI
          </div>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '6px' }}>
            {KAOMOJI_LIST.map(k => (
              <button
                key={k}
                onClick={() => onSelectEmoji(k)}
                style={{
                  background: 'rgba(255, 255, 255, 0.05)',
                  border: '1px solid rgba(255, 255, 255, 0.08)',
                  borderRadius: '12px',
                  color: 'var(--text-main)',
                  padding: '4px 8px',
                  fontSize: '11px',
                  cursor: 'pointer'
                }}
              >
                {k}
              </button>
            ))}
          </div>
        </div>

        {/* Anime Emojis */}
        <div>
          <div style={{ fontSize: '10px', color: 'var(--accent-cyan)', fontWeight: 600, marginBottom: '4px' }}>
            EMOJIS
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(8, 1fr)', gap: '6px' }}>
            {ANIME_EMOJIS.map(e => (
              <button
                key={e}
                onClick={() => onSelectEmoji(e)}
                style={{
                  background: 'rgba(255, 255, 255, 0.03)',
                  border: 'none',
                  borderRadius: '8px',
                  padding: '6px',
                  fontSize: '16px',
                  cursor: 'pointer'
                }}
              >
                {e}
              </button>
            ))}
          </div>
        </div>

        {/* Quick Face Mood Triggers */}
        {onSelectMood && (
          <div>
            <div style={{ fontSize: '10px', color: 'var(--accent-pink)', fontWeight: 600, marginBottom: '4px' }}>
              TRIGGER AVATAR MOOD
            </div>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '6px' }}>
              {QUICK_MOODS.map(m => (
                <button
                  key={m.name}
                  onClick={() => onSelectMood(m.name)}
                  style={{
                    background: 'rgba(236, 72, 153, 0.12)',
                    border: '1px solid rgba(236, 72, 153, 0.25)',
                    borderRadius: '10px',
                    color: 'white',
                    padding: '3px 8px',
                    fontSize: '10.5px',
                    cursor: 'pointer'
                  }}
                >
                  {m.label}
                </button>
              ))}
            </div>
          </div>
        )}
      </div>

      <style>{`
        @keyframes slideUp {
          from { transform: translateY(100%); }
          to { transform: translateY(0); }
        }
      `}</style>
    </div>
  );
};
