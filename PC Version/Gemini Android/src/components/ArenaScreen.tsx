import React, { useState, useEffect, useRef } from 'react';
import { Swords, Play, Pause, Plus, RefreshCw, ChevronDown, Sparkles, Send } from 'lucide-react';
import { Message, Persona } from '../types';
import { AVAILABLE_MODELS, ModelOption } from './ModelSelectorModal';
import { OFFICIAL_7_PERSONAS } from './PersonaModal';
import { InferenceEngine } from '../bridges/nativeBridges';

interface ArenaScreenProps {
  onMoodDetected: (mood: string) => void;
  userName?: string;
}

export const ArenaScreen: React.FC<ArenaScreenProps> = ({ onMoodDetected, userName = 'Henry' }) => {
  const [isRunning, setIsRunning] = useState(false);
  const [isGeneratingTurn, setIsGeneratingTurn] = useState(false);
  const [topic, setTopic] = useState('Who is the superior companion archetype: an ethereal guide or a witty, sassy friend?');
  const [injectInput, setInjectInput] = useState('');
  const [showInjectModal, setShowInjectModal] = useState(false);

  // Fighter Configuration
  const [fighterA, setFighterA] = useState<Persona>(OFFICIAL_7_PERSONAS[0]); // Celeste
  const [fighterB, setFighterB] = useState<Persona>(OFFICIAL_7_PERSONAS[1]); // Célene
  const [modelA, setModelA] = useState<ModelOption>(AVAILABLE_MODELS[0]);
  const [modelB, setModelB] = useState<ModelOption>(AVAILABLE_MODELS[1] || AVAILABLE_MODELS[0]);

  const [activeFighter, setActiveFighter] = useState<'A' | 'B'>('A');

  const [arenaMessages, setArenaMessages] = useState<Message[]>([
    {
      id: 'ar-init-1',
      role: 'assistant',
      content: `[Celeste]: Welcome to the Arena, ${userName}! In this sacred digital space, we test truth, wit, and intellect. I stand for boundless, ethereal harmony.`,
      timestamp: Date.now() - 30000,
      mood: 'happy'
    },
    {
      id: 'ar-init-2',
      role: 'assistant',
      content: `[Célene]: Please darling, harmony is boring without razor-sharp elegance and unapologetic polish. Let us see whose worldview holds weight.`,
      timestamp: Date.now() - 15000,
      mood: 'smug'
    }
  ]);

  const isRunningRef = useRef(isRunning);
  isRunningRef.current = isRunning;
  const isGeneratingRef = useRef(isGeneratingTurn);
  isGeneratingRef.current = isGeneratingTurn;
  const scrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [arenaMessages]);

  // Turn Execution Loop
  useEffect(() => {
    let timeoutId: number;

    const runNextDuelTurn = async () => {
      if (!isRunningRef.current || isGeneratingRef.current) return;

      setIsGeneratingTurn(true);
      const isTurnA = activeFighter === 'A';
      const speakerPersona = isTurnA ? fighterA : fighterB;
      const speakerModel = isTurnA ? modelA : modelB;
      const opponentPersona = isTurnA ? fighterB : fighterA;

      const lastMessages = arenaMessages.slice(-4).map(m => m.content).join('\n\n');

      const duelPrompt = `You are ${speakerPersona.name} (${speakerPersona.description}).
You are in an intellectual debate against ${opponentPersona.name} (${opponentPersona.description}).
The topic is: "${topic}"

Here are the last debate turns:
${lastMessages}

Respond to ${opponentPersona.name}'s argument directly with your unique perspective, personality, and flair. Keep your response to 2-3 engaging, spirited sentences! Never repeat what was already said.`;

      const msgId = `arena-${Date.now()}`;
      setArenaMessages(prev => [
        ...prev,
        {
          id: msgId,
          role: 'assistant',
          content: `[${speakerPersona.name}]: `,
          timestamp: Date.now(),
          mood: isTurnA ? 'excited' : 'smug'
        }
      ]);

      let accumulated = `[${speakerPersona.name}]: `;

      try {
        await InferenceEngine.generateReply({
          prompt: duelPrompt,
          modelId: speakerModel.id,
          persona: speakerPersona,
          userName,
          onToken: (tok) => {
            accumulated += tok;
            // Clean mood headers if any
            const cleaned = accumulated.replace(/^mood:\s*[a-zA-Z0-9_-]+\s*/i, '');
            setArenaMessages(prev =>
              prev.map(m => m.id === msgId ? { ...m, content: cleaned } : m)
            );
          }
        });
      } catch (err) {
        console.warn('Arena turn failed:', err);
      } finally {
        setIsGeneratingTurn(false);
        setActiveFighter(isTurnA ? 'B' : 'A');

        // Schedule next turn if still running
        if (isRunningRef.current) {
          timeoutId = window.setTimeout(runNextDuelTurn, 3000);
        }
      }
    };

    if (isRunning) {
      timeoutId = window.setTimeout(runNextDuelTurn, 1000);
    }

    return () => {
      window.clearTimeout(timeoutId);
    };
  }, [isRunning, activeFighter, fighterA, fighterB, modelA, modelB, topic, userName]);

  const handleInjectTopic = () => {
    if (!injectInput.trim()) return;
    const newTopic = injectInput.trim();
    setTopic(newTopic);
    setArenaMessages(prev => [
      ...prev,
      {
        id: `sys-${Date.now()}`,
        role: 'system',
        content: `🚨 INJECTED TOPIC: "${newTopic}"`,
        timestamp: Date.now()
      }
    ]);
    setInjectInput('');
    setShowInjectModal(false);
  };

  return (
    <div
      style={{
        flex: 1,
        display: 'flex',
        flexDirection: 'column',
        height: '100%',
        position: 'relative',
        overflow: 'hidden'
      }}
    >
      {/* Arena Header */}
      <div
        style={{
          padding: '10px 14px',
          background: 'rgba(26, 30, 48, 0.85)',
          backdropFilter: 'blur(20px)',
          borderBottom: '1.5px solid rgba(147, 51, 234, 0.35)',
          display: 'flex',
          flexDirection: 'column',
          gap: '8px',
          zIndex: 10
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
            <Swords size={18} color="var(--accent-pink)" />
            <span style={{ fontSize: '14px', fontWeight: 800, color: '#FFFFFF' }}>
              Arena Mode (AI vs AI)
            </span>
          </div>

          <div
            style={{
              fontSize: '10px',
              fontFamily: 'var(--font-mono)',
              padding: '3px 8px',
              borderRadius: '8px',
              background: isRunning ? 'rgba(34, 197, 94, 0.2)' : 'rgba(168, 85, 247, 0.15)',
              color: isRunning ? '#4ade80' : 'var(--accent-purple)',
              border: isRunning ? '1px solid #22c55e' : '1px solid rgba(168, 85, 247, 0.3)',
              display: 'flex',
              alignItems: 'center',
              gap: '4px'
            }}
          >
            <span style={{ width: '6px', height: '6px', borderRadius: '50%', background: isRunning ? '#22c55e' : '#a855f7' }} />
            {isRunning ? 'Duel Live' : 'Duel Paused'}
          </div>
        </div>

        {/* Combatants Card Row */}
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px' }}>
          {/* Fighter A */}
          <div
            style={{
              flex: 1,
              padding: '6px 10px',
              borderRadius: '12px',
              background: activeFighter === 'A' ? 'rgba(168, 85, 247, 0.3)' : 'rgba(255, 255, 255, 0.04)',
              border: activeFighter === 'A' ? '1.5px solid #C084FC' : '1px solid rgba(255, 255, 255, 0.08)',
              transition: 'all 0.25s ease'
            }}
          >
            <div style={{ fontSize: '11px', fontWeight: 700, color: '#F5D0FE' }}>
              Fighter A: {fighterA.name}
            </div>
            <div style={{ fontSize: '9.5px', color: '#DDD6FE', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
              {modelA.name}
            </div>
          </div>

          <span style={{ fontSize: '12px', fontWeight: 900, color: '#EC4899' }}>VS</span>

          {/* Fighter B */}
          <div
            style={{
              flex: 1,
              padding: '6px 10px',
              borderRadius: '12px',
              background: activeFighter === 'B' ? 'rgba(6, 182, 212, 0.3)' : 'rgba(255, 255, 255, 0.04)',
              border: activeFighter === 'B' ? '1.5px solid #22D3EE' : '1px solid rgba(255, 255, 255, 0.08)',
              transition: 'all 0.25s ease'
            }}
          >
            <div style={{ fontSize: '11px', fontWeight: 700, color: '#A5F3FC' }}>
              Fighter B: {fighterB.name}
            </div>
            <div style={{ fontSize: '9.5px', color: '#CFFAFE', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
              {modelB.name}
            </div>
          </div>
        </div>

        {/* Topic Banner */}
        <div
          onClick={() => setShowInjectModal(true)}
          style={{
            fontSize: '11px',
            color: '#E9D5FF',
            background: 'rgba(0, 0, 0, 0.3)',
            padding: '6px 10px',
            borderRadius: '8px',
            border: '1px dashed rgba(168, 85, 247, 0.4)',
            cursor: 'pointer',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between'
          }}
        >
          <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
            Topic: <i>"{topic}"</i>
          </span>
          <span style={{ color: '#C084FC', fontSize: '10px', fontWeight: 700 }}>Edit ✎</span>
        </div>
      </div>

      {/* Duel Message Feed */}
      <div
        ref={scrollRef}
        style={{
          flex: 1,
          overflowY: 'auto',
          padding: '12px',
          display: 'flex',
          flexDirection: 'column',
          gap: '10px',
          zIndex: 5
        }}
      >
        {arenaMessages.map((msg) => {
          const isSys = msg.role === 'system';
          const isFighterA = msg.content.includes(`[${fighterA.name}]`);

          if (isSys) {
            return (
              <div
                key={msg.id}
                style={{
                  alignSelf: 'center',
                  background: 'rgba(236, 72, 153, 0.2)',
                  border: '1px solid rgba(236, 72, 153, 0.5)',
                  padding: '5px 14px',
                  borderRadius: '12px',
                  fontSize: '11px',
                  color: '#FBCFE8',
                  fontWeight: 700,
                  boxShadow: '0 0 10px rgba(236, 72, 153, 0.3)'
                }}
              >
                {msg.content}
              </div>
            );
          }

          return (
            <div
              key={msg.id}
              style={{
                alignSelf: isFighterA ? 'flex-start' : 'flex-end',
                maxWidth: '85%',
                padding: '10px 14px',
                borderRadius: '16px',
                background: isFighterA
                  ? 'rgba(147, 51, 234, 0.35)'
                  : 'rgba(8, 145, 178, 0.35)',
                border: isFighterA
                  ? '1.2px solid rgba(192, 132, 252, 0.5)'
                  : '1.2px solid rgba(34, 211, 238, 0.5)',
                backdropFilter: 'blur(16px)',
                boxShadow: '0 4px 14px rgba(0, 0, 0, 0.35)'
              }}
            >
              <p style={{ fontSize: '13px', lineHeight: 1.45, color: '#F8F4FF' }}>
                {msg.content}
              </p>
            </div>
          );
        })}
      </div>

      {/* Action Toolbar */}
      <div
        style={{
          padding: '10px 14px',
          background: 'rgba(14, 10, 24, 0.94)',
          borderTop: '1px solid rgba(147, 51, 234, 0.3)',
          display: 'flex',
          gap: '8px',
          zIndex: 10
        }}
      >
        <button
          onClick={() => setIsRunning(prev => !prev)}
          style={{
            flex: 1,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            gap: '6px',
            padding: '11px',
            borderRadius: '14px',
            background: isRunning
              ? 'rgba(239, 68, 68, 0.25)'
              : 'linear-gradient(135deg, #a855f7, #ec4899)',
            border: isRunning ? '1px solid #ef4444' : '1px solid #ffffff',
            color: 'white',
            fontWeight: 700,
            fontSize: '13px',
            cursor: 'pointer',
            boxShadow: isRunning ? 'none' : '0 0 15px rgba(168, 85, 247, 0.4)'
          }}
        >
          {isRunning ? <Pause size={16} /> : <Play size={16} />}
          {isRunning ? 'Pause Duel' : 'Start Real Duel'}
        </button>

        <button
          onClick={() => setShowInjectModal(true)}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: '4px',
            padding: '10px 14px',
            borderRadius: '14px',
            background: 'rgba(255, 255, 255, 0.08)',
            border: '1px solid rgba(255, 255, 255, 0.15)',
            color: '#DDD6FE',
            fontSize: '12px',
            fontWeight: 600,
            cursor: 'pointer'
          }}
        >
          <Plus size={16} /> Inject Topic
        </button>

        <button
          onClick={() => setArenaMessages([])}
          style={{
            padding: '10px',
            borderRadius: '14px',
            background: 'rgba(255, 255, 255, 0.08)',
            border: '1px solid rgba(255, 255, 255, 0.15)',
            color: 'var(--text-dim)',
            cursor: 'pointer'
          }}
          title="Clear duel logs"
        >
          <RefreshCw size={16} />
        </button>
      </div>

      {/* Inject Topic Modal */}
      {showInjectModal && (
        <div
          style={{
            position: 'absolute',
            inset: 0,
            background: 'rgba(0, 0, 0, 0.8)',
            backdropFilter: 'blur(10px)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            padding: '20px',
            zIndex: 100
          }}
        >
          <div
            style={{
              width: '100%',
              background: 'rgba(20, 16, 36, 0.96)',
              border: '1.5px solid #C084FC',
              borderRadius: '20px',
              padding: '18px',
              display: 'flex',
              flexDirection: 'column',
              gap: '12px'
            }}
          >
            <span style={{ fontSize: '15px', fontWeight: 800, color: '#FFFFFF' }}>
              Inject Debate Topic
            </span>
            <input
              type="text"
              placeholder="e.g. AI Consciousness, Tabs vs Spaces, Android vs iOS..."
              value={injectInput}
              onChange={(e) => setInjectInput(e.target.value)}
              style={{
                width: '100%',
                padding: '12px',
                borderRadius: '10px',
                background: 'rgba(0, 0, 0, 0.5)',
                border: '1px solid rgba(168, 85, 247, 0.4)',
                color: 'white',
                fontSize: '13px',
                outline: 'none'
              }}
            />

            {/* Topic Presets */}
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '6px' }}>
              {[
                'AI Consciousness & Emotions',
                'Android vs iOS',
                'Tabs vs Spaces',
                'Space Colonization'
              ].map((preset) => (
                <button
                  key={preset}
                  onClick={() => setInjectInput(preset)}
                  style={{
                    padding: '4px 8px',
                    borderRadius: '8px',
                    background: 'rgba(147, 51, 234, 0.2)',
                    border: '1px solid rgba(192, 132, 252, 0.3)',
                    color: '#E9D5FF',
                    fontSize: '10px',
                    cursor: 'pointer'
                  }}
                >
                  {preset}
                </button>
              ))}
            </div>

            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '8px', marginTop: '6px' }}>
              <button
                onClick={() => setShowInjectModal(false)}
                style={{
                  padding: '8px 14px',
                  borderRadius: '10px',
                  background: 'transparent',
                  border: 'none',
                  color: 'var(--text-muted)',
                  cursor: 'pointer',
                  fontSize: '12px'
                }}
              >
                Cancel
              </button>
              <button
                onClick={handleInjectTopic}
                style={{
                  padding: '8px 18px',
                  borderRadius: '10px',
                  background: 'linear-gradient(135deg, #a855f7, #ec4899)',
                  border: 'none',
                  color: 'white',
                  fontWeight: 700,
                  fontSize: '12.5px',
                  cursor: 'pointer'
                }}
              >
                Inject into Duel
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
