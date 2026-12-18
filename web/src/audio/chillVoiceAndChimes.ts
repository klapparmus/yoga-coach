/**
 * Calm, unhurried yoga voice coach (Web Speech API) + warm Tibetan singing bowl chimes (Web Audio API)
 * + Screen Wake Lock so the phone never sleeps on the mat.
 */

let audioCtx: AudioContext | null = null;
let preferredVoice: SpeechSynthesisVoice | null = null;

function ensureAudioContext(): AudioContext | null {
  if (typeof window === 'undefined') return null;
  if (!audioCtx) {
    const Ctor = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
    if (!Ctor) return null;
    audioCtx = new Ctor();
  }
  if (audioCtx.state === 'suspended') {
    void audioCtx.resume();
  }
  return audioCtx;
}

function pickCalmYogaVoice(): SpeechSynthesisVoice | null {
  if (typeof window === 'undefined' || !('speechSynthesis' in window)) return null;
  const voices = window.speechSynthesis.getVoices();
  if (!voices.length) return null;

  // Prefer warm, natural, calm English voices on Android Chrome, iOS Safari, macOS, and Windows
  const rankedMatchers = [
    /aria|ava|emma|serena|sonia|libby|jenny/i,
    /samantha|karen|moira|tessa|martha|victoria/i,
    /google us english|google uk english female/i,
    /natural|neural|enhanced|premium/i,
  ];
  const english = voices.filter((v) => v.lang.toLowerCase().startsWith('en'));
  for (const rx of rankedMatchers) {
    const hit = english.find((v) => rx.test(v.name));
    if (hit) return hit;
  }
  return english[0] ?? voices[0] ?? null;
}

export function primeYogaAudio(): void {
  ensureAudioContext();
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    preferredVoice = pickCalmYogaVoice();
    window.speechSynthesis.onvoiceschanged = () => {
      preferredVoice = pickCalmYogaVoice();
    };
  }
}

export function speakCalmCue(text: string): void {
  if (typeof window === 'undefined' || !('speechSynthesis' in window)) return;
  const cleaned = text.trim();
  if (!cleaned) return;
  try {
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(cleaned);
    utter.lang = 'en-US';
    // Slow, warm, unhurried yoga studio cadence
    utter.rate = 0.84;
    utter.pitch = 0.92;
    utter.volume = 0.9;
    const voice = preferredVoice ?? pickCalmYogaVoice();
    if (voice) {
      preferredVoice = voice;
      utter.voice = voice;
    }
    window.speechSynthesis.speak(utter);
  } catch {
    // Graceful no-op if speech synthesis unavailable
  }
}

export function stopSpeech(): void {
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    try {
      window.speechSynthesis.cancel();
    } catch {
      // Ignore
    }
  }
}

/**
 * Synthesizes a warm, velvet Tibetan singing bowl chime with gentle harmonic decay.
 */
export function playSingingBowl(rootHz = 261.63, variant: 'step' | 'aligned' | 'complete' = 'step'): void {
  const ctx = ensureAudioContext();
  if (!ctx) return;

  const now = ctx.currentTime;
  const duration = variant === 'complete' ? 3.8 : variant === 'aligned' ? 2.4 : 1.7;
  const gainScale = variant === 'complete' ? 0.14 : variant === 'aligned' ? 0.11 : 0.075;
  const baseFreq = variant === 'aligned' ? rootHz * 1.5 : rootHz;

  const harmonics = [
    { mult: 1.0, amp: 0.58, decay: duration * 0.95 },
    { mult: 2.004, amp: 0.24, decay: duration * 0.65 },
    { mult: 2.756, amp: 0.12, decay: duration * 0.45 },
  ];

  const master = ctx.createGain();
  master.gain.setValueAtTime(0.0001, now);
  master.gain.linearRampToValueAtTime(gainScale, now + 0.045);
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

// Screen Wake Lock so phone stays lit throughout guided yoga
let wakeLockSentinel: WakeLockSentinel | null = null;

export async function acquireScreenWakeLock(): Promise<void> {
  try {
    if (typeof navigator !== 'undefined' && 'wakeLock' in navigator) {
      wakeLockSentinel = await navigator.wakeLock.request('screen');
    }
  } catch {
    // Non-fatal on unsupported browsers or low-battery mode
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
