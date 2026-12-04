import React from 'react';
import { MessageSquare, Swords, Cpu, Settings } from 'lucide-react';
import { ScreenType } from '../types';

interface NavbarProps {
  currentScreen: ScreenType;
  onSelectScreen: (screen: ScreenType) => void;
}

export const Navbar: React.FC<NavbarProps> = ({ currentScreen, onSelectScreen }) => {
  const items = [
    { id: 'chat' as ScreenType, label: 'Chat', icon: MessageSquare },
    { id: 'arena' as ScreenType, label: 'Arena', icon: Swords },
    { id: 'models' as ScreenType, label: 'Models', icon: Cpu },
    { id: 'settings' as ScreenType, label: 'Settings', icon: Settings },
  ];

  return (
    <nav
      style={{
        width: '100%',
        height: '60px',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'space-around',
        background: 'rgba(12, 14, 24, 0.85)',
        backdropFilter: 'blur(16px)',
        borderTop: '1px solid rgba(255, 255, 255, 0.08)',
        zIndex: 50
      }}
    >
      {items.map((item) => {
        const Icon = item.icon;
        const isActive = currentScreen === item.id;
        return (
          <button
            key={item.id}
            onClick={() => onSelectScreen(item.id)}
            style={{
              display: 'flex',
              flexDirection: 'column',
              alignItems: 'center',
              gap: '3px',
              background: 'transparent',
              border: 'none',
              color: isActive ? 'var(--accent-purple)' : 'var(--text-dim)',
              cursor: 'pointer',
              position: 'relative',
              padding: '6px 12px',
              transition: 'color 0.2s ease'
            }}
          >
            <Icon size={20} />
            <span style={{ fontSize: '10px', fontWeight: isActive ? 600 : 400 }}>
              {item.label}
            </span>
            {isActive && (
              <span
                style={{
                  position: 'absolute',
                  bottom: '2px',
                  width: '16px',
                  height: '2px',
                  borderRadius: '2px',
                  background: 'var(--accent-purple)',
                  boxShadow: '0 0 8px var(--accent-purple)'
                }}
              />
            )}
          </button>
        );
      })}
    </nav>
  );
};
