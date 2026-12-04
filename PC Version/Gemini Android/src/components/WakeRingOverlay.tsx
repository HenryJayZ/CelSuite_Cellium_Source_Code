import React from 'react';

interface WakeRingOverlayProps {
  active: boolean;
}

export const WakeRingOverlay: React.FC<WakeRingOverlayProps> = ({ active }) => {
  if (!active) return null;

  return (
    <div
      style={{
        position: 'absolute',
        inset: 0,
        pointerEvents: 'none',
        zIndex: 999,
        borderRadius: 'inherit',
        overflow: 'hidden'
      }}
    >
      {/* Animated glowing border stroke */}
      <div
        style={{
          position: 'absolute',
          inset: '0px',
          borderRadius: 'inherit',
          boxShadow: `
            inset 0 0 15px rgba(168, 85, 247, 0.8),
            inset 0 0 30px rgba(6, 182, 212, 0.6),
            0 0 20px rgba(168, 85, 247, 0.9)
          `,
          animation: 'wakeRingPulse 1.8s infinite ease-in-out'
        }}
      />

      {/* Top glowing neon beam */}
      <div
        style={{
          position: 'absolute',
          top: 0,
          left: 0,
          right: 0,
          height: '4px',
          background: 'linear-gradient(90deg, transparent, #a855f7, #38bdf8, #ffffff, #a855f7, transparent)',
          boxShadow: '0 0 12px #38bdf8, 0 0 24px #a855f7',
          animation: 'wakeSweep 2s infinite linear'
        }}
      />

      <style>{`
        @keyframes wakeRingPulse {
          0%, 100% { opacity: 0.65; transform: scale(1); }
          50% { opacity: 1; transform: scale(1.002); }
        }
        @keyframes wakeSweep {
          0% { background-position: -200px 0; }
          100% { background-position: 400px 0; }
        }
      `}</style>
    </div>
  );
};
