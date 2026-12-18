import rawCatalog from '../data/yogaCatalog.json';
import type { Chapter, YogaPose, YogaRoutine } from './types';
import { CHAPTER_PALETTES } from './types';

interface RawCatalog {
  poses: YogaPose[];
  routines: YogaRoutine[];
  sanskritSearchAliases: Record<string, string[]>;
}

const catalogData = rawCatalog as unknown as RawCatalog;

export const allPoses: YogaPose[] = catalogData.poses;
export const allRoutines: YogaRoutine[] = catalogData.routines;

const posesByIdMap = new Map<string, YogaPose>(allPoses.map((p) => [p.id, p]));
const routinesByIdMap = new Map<string, YogaRoutine>(allRoutines.map((r) => [r.id, r]));
const routinesByChapterMap = new Map<Chapter, YogaRoutine>(allRoutines.map((r) => [r.chapter, r]));

export function poseById(id: string): YogaPose | undefined {
  return posesByIdMap.get(id);
}

export function routineById(id: string): YogaRoutine | undefined {
  return routinesByIdMap.get(id);
}

export function routineForChapter(chapter: Chapter): YogaRoutine {
  const routine = routinesByChapterMap.get(chapter);
  if (!routine) {
    throw new Error(`No routine found for chapter ${chapter}`);
  }
  return routine;
}

export function posesForChapter(chapter: Chapter): YogaPose[] {
  return allPoses.filter((p) => p.chapter === chapter);
}

export function searchPoses(query: string, chapterFilter: Chapter | null = null): YogaPose[] {
  const base = chapterFilter ? posesForChapter(chapterFilter) : allPoses;
  const trimmed = query.trim().toLowerCase();
  if (!trimmed) return base;

  return base.filter((pose) => {
    const aliases = catalogData.sanskritSearchAliases[pose.id] ?? [];
    return (
      pose.englishName.toLowerCase().includes(trimmed) ||
      pose.sanskritName.toLowerCase().includes(trimmed) ||
      pose.id.toLowerCase().includes(trimmed) ||
      CHAPTER_PALETTES[pose.chapter].displayName.toLowerCase().includes(trimmed) ||
      aliases.some((alias) => alias.toLowerCase().includes(trimmed))
    );
  });
}

/**
 * Computes exact total guided duration (in seconds) of a routine at the given breath pace,
 * including all rounds, bilateral sides, holdSecondsOverride (e.g., 90s Corpse Pose),
 * and brief smooth pose transitions.
 */
export function estimateRoutineExactSeconds(routine: YogaRoutine, secondsPerBreath: number): number {
  const rounds = Math.max(1, routine.rounds);
  let totalHoldSeconds = 0;
  let totalSteps = 0;

  for (let r = 0; r < rounds; r++) {
    for (const step of routine.steps) {
      const pose = posesByIdMap.get(step.poseId);
      const isBilateral = step.bilateralOverride ?? pose?.isBilateral ?? false;
      const subRounds = Math.max(1, step.subRounds);
      const holdSec = Math.max(1, step.holdSecondsOverride ?? step.breaths * secondsPerBreath);
      const multiplier = (isBilateral ? 2 : 1) * subRounds;
      totalHoldSeconds += holdSec * multiplier;
      totalSteps += multiplier;
    }
  }
  // Include ~1.5s average smooth pose-entry transition per step
  return Math.round(totalHoldSeconds + totalSteps * 1.5);
}

export function formatMinutesSeconds(totalSeconds: number): string {
  const safe = Math.max(0, Math.round(totalSeconds));
  const mins = Math.floor(safe / 60);
  const secs = safe % 60;
  if (mins === 0) return `${secs}s`;
  if (secs === 0) return `${mins}m`;
  return `${mins}m ${secs.toString().padStart(2, '0')}s`;
}
