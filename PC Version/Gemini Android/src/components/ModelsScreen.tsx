import React, { useState } from 'react';
import { ShieldCheck, HardDrive, Cpu, Zap, CheckCircle2, AlertTriangle, Layers } from 'lucide-react';
import { AntiCrashShieldState, ModelInfo } from '../types';

export const ModelsScreen: React.FC = () => {
  const [shieldState, setShieldState] = useState<AntiCrashShieldState>({
    layer1MmapNativeHeap: true,
    layer2ForegroundServiceLock: true,
    layer3ShizukuImmortalMode: true,
    shizukuAvailable: true,
    memoryUsedMb: 1140,
    memoryTotalMb: 4096
  });

  const [models, setModels] = useState<ModelInfo[]>([
    {
      id: 'm-qwen',
      name: 'Qwen2.5-0.5B-Instruct-Q4_K_M.gguf',
      size: '398 MB',
      type: 'gguf',
      loaded: true,
      contextWindow: 4096,
      mmapEnabled: true
    },
    {
      id: 'm-llama',
      name: 'Llama-3.2-1B-Instruct-Q4_K_M.gguf',
      size: '812 MB',
      type: 'gguf',
      loaded: false,
      contextWindow: 8192,
      mmapEnabled: true
    },
    {
      id: 'm-smollm',
      name: 'SmolLM2-360M-Instruct-Q4_K_M.gguf',
      size: '228 MB',
      type: 'gguf',
      loaded: false,
      contextWindow: 2048,
      mmapEnabled: true
    },
    {
      id: 'm-gemini-cloud',
      name: 'Gemini 3.8 Flash (Cloud / Wi-Fi Bridge)',
      size: 'Remote API',
      type: 'api',
      loaded: false,
      contextWindow: 128000,
      mmapEnabled: false
    }
  ]);

  const handleToggleModel = (id: string) => {
    setModels(prev =>
      prev.map(m => {
        if (m.id === id) {
          const nextLoaded = !m.loaded;
          return { ...m, loaded: nextLoaded };
        }
        // Single model loaded at a time to enforce low RAM budget!
        return { ...m, loaded: false };
      })
    );
  };

  const ramPercent = Math.round((shieldState.memoryUsedMb / shieldState.memoryTotalMb) * 100);

  return (
    <div
      style={{
        flex: 1,
        display: 'flex',
        flexDirection: 'column',
        height: '100%',
        overflowY: 'auto',
        padding: '14px',
        gap: '14px'
      }}
    >
      {/* RAM Safety Monitor */}
      <div
        style={{
          padding: '14px',
          borderRadius: '18px',
          background: 'rgba(26, 30, 48, 0.75)',
          border: '1px solid rgba(255, 255, 255, 0.08)',
          display: 'flex',
          flexDirection: 'column',
          gap: '10px'
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
            <Cpu size={18} color="var(--accent-purple)" />
            <span style={{ fontSize: '13px', fontWeight: 600 }}>Physical RAM Monitor</span>
          </div>
          <span style={{ fontSize: '11px', fontFamily: 'var(--font-mono)', color: 'var(--accent-cyan)' }}>
            {shieldState.memoryUsedMb}MB / {shieldState.memoryTotalMb}MB ({ramPercent}%)
          </span>
        </div>

        {/* Progress Bar */}
        <div
          style={{
            width: '100%',
            height: '8px',
            background: 'rgba(255, 255, 255, 0.06)',
            borderRadius: '4px',
            overflow: 'hidden'
          }}
        >
          <div
            style={{
              width: `${ramPercent}%`,
              height: '100%',
              background: ramPercent > 80
                ? '#ef4444'
                : 'linear-gradient(90deg, #06b6d4, #a855f7)',
              borderRadius: '4px',
              transition: 'width 0.4s ease'
            }}
          />
        </div>
        <div style={{ fontSize: '10.5px', color: 'var(--text-dim)' }}>
          Android OOM killer threshold: 85% • Low memory headroom safely guaranteed
        </div>
      </div>

      {/* 3-Layer Anti-Crash Memory Shield */}
      <div
        style={{
          padding: '14px',
          borderRadius: '18px',
          background: 'rgba(26, 30, 48, 0.75)',
          border: '1px solid rgba(168, 85, 247, 0.3)',
          display: 'flex',
          flexDirection: 'column',
          gap: '12px'
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
          <ShieldCheck size={18} color="var(--accent-purple)" />
          <span style={{ fontSize: '13px', fontWeight: 700 }}>3-Layer Anti-Crash Shield</span>
        </div>

        {/* Layer 1 */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            padding: '8px 10px',
            borderRadius: '12px',
            background: 'rgba(255, 255, 255, 0.03)'
          }}
        >
          <div style={{ display: 'flex', flexDirection: 'column' }}>
            <span style={{ fontSize: '12px', fontWeight: 600 }}>Layer 1: Native Heap + mmap</span>
            <span style={{ fontSize: '10px', color: 'var(--text-dim)' }}>
              Bypasses 512MB Java ceiling via C++ llama.cpp streaming
            </span>
          </div>
          <input
            type="checkbox"
            checked={shieldState.layer1MmapNativeHeap}
            onChange={(e) => setShieldState(prev => ({ ...prev, layer1MmapNativeHeap: e.target.checked }))}
            style={{ accentColor: 'var(--accent-purple)', width: '16px', height: '16px' }}
          />
        </div>

        {/* Layer 2 */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            padding: '8px 10px',
            borderRadius: '12px',
            background: 'rgba(255, 255, 255, 0.03)'
          }}
        >
          <div style={{ display: 'flex', flexDirection: 'column' }}>
            <span style={{ fontSize: '12px', fontWeight: 600 }}>Layer 2: Foreground Service Lock</span>
            <span style={{ fontSize: '10px', color: 'var(--text-dim)' }}>
              Sets oom_score_adj to 0 with CPU WakeLock notification
            </span>
          </div>
          <input
            type="checkbox"
            checked={shieldState.layer2ForegroundServiceLock}
            onChange={(e) => setShieldState(prev => ({ ...prev, layer2ForegroundServiceLock: e.target.checked }))}
            style={{ accentColor: 'var(--accent-purple)', width: '16px', height: '16px' }}
          />
        </div>

        {/* Layer 3 */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            padding: '8px 10px',
            borderRadius: '12px',
            background: 'rgba(255, 255, 255, 0.03)'
          }}
        >
          <div style={{ display: 'flex', flexDirection: 'column' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
              <span style={{ fontSize: '12px', fontWeight: 600 }}>Layer 3: Shizuku Immortal Mode</span>
              <span style={{ fontSize: '9px', background: '#22c55e', color: 'black', padding: '1px 4px', borderRadius: '4px', fontWeight: 700 }}>
                ACTIVE
              </span>
            </div>
            <span style={{ fontSize: '10px', color: 'var(--text-dim)' }}>
              Disables Android Phantom Process Killer via privileged ADB binder
            </span>
          </div>
          <input
            type="checkbox"
            checked={shieldState.layer3ShizukuImmortalMode}
            onChange={(e) => setShieldState(prev => ({ ...prev, layer3ShizukuImmortalMode: e.target.checked }))}
            style={{ accentColor: 'var(--accent-purple)', width: '16px', height: '16px' }}
          />
        </div>
      </div>

      {/* Model Catalog */}
      <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <span style={{ fontSize: '13px', fontWeight: 700 }}>Local .GGUF Brains</span>
          <span style={{ fontSize: '11px', color: 'var(--accent-purple)', cursor: 'pointer' }}>+ Mount Model</span>
        </div>

        {models.map(model => (
          <div
            key={model.id}
            style={{
              padding: '12px',
              borderRadius: '14px',
              background: model.loaded ? 'rgba(168, 85, 247, 0.15)' : 'rgba(255, 255, 255, 0.03)',
              border: model.loaded ? '1px solid var(--accent-purple)' : '1px solid rgba(255, 255, 255, 0.06)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              transition: 'all 0.2s ease'
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: '10px', overflow: 'hidden' }}>
              <HardDrive size={18} color={model.loaded ? 'var(--accent-purple)' : 'var(--text-dim)'} />
              <div style={{ display: 'flex', flexDirection: 'column', overflow: 'hidden' }}>
                <span style={{ fontSize: '12.5px', fontWeight: 600, textOverflow: 'ellipsis', overflow: 'hidden', whiteSpace: 'nowrap' }}>
                  {model.name}
                </span>
                <span style={{ fontSize: '10px', color: 'var(--text-muted)' }}>
                  {model.size} • Context: {model.contextWindow.toLocaleString()} tokens
                </span>
              </div>
            </div>

            <button
              onClick={() => handleToggleModel(model.id)}
              style={{
                padding: '6px 12px',
                borderRadius: '8px',
                background: model.loaded ? 'var(--accent-purple)' : 'rgba(255, 255, 255, 0.08)',
                border: 'none',
                color: 'white',
                fontSize: '11px',
                fontWeight: 600,
                cursor: 'pointer'
              }}
            >
              {model.loaded ? 'Active' : 'Load'}
            </button>
          </div>
        ))}
      </div>
    </div>
  );
};
