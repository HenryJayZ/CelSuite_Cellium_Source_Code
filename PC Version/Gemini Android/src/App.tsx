import React, { useState, useEffect } from 'react';
import { ChatScreen } from './components/ChatScreen';
import { ArenaScreen } from './components/ArenaScreen';
import { ModelsScreen } from './components/ModelsScreen';
import { SettingsScreen } from './components/SettingsScreen';
import { Navbar } from './components/Navbar';
import { SessionsDrawer } from './components/SessionsDrawer';
import { EmojiPicker } from './components/EmojiPicker';
import { PersonaModal, OFFICIAL_7_PERSONAS } from './components/PersonaModal';
import { OnboardingModal } from './components/OnboardingModal';
import { WakeRingOverlay } from './components/WakeRingOverlay';
import { ScreenType, Persona } from './types';

export const App: React.FC = () => {
  const [currentScreen, setCurrentScreen] = useState<ScreenType>('chat');
  const [currentMood, setCurrentMood] = useState<string>('happy');
  const [freezeTime, setFreezeTime] = useState<number | null>(null);
  const [openInlineEditor, setOpenInlineEditor] = useState<boolean>(false);

  // User Profile & Companion State
  const [userName, setUserName] = useState<string>(() => {
    return localStorage.getItem('cellium_user_name') || 'Henry';
  });
  const [userAvatar, setUserAvatar] = useState<string | null>(() => {
    return localStorage.getItem('cellium_user_avatar') || null;
  });
  const [activePersona, setActivePersona] = useState<Persona>(() => {
    const savedId = localStorage.getItem('cellium_persona_id');
    return OFFICIAL_7_PERSONAS.find(p => p.id === savedId) || OFFICIAL_7_PERSONAS[0];
  });

  // Modal and Drawer States
  const [isDrawerOpen, setIsDrawerOpen] = useState<boolean>(false);
  const [isEmojiOpen, setIsEmojiOpen] = useState<boolean>(false);
  const [isPersonaOpen, setIsPersonaOpen] = useState<boolean>(false);
  const [isOnboardingOpen, setIsOnboardingOpen] = useState<boolean>(() => {
    // If onboarding hasn't been completed, launch setup wizard!
    return localStorage.getItem('cellium_onboarding_completed') !== 'true';
  });
  const [isWakeRingActive, setIsWakeRingActive] = useState<boolean>(false);

  // Parse Deterministic URL Query Parameters
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);

    const screenParam = params.get('screen') as ScreenType;
    if (screenParam && ['chat', 'arena', 'models', 'settings', 'voice_setup'].includes(screenParam)) {
      setCurrentScreen(screenParam);
    }

    const moodParam = params.get('mood');
    if (moodParam) {
      setCurrentMood(moodParam.toLowerCase());
    }

    const freezeParam = params.get('freezeTime');
    if (freezeParam !== null && !isNaN(Number(freezeParam))) {
      setFreezeTime(Number(freezeParam));
    }

    const editParam = params.get('editBubble');
    if (editParam === 'true') {
      setOpenInlineEditor(true);
    }

    const drawerParam = params.get('drawer');
    if (drawerParam === 'sessions' || drawerParam === 'true') {
      setIsDrawerOpen(true);
    } else if (drawerParam === 'emoji') {
      setIsEmojiOpen(true);
    }

    const modalParam = params.get('modal');
    if (modalParam === 'personas') {
      setIsPersonaOpen(true);
    } else if (modalParam === 'setup' || modalParam === 'onboarding') {
      setIsOnboardingOpen(true);
    }

    const wakeParam = params.get('wakeRing');
    if (wakeParam === 'true') {
      setIsWakeRingActive(true);
    }
  }, []);

  return (
    <div className="mobile-viewport-container">
      {/* Semi-transparent dark tint overlay for the woven wallpaper */}
      <div className="wallpaper-overlay" />

      {/* Gemini-Style Wake Ring Edge Glow Overlay */}
      <WakeRingOverlay active={isWakeRingActive} />

      {/* Main Screen Container */}
      <main style={{ flex: 1, display: 'flex', flexDirection: 'column', overflow: 'hidden', position: 'relative', zIndex: 2 }}>
        {currentScreen === 'chat' && (
          <ChatScreen
            onMoodDetected={setCurrentMood}
            openInlineEditorOnMount={openInlineEditor}
            onOpenSessionsDrawer={() => setIsDrawerOpen(true)}
            onOpenEmojiPicker={() => setIsEmojiOpen(prev => !prev)}
            freezeTimeMs={freezeTime}
            userName={userName}
            userAvatar={userAvatar}
            activePersona={activePersona}
          />
        )}
        {currentScreen === 'arena' && (
          <ArenaScreen
            onMoodDetected={setCurrentMood}
            userName={userName}
          />
        )}
        {currentScreen === 'models' && (
          <ModelsScreen />
        )}
        {(currentScreen === 'settings' || currentScreen === 'voice_setup') && (
          <SettingsScreen
            userName={userName}
            onUpdateUserName={setUserName}
            userAvatar={userAvatar}
            onUpdateUserAvatar={setUserAvatar}
            activePersona={activePersona}
            onSelectPersona={setActivePersona}
            onOpenSetupWizard={() => setIsOnboardingOpen(true)}
          />
        )}

        {/* Emoji & Kaomoji Vault Drawer */}
        <EmojiPicker
          isOpen={isEmojiOpen}
          onClose={() => setIsEmojiOpen(false)}
          onSelectEmoji={(emoji) => console.info('Emoji selected:', emoji)}
          onSelectMood={(m) => {
            setCurrentMood(m);
            setIsEmojiOpen(false);
          }}
        />
      </main>

      {/* Persistent Bottom Navbar */}
      <div style={{ position: 'relative', zIndex: 10 }}>
        <Navbar currentScreen={currentScreen} onSelectScreen={setCurrentScreen} />
      </div>

      {/* Cellium Left Navigation Drawer */}
      <SessionsDrawer
        isOpen={isDrawerOpen}
        onClose={() => setIsDrawerOpen(false)}
        onSelectScreen={(s) => setCurrentScreen(s)}
        onNewChat={() => {
          localStorage.removeItem('cellium_chat_history');
          window.location.reload();
        }}
        userName={userName}
        userAvatar={userAvatar}
        activePersona={activePersona}
        onOpenPersonaModal={() => setIsPersonaOpen(true)}
        onOpenSetupWizard={() => setIsOnboardingOpen(true)}
      />

      {/* 7 Personas Selection Modal */}
      <PersonaModal
        isOpen={isPersonaOpen}
        onClose={() => setIsPersonaOpen(false)}
        activePersonaId={activePersona.id}
        onSelectPersona={(p) => {
          setActivePersona(p);
          localStorage.setItem('cellium_persona_id', p.id);
          setCurrentMood(p.defaultMood);
        }}
      />

      {/* 4-Step Setup & Welcome Wizard */}
      <OnboardingModal
        isOpen={isOnboardingOpen}
        onClose={() => setIsOnboardingOpen(false)}
        initialUserName={userName}
        onComplete={(profile) => {
          setUserName(profile.userName);
          setUserAvatar(profile.userAvatar);
          setActivePersona(profile.selectedPersona);
        }}
      />
    </div>
  );
};

export default App;
