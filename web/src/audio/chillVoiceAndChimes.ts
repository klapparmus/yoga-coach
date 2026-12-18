/**
 * Low, soft, unhurried yoga voice coach (Web Speech API) + velvet Tibetan singing bowl chimes
 * + Screen Wake Lock so the phone stays lit on the mat.
 */

let audioCtx: AudioContext | null = null;
let preferredVoice: SpeechSynthesisVoice | null = null;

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

function pickChillYogaVoice(): SpeechSynthesisVoice | null {
  if (typeof window === 'undefined' || !('speechSynthesis' in window)) return null;
  const voices = window.speechSynthesis.getVoices();
  if (!voices.length) return null;

  // Prefer calm, soft, warm natural English voices (avoid bright/shrill robotic defaults)
  const rankedMatchers = [
    /jenny|serena|martha|karen|moira|tessa|samantha/i,
    /ava|aria|sonia|libby|emma/i,
    /google uk english female|google us english/i,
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
    preferredVoice = pickChillYogaVoice();
    window.speechSynthesis.onvoiceschanged = () => {
      preferredVoice = pickChillYogaVoice();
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
    // Low, soft, unhurried yoga-studio whisper
    utter.rate = 0.8;
    utter.pitch = 0.78;
    utter.volume = 0.56;
    const voice = preferredVoice ?? pickChillYogaVoice();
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
 * Synthesizes a soft, low, velvet Tibetan singing bowl chime.
 */
export function playSingingBowl(rootHz = 220.0, variant: 'step' | 'aligned' | 'complete' = 'step'): void {
  const ctx = ensureAudioContext();
  if (!ctx) return;

  const now = ctx.currentTime;
  const duration = variant === 'complete' ? 4.0 : variant === 'aligned' ? 2.4 : 1.8;
  const gainScale = variant === 'complete' ? 0.1 : variant === 'aligned' ? 0.08 : 0.055;
  // Drop an octave lower for deeper, warmer studio resonance
  const baseFreq = (variant === 'aligned' ? rootHz * 1.25 : rootHz) * 0.75;

  const harmonics = [
    { mult: 1.0, amp: 0.62, decay: duration * 0.95 },
    { mult: 2.004, amp: 0.22, decay: duration * 0.6 },
    { mult: 2.756, amp: 0.09, decay: duration * 0.4 },
  ];

  const master = ctx.createGain();
  master.gain.setValueAtTime(0.0001, now);
  master.gain.linearRampToValueAtTime(gainScale, now + 0.06);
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
