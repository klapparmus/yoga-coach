import type { PracticeSessionRecord } from './types';

export interface PracticeStats {
  currentStreakDays: number;
  totalSessions: number;
  totalMinutes: number;
  averageAlignmentPercent: number | null;
  cameraSessionsCount: number;
}

function toLocalDateKey(epochMs: number): string {
  const d = new Date(epochMs);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function addDays(dateKey: string, deltaDays: number): string {
  const [y, m, d] = dateKey.split('-').map(Number);
  const dt = new Date(y, m - 1, d + deltaDays);
  return toLocalDateKey(dt.getTime());
}

export function calculateStreakDays(
  sessions: PracticeSessionRecord[],
  todayKey = toLocalDateKey(Date.now()),
): number {
  if (sessions.length === 0) return 0;

  const practiceDays = new Set<string>();
  for (const s of sessions) {
    const k = toLocalDateKey(s.completedAtEpochMs);
    if (k <= todayKey) practiceDays.add(k);
  }

  const yesterdayKey = addDays(todayKey, -1);
  let cursor = practiceDays.has(todayKey)
    ? todayKey
    : practiceDays.has(yesterdayKey)
      ? yesterdayKey
      : null;
  if (!cursor) return 0;

  let streak = 0;
  while (practiceDays.has(cursor)) {
    streak += 1;
    cursor = addDays(cursor, -1);
  }
  return streak;
}

export function calculatePracticeStats(
  sessions: PracticeSessionRecord[],
  todayKey = toLocalDateKey(Date.now()),
): PracticeStats {
  if (sessions.length === 0) {
    return {
      currentStreakDays: 0,
      totalSessions: 0,
      totalMinutes: 0,
      averageAlignmentPercent: null,
      cameraSessionsCount: 0,
    };
  }

  const totalSeconds = sessions.reduce((acc, s) => acc + Math.max(0, s.durationSeconds), 0);
  const cameraScores = sessions
    .filter((s) => s.usedCameraCoach && s.averageAlignmentPercent !== null)
    .map((s) => Math.min(100, Math.max(0, s.averageAlignmentPercent as number)));

  const averageAlignmentPercent =
    cameraScores.length > 0
      ? Math.round(cameraScores.reduce((a, b) => a + b, 0) / cameraScores.length)
      : null;

  return {
    currentStreakDays: calculateStreakDays(sessions, todayKey),
    totalSessions: sessions.length,
    totalMinutes: Math.floor(totalSeconds / 60),
    averageAlignmentPercent,
    cameraSessionsCount: cameraScores.length,
  };
}
