import React, { useEffect, useRef, useState } from 'react';
import faceMoodsRaw from '../assets/face_moods.json';
import { FaceMoodsMap, PointTuple } from '../types';

const faceMoods = faceMoodsRaw as unknown as FaceMoodsMap;

interface PixelFaceCanvasProps {
  currentMood: string;
  onMoodChange?: (newMood: string) => void;
  freezeTimeMs?: number | null;
  collapsed?: boolean;
  onToggleCollapse?: () => void;
}

interface AnimatedDot {
  bx: number;
  by: number;
  cx: number;
  cy: number;
  tx: number;
  ty: number;
  kind: string;
  isLeft: boolean;
  phase: number;
}

export const PixelFaceCanvas: React.FC<PixelFaceCanvasProps> = ({
  currentMood,
  onMoodChange,
  freezeTimeMs = null,
  collapsed = false,
  onToggleCollapse
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const dotsRef = useRef<AnimatedDot[]>([]);
  const animFrameRef = useRef<number | null>(null);
  const [activeMoodKey, setActiveMoodKey] = useState<string>(currentMood.toLowerCase());
  const blinkStateRef = useRef<{ isBlinking: boolean; nextBlinkTime: number; blinkProgress: number }>({
    isBlinking: false,
    nextBlinkTime: 3000,
    blinkProgress: 0
  });

  // Canonical coordinate bounds in Cellium (600x400)
  const CANONICAL_W = 600;
  const CANONICAL_H = 400;

  // Sync mood change
  useEffect(() => {
    const normalized = currentMood.toLowerCase().replace(/[\s-]/g, '_');
    const moodKey = faceMoods[normalized] ? normalized : 'happy';
    setActiveMoodKey(moodKey);

    const targetData = faceMoods[moodKey] || faceMoods['happy'];
    const pts: PointTuple[] = targetData?.points || [];

    // Reconcile dots with target points
    const currentDots = dotsRef.current;
    const newDots: AnimatedDot[] = [];

    for (let i = 0; i < pts.length; i++) {
      const [tx, ty, kind, isLeft] = pts[i];
      if (i < currentDots.length) {
        // Transition existing dot
        newDots.push({
          bx: tx,
          by: ty,
          cx: currentDots[i].cx,
          cy: currentDots[i].cy,
          tx: tx,
          ty: ty,
          kind: kind,
          isLeft: Boolean(isLeft),
          phase: currentDots[i].phase
        });
      } else {
        // Spawn new dot
        newDots.push({
          bx: tx,
          by: ty,
          cx: tx + (Math.random() - 0.5) * 20,
          cy: ty + (Math.random() - 0.5) * 20,
          tx: tx,
          ty: ty,
          kind: kind,
          isLeft: Boolean(isLeft),
          phase: Math.random() * Math.PI * 2
        });
      }
    }
    dotsRef.current = newDots;
  }, [currentMood]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d', { alpha: true });
    if (!ctx) return;

    let isRunning = true;
    let startTime = performance.now();

    const renderFrame = (timestamp: number) => {
      if (!isRunning) return;

      const clockMs = freezeTimeMs !== null ? freezeTimeMs : (timestamp - startTime);

      // Handle dynamic canvas resolution (retina crisp)
      const dpr = window.devicePixelRatio || 1;
      const displayW = canvas.clientWidth || 360;
      const displayH = canvas.clientHeight || (collapsed ? 60 : 150);

      if (canvas.width !== displayW * dpr || canvas.height !== displayH * dpr) {
        canvas.width = displayW * dpr;
        canvas.height = displayH * dpr;
      }

      ctx.save();
      ctx.scale(dpr, dpr);
      ctx.clearRect(0, 0, displayW, displayH);

      // Draw subtle ambient glow behind the face
      const grad = ctx.createRadialGradient(
        displayW / 2, displayH / 2, 10,
        displayW / 2, displayH / 2, displayH * 0.8
      );
      grad.addColorStop(0, 'rgba(168, 85, 247, 0.12)');
      grad.addColorStop(1, 'transparent');
      ctx.fillStyle = grad;
      ctx.fillRect(0, 0, displayW, displayH);

      // Calculate scale to fit 600x400 space into display canvas
      const scale = Math.min((displayW * 0.85) / CANONICAL_W, (displayH * 0.85) / CANONICAL_H);
      const offsetX = (displayW - CANONICAL_W * scale) / 2;
      const offsetY = (displayH - CANONICAL_H * scale) / 2;

      // Organic breathing float
      const breathY = Math.sin(clockMs * 0.003) * 4;

      // Eye Blinking logic
      const blink = blinkStateRef.current;
      if (freezeTimeMs === null) {
        if (!blink.isBlinking && clockMs > blink.nextBlinkTime) {
          blink.isBlinking = true;
          blink.blinkProgress = 0;
        }
        if (blink.isBlinking) {
          blink.blinkProgress += 0.18;
          if (blink.blinkProgress >= 1) {
            blink.isBlinking = false;
            blink.nextBlinkTime = clockMs + 2500 + Math.random() * 3000;
          }
        }
      }

      const blinkDip = blink.isBlinking
        ? Math.sin(blink.blinkProgress * Math.PI) * 12
        : 0;

      // Render dots
      const dots = dotsRef.current;
      const dotCount = dots.length;

      // Set dot styling
      ctx.fillStyle = '#f8fafc';
      ctx.shadowColor = '#c084fc';
      ctx.shadowBlur = 8;

      const lerpSpeed = 0.15;
      const amplitude = collapsed ? 1.0 : 2.4;

      for (let i = 0; i < dotCount; i++) {
        const dot = dots[i];

        // Smooth position lerp towards target
        dot.cx += (dot.tx - dot.cx) * lerpSpeed;
        dot.cy += (dot.ty - dot.cy) * lerpSpeed;

        // Smooth organic wiggle formula
        const wiggleX = Math.sin((clockMs * 0.005) + i * 0.7 + dot.phase) * amplitude;
        const wiggleY = Math.cos((clockMs * 0.004) + i * 1.1 + dot.phase) * amplitude;

        // Apply blink dip if dot is an eye point
        const isEye = dot.kind === 'eyelid' || dot.kind === 'eye' || dot.kind === 'stem';
        const blinkOffset = isEye ? blinkDip : 0;

        const screenX = offsetX + (dot.cx + wiggleX) * scale;
        const screenY = offsetY + (dot.cy + wiggleY + blinkOffset) * scale + breathY;

        // Draw dot
        const dotRadius = collapsed ? 1.6 : 2.2;
        ctx.beginPath();
        ctx.arc(screenX, screenY, dotRadius, 0, Math.PI * 2);
        ctx.fill();
      }

      ctx.restore();

      if (freezeTimeMs === null) {
        animFrameRef.current = requestAnimationFrame(renderFrame);
      }
    };

    if (freezeTimeMs !== null) {
      renderFrame(freezeTimeMs);
    } else {
      animFrameRef.current = requestAnimationFrame(renderFrame);
    }

    return () => {
      isRunning = false;
      if (animFrameRef.current) {
        cancelAnimationFrame(animFrameRef.current);
      }
    };
  }, [activeMoodKey, freezeTimeMs, collapsed]);

  // Click on canvas cycles mood
  const handleCanvasClick = () => {
    const moodsList = Object.keys(faceMoods);
    if (moodsList.length === 0) return;
    const currentIndex = moodsList.indexOf(activeMoodKey);
    const nextIndex = (currentIndex + 1) % moodsList.length;
    const nextMood = moodsList[nextIndex];
    if (onMoodChange) {
      onMoodChange(nextMood);
    }
  };

  return (
    <div
      style={{
        width: '100%',
        height: collapsed ? '60px' : '150px',
        position: 'relative',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        background: 'rgba(15, 17, 28, 0.75)',
        borderBottom: '1px solid rgba(255, 255, 255, 0.08)',
        transition: 'height 0.3s ease',
        cursor: 'pointer',
        overflow: 'hidden'
      }}
      onClick={handleCanvasClick}
      title="Click face to cycle mood expression"
    >
      <canvas
        ref={canvasRef}
        style={{
          width: '100%',
          height: '100%',
          display: 'block'
        }}
      />
      {/* Mood tag badge */}
      <div
        style={{
          position: 'absolute',
          bottom: '6px',
          right: '10px',
          display: 'flex',
          alignItems: 'center',
          gap: '6px',
          padding: '2px 8px',
          borderRadius: '12px',
          background: 'rgba(0, 0, 0, 0.5)',
          border: '1px solid rgba(168, 85, 247, 0.3)',
          fontSize: '10px',
          fontFamily: 'var(--font-mono)',
          color: 'var(--accent-purple)'
        }}
      >
        <span
          style={{
            width: '6px',
            height: '6px',
            borderRadius: '50%',
            backgroundColor: '#22c55e',
            boxShadow: '0 0 6px #22c55e'
          }}
        />
        {activeMoodKey.toUpperCase()}
      </div>

      {/* Collapse/Expand Toggle */}
      {onToggleCollapse && (
        <button
          onClick={(e) => {
            e.stopPropagation();
            onToggleCollapse();
          }}
          style={{
            position: 'absolute',
            top: '6px',
            right: '10px',
            background: 'rgba(255, 255, 255, 0.08)',
            border: 'none',
            color: 'var(--text-muted)',
            borderRadius: '6px',
            padding: '2px 6px',
            fontSize: '11px',
            cursor: 'pointer'
          }}
        >
          {collapsed ? '▼' : '▲'}
        </button>
      )}
    </div>
  );
};
