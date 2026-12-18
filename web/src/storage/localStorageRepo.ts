import type { PracticePreferences, PracticeSessionRecord } from '../engine/types';
import { DEFAULT_PREFERENCES } from '../engine/types';

const PREFS_KEY = 'yoga_coach_preferences_v2';
const SESSIONS_KEY = 'yoga_coach_sessions_v1';

export function loadPreferences(): PracticePreferences {
  try {
    const raw = window.localStorage.getItem(PREFS_KEY);
    if (!raw) return { ...DEFAULT_PREFERENCES };
    const parsed = JSON.parse(raw) as Partial<PracticePreferences>;
    const spb = parsed.secondsPerBreath === 4 || parsed.secondsPerBreath === 6 ? parsed.secondsPerBreath : 5;
    return {
      cameraCoachEnabled: parsed.cameraCoachEnabled ?? DEFAULT_PREFERENCES.cameraCoachEnabled,
      waitUntilAligned: parsed.waitUntilAligned ?? DEFAULT_PREFERENCES.waitUntilAligned,
      secondsPerBreath: spb,
      voiceEnabled: parsed.voiceEnabled ?? DEFAULT_PREFERENCES.voiceEnabled,
      showDiffOverlay: parsed.showDiffOverlay ?? DEFAULT_PREFERENCES.showDiffOverlay,
      soundChimesEnabled: parsed.soundChimesEnabled ?? DEFAULT_PREFERENCES.soundChimesEnabled,
    };
  } catch {
    return { ...DEFAULT_PREFERENCES };
  }
}

export function savePreferences(prefs: PracticePreferences): void {
  try {
    window.localStorage.setItem(PREFS_KEY, JSON.stringify(prefs));
  } catch {
    // Ignore private-mode storage errors cleanly
  }
}

export function loadSessions(): PracticeSessionRecord[] {
  try {
    const raw = window.localStorage.getItem(SESSIONS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw) as PracticeSessionRecord[];
    return Array.isArray(parsed)
      ? parsed.sort((a, b) => b.completedAtEpochMs - a.completedAtEpochMs)
      : [];
  } catch {
    return [];
  }
}

export function appendSession(record: PracticeSessionRecord): PracticeSessionRecord[] {
  const existing = loadSessions();
  if (existing.some((s) => s.id === record.id)) return existing;
  const updated = [record, ...existing].slice(0, 200);
  try {
    window.localStorage.setItem(SESSIONS_KEY, JSON.stringify(updated));
  } catch {
    // Ignore storage quota errors
  }
  return updated;
}

export function clearSessions(): void {
  try {
    window.localStorage.removeItem(SESSIONS_KEY);
  } catch {
    // Ignore
  }
}
