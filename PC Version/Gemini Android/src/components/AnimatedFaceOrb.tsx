import React, { useEffect, useRef, useState } from 'react';

interface AnimatedFaceOrbProps {
  size?: number;
  mood?: string;
  onClick?: () => void;
  freezeTimeMs?: number | null;
}

export const AnimatedFaceOrb: React.FC<AnimatedFaceOrbProps> = ({
  size = 140,
  mood = 'happy',
  onClick,
  freezeTimeMs = null
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [clickCount, setClickCount] = useState(0);
  const animFrameRef = useRef<number | null>(null);
  const mousePosRef = useRef<{ x: number; y: number }>({ x: 0, y: 0 });

  useEffect(() => {
    const handlePointerMove = (e: MouseEvent | TouchEvent) => {
      const clientX = 'touches' in e ? e.touches[0].clientX : e.clientX;
      const clientY = 'touches' in e ? e.touches[0].clientY : e.clientY;
      const canvas = canvasRef.current;
      if (canvas) {
        const rect = canvas.getBoundingClientRect();
        mousePosRef.current = {
          x: (clientX - (rect.left + rect.width / 2)) / (rect.width / 2),
          y: (clientY - (rect.top + rect.height / 2)) / (rect.height / 2)
        };
      }
    };

    window.addEventListener('mousemove', handlePointerMove);
    window.addEventListener('touchmove', handlePointerMove);
    return () => {
      window.removeEventListener('mousemove', handlePointerMove);
      window.removeEventListener('touchmove', handlePointerMove);
    };
  }, []);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let isRunning = true;
    const startTime = performance.now();
    let blinkT = -1;
    let nextBlink = 2.5;

    const render = (now: number) => {
      if (!isRunning) return;

      const clock = freezeTimeMs !== null ? freezeTimeMs / 1000 : (now - startTime) / 1000;
      const dt = 0.016;

      // Handle blinks
      if (freezeTimeMs === null) {
        if (blinkT < 0) {
          nextBlink -= dt;
          if (nextBlink <= 0) blinkT = 0;
        } else {
          blinkT += dt;
          if (blinkT >= 0.24) {
            blinkT = -1;
            nextBlink = 2.5 + Math.random() * 3.0;
          }
        }
      }

      let eyeOpenness = 1.0;
      if (blinkT >= 0) {
        const p = blinkT / 0.24;
        eyeOpenness = p < 0.5 ? 1.0 - (p / 0.5) : (p - 0.5) / 0.5;
      }

      const dpr = window.devicePixelRatio || 2;
      const totalSize = size + 60; // Extra room for halo & horns
      if (canvas.width !== totalSize * dpr || canvas.height !== totalSize * dpr) {
        canvas.width = totalSize * dpr;
        canvas.height = totalSize * dpr;
      }

      ctx.save();
      ctx.scale(dpr, dpr);
      ctx.clearRect(0, 0, totalSize, totalSize);

      const cx = totalSize / 2;
      const cy = totalSize / 2;
      const floatY = Math.sin(clock * 2.0) * 4.0;
      const orbRadius = size * 0.44;

      // 1. Soft radial ambient halo
      const haloGrad = ctx.createRadialGradient(cx, cy + floatY, orbRadius * 0.4, cx, cy + floatY, orbRadius * 1.6);
      haloGrad.addColorStop(0, 'rgba(168, 85, 247, 0.45)');
      haloGrad.addColorStop(0.5, 'rgba(147, 51, 234, 0.18)');
      haloGrad.addColorStop(1, 'rgba(147, 51, 234, 0)');
      ctx.fillStyle = haloGrad;
      ctx.beginPath();
      ctx.arc(cx, cy + floatY, orbRadius * 1.6, 0, Math.PI * 2);
      ctx.fill();

      // Sparkles around orb
      const sparkleCount = 4;
      for (let i = 0; i < sparkleCount; i++) {
        const angle = clock * 0.8 + (i * Math.PI * 2) / sparkleCount;
        const dist = orbRadius * 1.35 + Math.sin(clock * 3 + i) * 8;
        const sx = cx + Math.cos(angle) * dist;
        const sy = cy + floatY + Math.sin(angle) * dist * 0.8;
        const sr = 2.2 + Math.sin(clock * 4 + i) * 1.2;

        ctx.fillStyle = '#f8fafc';
        ctx.shadowColor = '#c084fc';
        ctx.shadowBlur = 8;
        ctx.beginPath();
        ctx.arc(sx, sy, sr, 0, Math.PI * 2);
        ctx.fill();
        ctx.shadowBlur = 0;
      }

      // Check anger rage
      const isRaging = clickCount >= 5;

      // 2. Demon Horns (if raging)
      if (isRaging) {
        ctx.fillStyle = '#ef4444';
        for (const side of [-1, 1]) {
          ctx.beginPath();
          ctx.moveTo(cx + side * orbRadius * 0.45, cy + floatY - orbRadius * 0.65);
          ctx.quadraticCurveTo(
            cx + side * orbRadius * 0.7,
            cy + floatY - orbRadius * 1.1,
            cx + side * orbRadius * 0.85,
            cy + floatY - orbRadius * 0.95
          );
          ctx.quadraticCurveTo(
            cx + side * orbRadius * 0.65,
            cy + floatY - orbRadius * 0.7,
            cx + side * orbRadius * 0.35,
            cy + floatY - orbRadius * 0.55
          );
          ctx.fill();
        }
      }

      // 3. 3D Glossy Sphere Body
      ctx.save();
      ctx.beginPath();
      ctx.arc(cx, cy + floatY, orbRadius, 0, Math.PI * 2);
      ctx.clip();

      const bodyGrad = ctx.createRadialGradient(
        cx - orbRadius * 0.35,
        cy + floatY - orbRadius * 0.35,
        orbRadius * 0.1,
        cx,
        cy + floatY,
        orbRadius * 1.15
      );

      if (isRaging) {
        bodyGrad.addColorStop(0, '#f87171');
        bodyGrad.addColorStop(0.4, '#dc2626');
        bodyGrad.addColorStop(1, '#450a0a');
      } else {
        bodyGrad.addColorStop(0, '#d8b4fe');
        bodyGrad.addColorStop(0.35, '#9333ea');
        bodyGrad.addColorStop(0.75, '#581c87');
        bodyGrad.addColorStop(1, '#1e0538');
      }
      ctx.fillStyle = bodyGrad;
      ctx.fill();

      // Top-Left Gloss Highlight
      const specGrad = ctx.createRadialGradient(
        cx - orbRadius * 0.4,
        cy + floatY - orbRadius * 0.45,
        2,
        cx - orbRadius * 0.4,
        cy + floatY - orbRadius * 0.45,
        orbRadius * 0.5
      );
      specGrad.addColorStop(0, 'rgba(255, 255, 255, 0.85)');
      specGrad.addColorStop(0.4, 'rgba(255, 255, 255, 0.25)');
      specGrad.addColorStop(1, 'rgba(255, 255, 255, 0)');
      ctx.fillStyle = specGrad;
      ctx.beginPath();
      ctx.ellipse(cx - orbRadius * 0.38, cy + floatY - orbRadius * 0.42, orbRadius * 0.4, orbRadius * 0.28, -Math.PI / 6, 0, Math.PI * 2);
      ctx.fill();

      ctx.restore();

      // 4. Forehead Pulsing Diamond Gem
      const gemY = cy + floatY - orbRadius * 0.52;
      const gemSize = orbRadius * 0.12;
      const gemPulse = 0.8 + Math.sin(clock * 3.5) * 0.2;

      ctx.save();
      ctx.translate(cx, gemY);
      ctx.fillStyle = isRaging ? '#fca5a5' : '#e9d5ff';
      ctx.shadowColor = isRaging ? '#ef4444' : '#c084fc';
      ctx.shadowBlur = 10 * gemPulse;
      ctx.beginPath();
      ctx.moveTo(0, -gemSize * gemPulse);
      ctx.lineTo(gemSize * 0.7 * gemPulse, 0);
      ctx.lineTo(0, gemSize * gemPulse);
      ctx.lineTo(-gemSize * 0.7 * gemPulse, 0);
      ctx.closePath();
      ctx.fill();
      ctx.restore();

      // 5. Eyes & Face
      const eyeSpacing = orbRadius * 0.38;
      const eyeY = cy + floatY - orbRadius * 0.05;
      const eyeRx = orbRadius * 0.18;
      const eyeRy = orbRadius * 0.22 * eyeOpenness;

      // Mouse tracking offset
      const gazeX = Math.max(-1, Math.min(1, mousePosRef.current.x)) * 4;
      const gazeY = Math.max(-1, Math.min(1, mousePosRef.current.y)) * 3;

      for (const side of [-1, 1]) {
        const ex = cx + side * eyeSpacing;

        // Eyelashes & Arch
        ctx.strokeStyle = '#f8fafc';
        ctx.lineWidth = 2.2;
        ctx.beginPath();
        ctx.arc(ex, eyeY - eyeRy * 0.6, eyeRx * 1.15, Math.PI * 1.1, Math.PI * 1.9);
        ctx.stroke();

        // Eye White Sclera
        if (eyeOpenness > 0.15) {
          ctx.save();
          ctx.beginPath();
          ctx.ellipse(ex, eyeY, eyeRx, eyeRy, 0, 0, Math.PI * 2);
          ctx.clip();

          ctx.fillStyle = '#ffffff';
          ctx.fill();

          // Iris
          const irisGrad = ctx.createLinearGradient(ex + gazeX, eyeY + gazeY - eyeRy, ex + gazeX, eyeY + gazeY + eyeRy);
          if (isRaging) {
            irisGrad.addColorStop(0, '#ef4444');
            irisGrad.addColorStop(1, '#7f1d1d');
          } else {
            irisGrad.addColorStop(0, '#c084fc');
            irisGrad.addColorStop(1, '#4c1d95');
          }
          ctx.fillStyle = irisGrad;
          ctx.beginPath();
          ctx.arc(ex + gazeX, eyeY + gazeY, eyeRx * 0.75, 0, Math.PI * 2);
          ctx.fill();

          // Black Pupil
          ctx.fillStyle = '#0f172a';
          ctx.beginPath();
          ctx.arc(ex + gazeX, eyeY + gazeY, eyeRx * 0.45, 0, Math.PI * 2);
          ctx.fill();

          // Catch-light reflections (sparkling eyes!)
          ctx.fillStyle = '#ffffff';
          ctx.beginPath();
          ctx.arc(ex + gazeX - eyeRx * 0.25, eyeY + gazeY - eyeRy * 0.25, eyeRx * 0.22, 0, Math.PI * 2);
          ctx.fill();

          ctx.beginPath();
          ctx.arc(ex + gazeX + eyeRx * 0.2, eyeY + gazeY + eyeRy * 0.2, eyeRx * 0.12, 0, Math.PI * 2);
          ctx.fill();

          ctx.restore();
        } else {
          // Closed smiling eye curve
          ctx.strokeStyle = '#f8fafc';
          ctx.lineWidth = 2.5;
          ctx.beginPath();
          ctx.arc(ex, eyeY, eyeRx, Math.PI * 0.1, Math.PI * 0.9);
          ctx.stroke();
        }

        // Eyebrows
        const browLift = isRaging ? -3 : Math.sin(clock * 2.5 + side) * 2;
        const browAng = isRaging ? side * 0.35 : -side * 0.08;
        ctx.save();
        ctx.translate(ex, eyeY - eyeRy - 5 + browLift);
        ctx.rotate(browAng);
        ctx.strokeStyle = '#ffffff';
        ctx.lineWidth = 2.0;
        ctx.beginPath();
        ctx.moveTo(-eyeRx * 0.9, 0);
        ctx.quadraticCurveTo(0, -3, eyeRx * 0.9, 0);
        ctx.stroke();
        ctx.restore();

        // Cheeks Blush
        ctx.fillStyle = isRaging ? 'rgba(239, 68, 68, 0.4)' : 'rgba(244, 114, 182, 0.45)';
        ctx.beginPath();
        ctx.ellipse(ex + side * 4, eyeY + eyeRy * 0.9, orbRadius * 0.14, orbRadius * 0.08, 0, 0, Math.PI * 2);
        ctx.fill();
      }

      // 6. Cute Smile / Mouth
      const mouthY = cy + floatY + orbRadius * 0.22;
      ctx.strokeStyle = '#ffffff';
      ctx.lineWidth = 2.2;
      ctx.beginPath();
      if (isRaging) {
        // Angry frown
        ctx.arc(cx, mouthY + 6, orbRadius * 0.16, Math.PI * 1.15, Math.PI * 1.85);
      } else {
        // Happy warm smile
        ctx.arc(cx, mouthY - 3, orbRadius * 0.18, Math.PI * 0.15, Math.PI * 0.85);
      }
      ctx.stroke();

      ctx.restore();

      if (freezeTimeMs === null) {
        animFrameRef.current = requestAnimationFrame(render);
      }
    };

    if (freezeTimeMs !== null) {
      render(freezeTimeMs);
    } else {
      animFrameRef.current = requestAnimationFrame(render);
    }

    return () => {
      isRunning = false;
      if (animFrameRef.current) cancelAnimationFrame(animFrameRef.current);
    };
  }, [size, mood, freezeTimeMs, clickCount]);

  const handleOrbClick = () => {
    setClickCount(prev => prev + 1);
    if (onClick) onClick();
  };

  return (
    <div
      onClick={handleOrbClick}
      style={{
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        cursor: 'pointer',
        position: 'relative'
      }}
      title="Click me for a lil bounce 💜"
    >
      <canvas
        ref={canvasRef}
        style={{
          width: `${size + 60}px`,
          height: `${size + 60}px`,
          display: 'block'
        }}
      />
    </div>
  );
};
