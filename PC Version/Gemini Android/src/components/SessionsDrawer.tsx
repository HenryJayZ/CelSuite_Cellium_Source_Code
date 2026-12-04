import React from 'react';
import {
  MessageSquare,
  Cpu,
  Smile,
  Settings,
  Swords,
  Sparkles,
  X,
  Plus,
  Trash2,
  User
} from 'lucide-react';
import { ScreenType, Persona } from '../types';
import defaultAvatarUrl from '../assets/user_avatar.png';

interface SessionsDrawerProps {
  isOpen: boolean;
  onClose: () => void;
  onSelectScreen?: (screen: ScreenType) => void;
  onNewChat?: () => void;
  onFreeRam?: () => void;
  userName?: string;
  userAvatar?: string | null;
  activePersona?: Persona;
  onOpenPersonaModal?: () => void;
  onOpenSetupWizard?: () => void;
}

export const SessionsDrawer: React.FC<SessionsDrawerProps> = ({
  isOpen,
  onClose,
  onSelectScreen,
  onNewChat,
  onFreeRam,
  userName = 'Henry',
  userAvatar = null,
  activePersona,
  onOpenPersonaModal,
  onOpenSetupWizard
}) => {
  if (!isOpen) return null;

  const currentDisplayAvatar = userAvatar || defaultAvatarUrl;

  const menuItems = [
    {
      label: 'New Chat',
      icon: Plus,
      action: () => {
        if (onNewChat) onNewChat();
        if (onSelectScreen) onSelectScreen('chat');
        onClose();
      }
    },
    {
      label: 'Arena (AI vs AI)',
      icon: Swords,
      action: () => {
        if (onSelectScreen) onSelectScreen('arena');
        onClose();
      }
    },
    {
      label: 'Model Hub',
      icon: Cpu,
      action: () => {
        if (onSelectScreen) onSelectScreen('models');
        onClose();
      }
    },
    {
      label: 'Persona Switcher',
      icon: Smile,
      action: () => {
        if (onOpenPersonaModal) onOpenPersonaModal();
        onClose();
      }
    },
    {
      label: 'Setup Wizard',
      icon: Sparkles,
      action: () => {
        if (onOpenSetupWizard) onOpenSetupWizard();
        onClose();
      }
    },
    {
      label: 'Settings',
      icon: Settings,
      action: () => {
        if (onSelectScreen) onSelectScreen('settings');
        onClose();
      }
    }
  ];

  return (
    <div
      style={{
        position: 'absolute',
        inset: 0,
        zIndex: 300,
        display: 'flex'
      }}
    >
      {/* Backdrop */}
      <div
        onClick={onClose}
        style={{
          position: 'absolute',
          inset: 0,
          background: 'rgba(0, 0, 0, 0.75)',
          backdropFilter: 'blur(8px)'
        }}
      />

      {/* Drawer Panel */}
      <div
        style={{
          width: '260px',
          height: '100%',
          background: 'rgba(14, 10, 24, 0.96)',
          backdropFilter: 'blur(30px)',
          borderRight: '1.5px solid rgba(147, 51, 234, 0.45)',
          display: 'flex',
          flexDirection: 'column',
          zIndex: 301,
          padding: '16px 14px',
          boxShadow: '10px 0 40px rgba(0, 0, 0, 0.85)',
          animation: 'drawerSlideIn 0.22s ease-out'
        }}
      >
        {/* Brand Header */}
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', marginBottom: '14px' }}>
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
              <span style={{ fontSize: '20px' }}>🌀</span>
              <span style={{ fontSize: '18px', fontWeight: 800, color: '#F8F4FF', letterSpacing: '0.5px' }}>
                Cellium
              </span>
            </div>
            <div style={{ fontSize: '11px', color: '#C084FC', marginTop: '2px', fontWeight: 600 }}>
              AI Studio & Companion
            </div>
          </div>
          <button
            onClick={onClose}
            style={{ background: 'transparent', border: 'none', color: 'var(--text-dim)', cursor: 'pointer', padding: '2px' }}
          >
            <X size={18} />
          </button>
        </div>

        {/* User Profile Card */}
        <div
          style={{
            padding: '10px 12px',
            borderRadius: '14px',
            background: 'linear-gradient(135deg, rgba(147, 51, 234, 0.25), rgba(236, 72, 153, 0.15))',
            border: '1px solid rgba(192, 132, 252, 0.35)',
            display: 'flex',
            alignItems: 'center',
            gap: '10px',
            marginBottom: '14px'
          }}
        >
          <img
            src={currentDisplayAvatar}
            alt={userName}
            style={{
              width: '36px',
              height: '36px',
              borderRadius: '50%',
              border: '1.5px solid #C084FC',
              objectFit: 'cover'
            }}
          />
          <div style={{ overflow: 'hidden' }}>
            <div style={{ fontSize: '13px', fontWeight: 800, color: '#FFFFFF', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
              {userName}
            </div>
            <div style={{ fontSize: '10px', color: '#DDD6FE' }}>
              Persona: {activePersona?.name || 'Celeste'}
            </div>
          </div>
        </div>

        {/* Navigation Items */}
        <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: '4px', overflowY: 'auto' }}>
          {menuItems.map((item, idx) => {
            const Icon = item.icon;
            return (
              <button
                key={idx}
                onClick={item.action}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  gap: '12px',
                  padding: '10px 12px',
                  borderRadius: '12px',
                  background: 'transparent',
                  border: 'none',
                  color: '#F8F4FF',
                  fontSize: '13px',
                  fontWeight: 600,
                  cursor: 'pointer',
                  textAlign: 'left',
                  transition: 'all 0.15s ease'
                }}
              >
                <Icon size={17} color="#C084FC" />
                <span>{item.label}</span>
              </button>
            );
          })}
        </div>

        {/* Clear Chat History / Free RAM */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: '6px', paddingTop: '10px', borderTop: '1px solid rgba(255, 255, 255, 0.08)' }}>
          <button
            onClick={() => {
              if (confirm('Clear all conversation history?')) {
                localStorage.removeItem('cellium_chat_history');
                window.location.reload();
              }
            }}
            style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              gap: '6px',
              padding: '8px 12px',
              borderRadius: '10px',
              background: 'rgba(239, 68, 68, 0.15)',
              border: '1px solid rgba(239, 68, 68, 0.35)',
              color: '#FCA5A5',
              fontSize: '11.5px',
              fontWeight: 700,
              cursor: 'pointer'
            }}
          >
            <Trash2 size={13} /> Clear Chat History
          </button>
        </div>
      </div>

      <style>{`
        @keyframes drawerSlideIn {
          from { transform: translateX(-100%); }
          to { transform: translateX(0); }
        }
      `}</style>
    </div>
  );
};
