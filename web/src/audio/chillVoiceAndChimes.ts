/**
 * Warm, studio-mastered neural yoga voice player (pre-rendered en-US-AvaNeural MP3s
 * with zero-latency preloading and gentle natural Web Speech fallback)
 * + velvet Tibetan singing bowl chimes + Screen Wake Lock.
 */

import { VOICE_CUE_MANIFEST, VOICE_PREVIEW_CUE } from './voiceManifest';

let audioCtx: AudioContext | null = null;
let voicePlayer: HTMLAudioElement | null = null;
let preferredFallbackVoice: SpeechSynthesisVoice | null = null;
let playbackRequestId = 0;
const preloadedUrls = new Set<string>();

// Tiny silent WAV data URI used once on user gesture to unlock mobile HTMLAudioElement autoplay
const SILENT_UNLOCK_WAV =
  'data:audio/wav;base64,UklGRigAAABXQVZFZm10IBIAAAABAAEARKwAAIhYAQACABAAAABkYXRhAgAAAAEA';

function ensureAudioContext(): AudioContext | null {
  if (typeof window === 'undefined') return null;
  if (!audioCtx) {
    const Ctor =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!Ctor) return null;
    audioCtx = new Ctor();
  }
  if (audioCtx.state === 'suspended') {
    void audioCtx.resume();
  }
  return audioCtx;
}

function ensureVoicePlayer(): HTMLAudioElement | null {
  if (typeof window === 'undefined' || typeof Audio === 'undefined') return null;
  if (!voicePlayer) {
    voicePlayer = new Audio();
    voicePlayer.preload = 'auto';
    voicePlayer.volume = 0.82;
  }
  return voicePlayer;
}

function pickNaturalFallbackVoice(): SpeechSynthesisVoice | null {
  if (typeof window === 'undefined' || !('speechSynthesis' in window)) return null;
  const voices = window.speechSynthesis.getVoices();
  if (!voices.length) return null;

  const rankedMatchers = [
    /ava|jenny|emma|aria|serena|samantha|moira|karen/i,
    /natural|neural|enhanced|premium/i,
    /google us english|google uk english female/i,
  ];
  const english = voices.filter((v) => v.lang.toLowerCase().startsWith('en'));
  for (const rx of rankedMatchers) {
    const hit = english.find((v) => rx.test(v.name));
    if (hit) return hit;
  }
  return english[0] ?? voices[0] ?? null;
}

/**
 * Call inside a user click/tap handler (e.g., "Start Guided Flow" or "Preview Voice")
 * so iOS Safari and Android Chrome unlock both Web Audio chimes and HTMLAudioElement voice playback.
 */
export function primeYogaAudio(): void {
  ensureAudioContext();
  const player = ensureVoicePlayer();
  if (player && !player.src) {
    player.src = SILENT_UNLOCK_WAV;
    player.volume = 0.01;
    void player
      .play()
      .then(() => {
        player.pause();
        player.currentTime = 0;
        player.volume = 0.82;
      })
      .catch(() => {
        player.volume = 0.82;
      });
  }
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    preferredFallbackVoice = pickNaturalFallbackVoice();
    window.speechSynthesis.onvoiceschanged = () => {
      preferredFallbackVoice = pickNaturalFallbackVoice();
    };
  }
}

export function resolveVoiceClipUrl(text: string): string | null {
  const cleaned = text.trim();
  if (!cleaned) return null;
  return VOICE_CUE_MANIFEST[cleaned] ?? null;
}

/**
 * Preload an upcoming cue's MP3 into browser & Service Worker cache so pose transitions are instant.
 */
export function preloadCalmCue(text: string | null | undefined): void {
  if (!text || typeof window === 'undefined') return;
  const url = resolveVoiceClipUrl(text);
  if (!url || preloadedUrls.has(url)) return;
  preloadedUrls.add(url);
  void fetch(url).catch(() => {
    preloadedUrls.delete(url);
  });
}

function speakNaturalFallback(text: string): void {
  if (typeof window === 'undefined' || !('speechSynthesis' in window)) return;
  try {
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text.replace(/\.\.\.\s*/g, '. '));
    utter.lang = 'en-US';
    // Natural, warm pacing — avoid heavy downward pitch distortion
    utter.rate = 0.9;
    utter.pitch = 0.98;
    utter.volume = 0.72;
    const voice = preferredFallbackVoice ?? pickNaturalFallbackVoice();
    if (voice) {
      preferredFallbackVoice = voice;
      utter.voice = voice;
    }
    window.speechSynthesis.speak(utter);
  } catch {
    // Graceful no-op
  }
}

export function speakCalmCue(text: string): void {
  const cleaned = text.trim();
  if (!cleaned) return;
  const reqId = ++playbackRequestId;

  // Cancel any in-flight fallback speech
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    try {
      window.speechSynthesis.cancel();
    } catch {
      // Ignore
    }
  }

  const clipUrl = resolveVoiceClipUrl(cleaned);
  const player = ensureVoicePlayer();

  if (clipUrl && player) {
    try {
      player.pause();
      player.volume = 0.82;
      player.src = clipUrl;
      player.currentTime = 0;
      const playPromise = player.play();
      if (playPromise && typeof playPromise.catch === 'function') {
        void playPromise.catch(() => {
          if (reqId === playbackRequestId) {
            speakNaturalFallback(cleaned);
          }
        });
      }
      return;
    } catch {
      // Fall through to natural Web Speech fallback
    }
  }

  speakNaturalFallback(cleaned);
}

export function playVoicePreview(): void {
  primeYogaAudio();
  speakCalmCue(VOICE_PREVIEW_CUE);
}

export function stopSpeech(): void {
  playbackRequestId += 1;
  if (voicePlayer) {
    try {
      voicePlayer.pause();
      voicePlayer.currentTime = 0;
    } catch {
      // Ignore
    }
  }
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    try {
      window.speechSynthesis.cancel();
    } catch {
      // Ignore
    }
  }
}

/**
 * Synthesizes a soft, warm Tibetan singing bowl chime.
 */
export function playSingingBowl(rootHz = 220.0, variant: 'step' | 'complete' = 'step'): void {
  const ctx = ensureAudioContext();
  if (!ctx) return;

  const now = ctx.currentTime;
  const duration = variant === 'complete' ? 4.2 : 1.9;
  const gainScale = variant === 'complete' ? 0.085 : 0.045;
  const baseFreq = rootHz * 0.75;

  const harmonics = [
    { mult: 1.0, amp: 0.64, decay: duration * 0.95 },
    { mult: 1.5, amp: 0.16, decay: duration * 0.7 },
    { mult: 2.003, amp: 0.18, decay: duration * 0.55 },
  ];

  const master = ctx.createGain();
  master.gain.setValueAtTime(0.0001, now);
  master.gain.linearRampToValueAtTime(gainScale, now + 0.08);
  master.gain.exponentialRampToValueAtTime(0.0001, now + duration);
  master.connect(ctx.destination);

  for (const h of harmonics) {
    const osc = ctx.createOscillator();
    const g = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(baseFreq * h.mult, now);
    g.gain.setValueAtTime(h.amp, now);
    g.gain.exponentialRampToValueAtTime(0.0001, now + h.decay);
    osc.connect(g);
    g.connect(master);
    osc.start(now);
    osc.stop(now + duration + 0.05);
  }
}

let wakeLockSentinel: WakeLockSentinel | null = null;

export async function acquireScreenWakeLock(): Promise<void> {
  try {
    if (typeof navigator !== 'undefined' && 'wakeLock' in navigator) {
      wakeLockSentinel = await navigator.wakeLock.request('screen');
    }
  } catch {
    // Non-fatal
  }
}

export async function releaseScreenWakeLock(): Promise<void> {
  try {
    if (wakeLockSentinel) {
      await wakeLockSentinel.release();
      wakeLockSentinel = null;
    }
  } catch {
    wakeLockSentinel = null;
  }
}
