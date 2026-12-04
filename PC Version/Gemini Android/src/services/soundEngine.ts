/**
 * Animal Crossing / Melodii Musical Cel Voice Engine
 * Uses Web Audio API to synthesize melodic pentatonic chirps for streaming tokens,
 * matching Cellium Desktop's AC voice bank.
 */

// Pentatonic scale frequencies in Hz (C Major Pentatonic: D4, E4, G4, A4, C5, D5, E5, G5, A5)
const PENTATONIC_FREQS = [293.66, 329.63, 392.00, 440.00, 523.25, 587.33, 659.25, 783.99, 880.00];

class CelSoundEngine {
  private audioCtx: AudioContext | null = null;
  private soundEnabled = true;

  private initCtx() {
    if (!this.audioCtx && typeof window !== 'undefined') {
      const AudioCtxClass = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (AudioCtxClass) {
        this.audioCtx = new AudioCtxClass();
      }
    }
    if (this.audioCtx && this.audioCtx.state === 'suspended') {
      this.audioCtx.resume();
    }
  }

  playChirp(charOrToken?: string) {
    if (!this.soundEnabled) return;
    try {
      this.initCtx();
      if (!this.audioCtx) return;

      const osc = this.audioCtx.createOscillator();
      const gain = this.audioCtx.createGain();

      // Pick pitch based on character hash or random pentatonic note
      let freqIndex = Math.floor(Math.random() * PENTATONIC_FREQS.length);
      if (charOrToken && charOrToken.length > 0) {
        freqIndex = charOrToken.charCodeAt(0) % PENTATONIC_FREQS.length;
      }
      const freq = PENTATONIC_FREQS[freqIndex];

      osc.type = 'triangle'; // Warm, soft retro chirp
      osc.frequency.setValueAtTime(freq, this.audioCtx.currentTime);
      // Slight pitch glide up for cuteness
      osc.frequency.exponentialRampToValueAtTime(freq * 1.08, this.audioCtx.currentTime + 0.04);

      // Fast percussive envelope (40ms)
      gain.gain.setValueAtTime(0.045, this.audioCtx.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.0001, this.audioCtx.currentTime + 0.045);

      osc.connect(gain);
      gain.connect(this.audioCtx.destination);

      osc.start();
      osc.stop(this.audioCtx.currentTime + 0.05);
    } catch (e) {
      // Audio autoplay policy can safely ignore without spamming
      console.debug('Audio chirp skipped:', e);
    }
  }

  toggleSound(enabled?: boolean) {
    if (enabled !== undefined) {
      this.soundEnabled = enabled;
    } else {
      this.soundEnabled = !this.soundEnabled;
    }
    return this.soundEnabled;
  }

  isSoundEnabled(): boolean {
    return this.soundEnabled;
  }
}

export const celSoundEngine = new CelSoundEngine();
