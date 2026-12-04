import React, { useState, useRef, useEffect } from 'react';
import { Send, Mic, Paperclip, Image as ImageIcon, Edit2, Check, X, Menu, Sparkles, ChevronDown, Square } from 'lucide-react';
import { Message, Persona } from '../types';
import { InferenceEngine } from '../bridges/nativeBridges';
import { celSoundEngine } from '../services/soundEngine';
import { AnimatedFaceOrb } from './AnimatedFaceOrb';
import { ModelSelectorModal, AVAILABLE_MODELS, ModelOption } from './ModelSelectorModal';
import defaultAvatarUrl from '../assets/user_avatar.png';

interface ChatScreenProps {
  onMoodDetected: (mood: string) => void;
  openInlineEditorOnMount?: boolean;
  onOpenSessionsDrawer?: () => void;
  onOpenEmojiPicker?: () => void;
  freezeTimeMs?: number | null;
  userName?: string;
  userAvatar?: string | null;
  activePersona?: Persona;
}

export const ChatScreen: React.FC<ChatScreenProps> = ({
  onMoodDetected,
  openInlineEditorOnMount = false,
  onOpenSessionsDrawer,
  onOpenEmojiPicker,
  freezeTimeMs = null,
  userName = 'Henry',
  userAvatar = null,
  activePersona
}) => {
  const [messages, setMessages] = useState<Message[]>(() => {
    try {
      const saved = localStorage.getItem('cellium_chat_history');
      if (saved) return JSON.parse(saved);
    } catch (e) {}
    return [];
  });

  const [input, setInput] = useState('');
  const [isGenerating, setIsGenerating] = useState(false);
  const [attachedImage, setAttachedImage] = useState<string | null>(null);
  const [isListening, setIsListening] = useState(false);
  const [editingMessageId, setEditingMessageId] = useState<string | null>(null);
  const [editContent, setEditContent] = useState('');
  const [currentOrbMood, setCurrentOrbMood] = useState('happy');

  // Model & Thinking settings
  const [selectedModel, setSelectedModel] = useState<ModelOption>(AVAILABLE_MODELS[0]);
  const [isModelSelectorOpen, setIsModelSelectorOpen] = useState(false);
  const [thinkingLevel, setThinkingLevel] = useState<'Auto' | 'High' | 'Low' | 'Off'>('Auto');

  const scrollRef = useRef<HTMLDivElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const recognitionRef = useRef<any>(null);

  // Save messages to localStorage
  useEffect(() => {
    try {
      localStorage.setItem('cellium_chat_history', JSON.stringify(messages));
    } catch (e) {}
  }, [messages]);

  // Handle openInlineEditorOnMount parameter
  useEffect(() => {
    if (openInlineEditorOnMount) {
      if (messages.length === 0) {
        const sampleMsg: Message = {
          id: 'sample-ai',
          role: 'assistant',
          content: `Hey ${userName}! ✨ I'm Cel! Every pixel of my 3D orb is rendered at 60 FPS over our purple woven wallpaper.`,
          timestamp: Date.now() - 30000,
          mood: 'smug'
        };
        setMessages([sampleMsg]);
        setEditingMessageId(sampleMsg.id);
        setEditContent(sampleMsg.content);
      } else {
        const lastAi = [...messages].reverse().find(m => m.role === 'assistant');
        if (lastAi) {
          setEditingMessageId(lastAi.id);
          setEditContent(lastAi.content);
        }
      }
    }
  }, [openInlineEditorOnMount, userName]);

  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [messages]);

  // Native Image File Picker
  const handleFileSelect = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) {
      const reader = new FileReader();
      reader.onload = () => {
        setAttachedImage(reader.result as string);
      };
      reader.readAsDataURL(file);
    }
    // Reset file input so selecting same file again fires event
    e.target.value = '';
  };

  // Web Speech API Voice Typing
  const handleToggleVoice = () => {
    const SpeechRecognition = (window as any).SpeechRecognition || (window as any).webkitSpeechRecognition;
    if (!SpeechRecognition) {
      // Fallback if browser/platform lacks WebSpeech
      setInput("Hey Cel, write a poem about Cellium!");
      return;
    }

    if (isListening) {
      recognitionRef.current?.stop();
      setIsListening(false);
      return;
    }

    try {
      const rec = new SpeechRecognition();
      recognitionRef.current = rec;
      rec.continuous = false;
      rec.interimResults = true;
      rec.lang = 'en-US';

      rec.onstart = () => setIsListening(true);
      rec.onresult = (event: any) => {
        const transcript = Array.from(event.results)
          .map((r: any) => r[0].transcript)
          .join('');
        setInput(transcript);
      };
      rec.onerror = (e: any) => {
        console.warn('SpeechRecognition error:', e);
        setIsListening(false);
      };
      rec.onend = () => setIsListening(false);
      rec.start();
    } catch (err) {
      console.warn('SpeechRecognition start failed:', err);
      setIsListening(false);
    }
  };

  // Toggle Thinking Level
  const handleCycleThinking = () => {
    const levels: Array<'Auto' | 'High' | 'Low' | 'Off'> = ['Auto', 'High', 'Low', 'Off'];
    const nextIdx = (levels.indexOf(thinkingLevel) + 1) % levels.length;
    setThinkingLevel(levels[nextIdx]);
  };

  // Real AI Send Handler
  const handleSend = async (forcedText?: string) => {
    const textToSend = forcedText !== undefined ? forcedText : input.trim();
    if ((!textToSend && !attachedImage) || isGenerating) return;

    const userMessage: Message = {
      id: `u-${Date.now()}`,
      role: 'user',
      content: textToSend,
      timestamp: Date.now(),
      image: attachedImage || undefined
    };

    setMessages(prev => [...prev, userMessage]);
    setInput('');
    const currentAttachment = attachedImage;
    setAttachedImage(null);
    setIsGenerating(true);

    const assistantMsgId = `a-${Date.now()}`;
    const initialAssistantMsg: Message = {
      id: assistantMsgId,
      role: 'assistant',
      content: '',
      timestamp: Date.now()
    };

    setMessages(prev => [...prev, initialAssistantMsg]);

    let rawAccumulated = '';
    let cleanAccumulated = '';

    try {
      const result = await InferenceEngine.generateReply({
        prompt: textToSend,
        image: currentAttachment,
        modelId: selectedModel.id,
        persona: activePersona,
        userName,
        history: messages.slice(-6).map(m => ({ role: m.role as 'user' | 'assistant', content: m.content })),
        onToken: (token) => {
          rawAccumulated += token;
          celSoundEngine.playChirp(token);

          // Parse and strip the `mood: <key>` header
          const moodMatch = rawAccumulated.match(/^mood:\s*([a-zA-Z0-9_-]+)\s*/i);
          if (moodMatch) {
            const detectedMood = moodMatch[1].toLowerCase();
            onMoodDetected(detectedMood);
            setCurrentOrbMood(detectedMood);
            cleanAccumulated = rawAccumulated.replace(/^mood:\s*[a-zA-Z0-9_-]+\s*/i, '');
          } else {
            cleanAccumulated = rawAccumulated;
          }

          setMessages(prev =>
            prev.map(m => m.id === assistantMsgId ? { ...m, content: cleanAccumulated } : m)
          );
        }
      });

      if (result.detectedMood) {
        onMoodDetected(result.detectedMood);
        setCurrentOrbMood(result.detectedMood);
      }
    } catch (err) {
      console.error('Inference error:', err);
      setMessages(prev =>
        prev.map(m => m.id === assistantMsgId ? {
          ...m,
          content: `Oops! Encountered an error calling ${selectedModel.name}. Check your API keys in Settings!`
        } : m)
      );
    } finally {
      setIsGenerating(false);
    }
  };

  const handleStop = () => {
    InferenceEngine.stop();
    setIsGenerating(false);
  };

  const handleStartEdit = (msg: Message) => {
    setEditingMessageId(msg.id);
    setEditContent(msg.content);
  };

  const handleSaveEdit = (msgId: string) => {
    setMessages(prev =>
      prev.map(m => m.id === msgId ? { ...m, content: editContent } : m)
    );
    setEditingMessageId(null);
  };

  const handleChipClick = (prompt: string) => {
    setInput(prompt);
  };

  const currentDisplayAvatar = userAvatar || defaultAvatarUrl;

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
      {/* Hidden File Picker Input */}
      <input
        type="file"
        accept="image/*"
        ref={fileInputRef}
        onChange={handleFileSelect}
        style={{ display: 'none' }}
      />

      {/* Model Selector Sheet */}
      <ModelSelectorModal
        isOpen={isModelSelectorOpen}
        onClose={() => setIsModelSelectorOpen(false)}
        selectedModelId={selectedModel.id}
        onSelectModel={(m) => setSelectedModel(m)}
      />

      {/* ── Top Bar ── */}
      <div
        style={{
          margin: '8px 10px 4px 10px',
          height: '46px',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          padding: '0 8px',
          background: 'rgba(14, 10, 24, 0.88)',
          backdropFilter: 'blur(20px)',
          border: '1.5px solid rgba(147, 51, 234, 0.35)',
          borderRadius: '16px',
          boxShadow: '0 4px 15px rgba(0, 0, 0, 0.4)',
          zIndex: 10
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
          {onOpenSessionsDrawer && (
            <button
              onClick={onOpenSessionsDrawer}
              style={{
                background: 'transparent',
                border: 'none',
                color: '#ffffff',
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                padding: '4px'
              }}
              title="Open Navigation Drawer"
            >
              <Menu size={20} />
            </button>
          )}

          {/* Model Selector Pill (Interactive Button!) */}
          <button
            onClick={() => setIsModelSelectorOpen(true)}
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '4px',
              padding: '4px 8px',
              borderRadius: '10px',
              background: 'rgba(14, 10, 24, 0.85)',
              border: '1.5px solid #9333EA',
              color: '#F8F4FF',
              fontSize: '11px',
              fontWeight: 600,
              maxWidth: '140px',
              overflow: 'hidden',
              whiteSpace: 'nowrap',
              textOverflow: 'ellipsis',
              cursor: 'pointer'
            }}
          >
            <span style={{ color: '#FACC15' }}>{selectedModel.icon}</span>
            <span>{selectedModel.name}</span>
            <ChevronDown size={11} color="#C084FC" />
          </button>

          {/* Thinking Level Pill (Interactive Toggle!) */}
          <button
            onClick={handleCycleThinking}
            title="Toggle Thinking Level (Auto / High / Low / Off)"
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '3px',
              padding: '4px 6px',
              borderRadius: '10px',
              background: 'rgba(14, 10, 24, 0.85)',
              border: '1.5px solid rgba(147, 51, 234, 0.4)',
              color: '#F0E6FF',
              fontSize: '11px',
              cursor: 'pointer'
            }}
          >
            <span style={{ color: '#C084FC' }}>✦</span>
            <span>{thinkingLevel}</span>
          </button>
        </div>

        {/* Status indicator */}
        <div style={{ display: 'flex', alignItems: 'center', gap: '5px' }}>
          <span
            style={{
              width: '7px',
              height: '7px',
              borderRadius: '50%',
              backgroundColor: isGenerating ? '#ec4899' : '#38bdf8',
              boxShadow: isGenerating ? '0 0 10px #ec4899' : '0 0 8px #38bdf8'
            }}
          />
          <span style={{ fontSize: '10px', color: '#c9b8e8', fontWeight: 600 }}>
            {isGenerating ? 'Thinking' : 'Ready'}
          </span>
        </div>
      </div>

      {/* ── Main View (Welcome View with Cel Orb OR Message Timeline) ── */}
      {messages.length === 0 ? (
        <div
          style={{
            flex: 1,
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            justifyContent: 'center',
            padding: '10px',
            position: 'relative',
            zIndex: 5
          }}
        >
          {/* 3D Glossy Animated Face Orb */}
          <div style={{ marginBottom: '16px' }}>
            <AnimatedFaceOrb
              size={135}
              mood={currentOrbMood}
              freezeTimeMs={freezeTimeMs}
              onClick={() => {
                const moods = ['happy', 'smug', 'curious', 'wink', 'surprised', 'flustered', 'angry', 'love', 'sassy'];
                const next = moods[(moods.indexOf(currentOrbMood) + 1) % moods.length];
                setCurrentOrbMood(next);
                onMoodDetected(next);
              }}
            />
          </div>

          {/* Welcome User Text */}
          <div style={{ textAlign: 'center', marginBottom: '8px' }}>
            <div style={{ fontSize: '16px', fontWeight: 800, color: '#FFFFFF' }}>
              Welcome back, {userName}! ✨
            </div>
            <div style={{ fontSize: '11.5px', color: '#C084FC', marginTop: '2px' }}>
              Companion: {activePersona?.name || 'Celeste'} • {selectedModel.name}
            </div>
          </div>

          {/* Suggestion Chips */}
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(2, 1fr)',
              gap: '8px',
              width: '100%',
              maxWidth: '320px',
              marginTop: '6px'
            }}
          >
            <button
              className="cellium-chip"
              onClick={() => handleChipClick('🎨 Generate an image of ')}
            >
              <span>🎨</span> Generate an image
            </button>
            <button
              className="cellium-chip"
              onClick={() => handleChipClick('💻 Help me debug this code:\n\n')}
            >
              <span>💻</span> Debug my code
            </button>
            <button
              className="cellium-chip"
              onClick={() => handleChipClick("🧠 Explain this like I'm 5: ")}
            >
              <span>🧠</span> Explain a concept
            </button>
            <button
              className="cellium-chip"
              onClick={() => handleChipClick('📝 Write a creative poem about ')}
            >
              <span>📝</span> Write something
            </button>
          </div>
        </div>
      ) : (
        /* Messages Scroll Area */
        <div
          ref={scrollRef}
          style={{
            flex: 1,
            overflowY: 'auto',
            padding: '12px',
            display: 'flex',
            flexDirection: 'column',
            gap: '12px',
            zIndex: 5
          }}
        >
          {messages.map((msg) => {
            const isUser = msg.role === 'user';
            const isEditing = editingMessageId === msg.id;

            return (
              <div
                key={msg.id}
                style={{
                  alignSelf: isUser ? 'flex-end' : 'flex-start',
                  maxWidth: '88%',
                  display: 'flex',
                  alignItems: 'flex-end',
                  gap: '6px'
                }}
              >
                {!isUser && (
                  <div
                    style={{
                      width: '26px',
                      height: '26px',
                      borderRadius: '50%',
                      background: 'linear-gradient(135deg, #a855f7, #ec4899)',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      fontSize: '12px',
                      flexShrink: 0,
                      marginBottom: '2px',
                      boxShadow: '0 0 8px rgba(168, 85, 247, 0.4)'
                    }}
                  >
                    🌀
                  </div>
                )}

                <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                  {msg.image && (
                    <img
                      src={msg.image}
                      alt="Attachment"
                      style={{
                        maxWidth: '100%',
                        maxHeight: '180px',
                        borderRadius: '14px',
                        border: '1px solid rgba(255, 255, 255, 0.1)',
                        marginBottom: '4px',
                        objectFit: 'cover'
                      }}
                    />
                  )}

                  <div
                    style={{
                      position: 'relative',
                      padding: '10px 14px',
                      borderRadius: isUser ? '18px 18px 4px 18px' : '18px 18px 18px 4px',
                      background: isUser
                        ? 'linear-gradient(135deg, rgba(168, 85, 247, 0.45), rgba(126, 34, 206, 0.55))'
                        : 'rgba(22, 16, 38, 0.85)',
                      backdropFilter: 'blur(20px)',
                      border: isUser
                        ? '1px solid rgba(192, 132, 252, 0.55)'
                        : '1px solid rgba(147, 51, 234, 0.35)',
                      boxShadow: '0 4px 14px rgba(0, 0, 0, 0.35)'
                    }}
                  >
                    {isEditing ? (
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                        <span style={{ fontSize: '10px', color: 'var(--accent-cyan)', fontWeight: 700 }}>
                          ⚡ REWRITING AI CONTEXT (GASLIGHTING)
                        </span>
                        <textarea
                          value={editContent}
                          onChange={(e) => setEditContent(e.target.value)}
                          style={{
                            width: '100%',
                            minHeight: '65px',
                            background: 'rgba(0, 0, 0, 0.5)',
                            border: '1px solid #9333EA',
                            borderRadius: '8px',
                            color: '#ffffff',
                            padding: '8px',
                            fontSize: '13px',
                            fontFamily: 'inherit',
                            resize: 'none'
                          }}
                        />
                        <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '6px' }}>
                          <button
                            onClick={() => setEditingMessageId(null)}
                            style={{
                              background: 'rgba(255, 255, 255, 0.08)',
                              border: 'none',
                              color: 'var(--text-muted)',
                              padding: '4px 8px',
                              borderRadius: '6px',
                              fontSize: '11px',
                              cursor: 'pointer'
                            }}
                          >
                            <X size={12} />
                          </button>
                          <button
                            onClick={() => handleSaveEdit(msg.id)}
                            style={{
                              background: '#9333EA',
                              border: 'none',
                              color: 'white',
                              padding: '4px 10px',
                              borderRadius: '6px',
                              fontSize: '11px',
                              fontWeight: 700,
                              cursor: 'pointer',
                              display: 'flex',
                              alignItems: 'center',
                              gap: '4px'
                            }}
                          >
                            <Check size={12} /> Save
                          </button>
                        </div>
                      </div>
                    ) : (
                      <>
                        <p style={{ fontSize: '13.5px', lineHeight: 1.45, wordBreak: 'break-word', color: '#F8F4FF', whiteSpace: 'pre-wrap' }}>
                          {msg.content}
                        </p>
                        {!isUser && (
                          <button
                            onClick={() => handleStartEdit(msg)}
                            title="Edit message to gaslight memory"
                            style={{
                              position: 'absolute',
                              top: '6px',
                              right: '6px',
                              background: 'transparent',
                              border: 'none',
                              color: 'var(--text-dim)',
                              cursor: 'pointer',
                              padding: '2px',
                              opacity: 0.6
                            }}
                          >
                            <Edit2 size={12} />
                          </button>
                        )}
                      </>
                    )}
                  </div>
                </div>

                {isUser && (
                  <img
                    src={currentDisplayAvatar}
                    alt={userName}
                    style={{
                      width: '26px',
                      height: '26px',
                      borderRadius: '50%',
                      border: '1.5px solid #C084FC',
                      objectFit: 'cover',
                      flexShrink: 0,
                      marginBottom: '2px'
                    }}
                  />
                )}
              </div>
            );
          })}
        </div>
      )}

      {/* ── Telegram-Style Bottom Input Dock ── */}
      <div style={{ padding: '6px 10px 10px 10px', zIndex: 10 }}>
        {attachedImage && (
          <div
            style={{
              padding: '6px 12px',
              background: 'rgba(14, 10, 24, 0.9)',
              borderRadius: '12px',
              display: 'flex',
              alignItems: 'center',
              gap: '8px',
              border: '1px solid rgba(147, 51, 234, 0.4)',
              marginBottom: '6px'
            }}
          >
            <img
              src={attachedImage}
              alt="Preview"
              style={{ width: '32px', height: '32px', borderRadius: '6px', objectFit: 'cover' }}
            />
            <span style={{ fontSize: '11px', color: '#c9b8e8', flex: 1 }}>Image attached</span>
            <button
              onClick={() => setAttachedImage(null)}
              style={{ background: 'transparent', border: 'none', color: 'var(--text-dim)', cursor: 'pointer' }}
            >
              <X size={14} />
            </button>
          </div>
        )}

        <div
          className="input-dock"
          style={{
            display: 'flex',
            alignItems: 'center',
            padding: '4px 6px 4px 10px',
            gap: '8px'
          }}
        >
          {/* Paperclip Attach (Opens Real Android Photo Picker!) */}
          <button
            onClick={() => fileInputRef.current?.click()}
            title="Attach image from device"
            style={{
              background: 'transparent',
              border: 'none',
              color: '#c9b8e8',
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              padding: '4px'
            }}
          >
            <Paperclip size={18} />
          </button>

          {/* User Avatar Circle Icon (Shows friend's custom photo!) */}
          <img
            src={currentDisplayAvatar}
            alt={userName}
            title={`Logged in as ${userName}`}
            style={{
              width: '24px',
              height: '24px',
              borderRadius: '50%',
              border: '1px solid rgba(192, 132, 252, 0.5)',
              objectFit: 'cover'
            }}
          />

          {/* Image Icon (Opens Real Android Photo Picker!) */}
          <button
            onClick={() => fileInputRef.current?.click()}
            title="Upload image"
            style={{
              background: 'transparent',
              border: 'none',
              color: '#c9b8e8',
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              padding: '4px'
            }}
          >
            <ImageIcon size={18} />
          </button>

          {/* Text Input */}
          <input
            type="text"
            placeholder={isListening ? "Listening with speech recognizer..." : `Message Cel as ${userName}...`}
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={(e) => e.key === 'Enter' && handleSend()}
            style={{
              flex: 1,
              background: 'transparent',
              border: 'none',
              color: '#F8F4FF',
              fontSize: '13.5px',
              outline: 'none',
              height: '38px'
            }}
          />

          {/* Microphone Button (Speech Recognition!) */}
          <button
            onClick={handleToggleVoice}
            title={isListening ? "Stop listening" : "Start voice typing"}
            style={{
              width: '32px',
              height: '32px',
              borderRadius: '50%',
              background: isListening ? '#ec4899' : 'rgba(255, 255, 255, 0.06)',
              border: 'none',
              color: isListening ? '#ffffff' : '#c9b8e8',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              cursor: 'pointer',
              transition: 'all 0.2s ease',
              boxShadow: isListening ? '0 0 12px #ec4899' : 'none'
            }}
          >
            <Mic size={17} />
          </button>

          {/* Send / Stop Button */}
          {isGenerating ? (
            <button
              onClick={handleStop}
              title="Stop generation"
              style={{
                width: '36px',
                height: '36px',
                borderRadius: '50%',
                background: '#ef4444',
                border: 'none',
                color: '#ffffff',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                cursor: 'pointer',
                boxShadow: '0 0 14px rgba(239, 68, 68, 0.65)'
              }}
            >
              <Square size={14} fill="#ffffff" />
            </button>
          ) : (
            <button
              onClick={() => handleSend()}
              disabled={!input.trim() && !attachedImage}
              style={{
                width: '36px',
                height: '36px',
                borderRadius: '50%',
                background: input.trim() || attachedImage
                  ? 'linear-gradient(135deg, #a855f7, #7e22ce)'
                  : 'linear-gradient(135deg, #9333ea, #7e22ce)',
                border: 'none',
                color: '#ffffff',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                cursor: 'pointer',
                boxShadow: '0 0 14px rgba(147, 51, 234, 0.65)',
                transition: 'all 0.2s ease',
                opacity: (!input.trim() && !attachedImage) ? 0.6 : 1
              }}
            >
              <Send size={16} />
            </button>
          )}
        </div>
      </div>
    </div>
  );
};
