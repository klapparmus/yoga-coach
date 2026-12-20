import { describe, expect, it } from 'vitest';
import { resolveVoiceClipUrl } from '../../audio/chillVoiceAndChimes';
import { VOICE_CUE_MANIFEST, VOICE_PREVIEW_CUE } from '../../audio/voiceManifest';
import {
  allPoses,
  allRoutines,
  estimateRoutineExactSeconds,
  poseById,
  routineForChapter,
  searchPoses,
} from '../catalog';
import { applyBreathingMotion, interpolateSkeletonFK } from '../poseGeometry';
import {
  FINAL_BREATH_CUE,
  POSE_TRANSITION_FLOW_MS,
  POSE_TRANSITION_HOLD_MS,
  PRACTICE_COMPLETE_CUE,
  PracticeSessionEngine,
  SIDE_TRANSITION_DURATION_MS,
  SWITCH_SIDES_CUE,
  expandRoutine,
} from '../practiceSessionEngine';
import { calculatePracticeStats, calculateStreakDays } from '../streakCalculator';
import type { PracticePreferences } from '../types';
import { DEFAULT_PREFERENCES } from '../types';

describe('Yoga Coach Catalog & Exact Guided Durations', () => {
  it('loads all 35 poses and 5 routines with complete 17-landmark skeletons', () => {
    expect(allPoses).toHaveLength(35);
    expect(allRoutines).toHaveLength(5);
    for (const pose of allPoses) {
      expect(Object.keys(pose.canonicalSkeleton)).toHaveLength(17);
    }
    expect(searchPoses('Tri Pada Adho Mukha')).toHaveLength(1);
  });

  it('expands all 5 rounds of Morning Sun Salutation A into 60 steps and respects exact hold durations', () => {
    const posesMap = new Map(allPoses.map((p) => [p.id, p]));
    const morning = routineForChapter('MORNING');
    const expanded = expandRoutine(morning, posesMap);
    expect(expanded).toHaveLength(60);

    const evening = routineForChapter('EVENING');
    const eveningSteps = expandRoutine(evening, posesMap);
    const pigeonRight = eveningSteps.find((s) => s.pose.id === 'pigeon' && s.side === 'RIGHT');
    const corpse = eveningSteps.find((s) => s.pose.id === 'corpse');
    expect(pigeonRight?.breaths).toBe(8);
    expect(corpse?.holdSecondsOverride).toBe(90);

    const exactEvening = estimateRoutineExactSeconds(evening, 5);
    expect(exactEvening).toBeGreaterThanOrEqual(460);
  });

  it('waits full transition duration AND full exact hold duration before advancing to next pose', () => {
    const posesMap = new Map(allPoses.map((p) => [p.id, p]));
    const afternoon = routineForChapter('AFTERNOON');
    const prefs: PracticePreferences = {
      ...DEFAULT_PREFERENCES,
      secondsPerBreath: 5,
    };
    const engine = PracticeSessionEngine.forRoutine(afternoon, posesMap, prefs, 1000);

    // Starts immediately in smooth TRANSITIONING phase (zero camera framing delay!)
    expect(engine.getState().phase).toBe('TRANSITIONING');
    expect(engine.getState().exactHoldSeconds).toBe(15);

    // Advance through smooth entry transition
    engine.onTick(POSE_TRANSITION_HOLD_MS, 1000 + POSE_TRANSITION_HOLD_MS);
    expect(engine.getState().phase).toBe('HOLDING');
    expect(engine.getState().remainingHoldSeconds).toBe(15);

    // After 14.9 seconds of hold, MUST still be in Step 1 (never rushed!)
    engine.onTick(14900, 1000 + POSE_TRANSITION_HOLD_MS + 14900);
    expect(engine.getState().currentStepIndex).toBe(0);
    expect(engine.getState().remainingHoldSeconds).toBe(1);

    // After completing the full 15.0s hold, advances to Step 2
    engine.onTick(200, 1000 + POSE_TRANSITION_HOLD_MS + 15100);
    expect(engine.getState().currentStepIndex).toBe(1);
    expect(engine.getState().currentPose.id).toBe('standing_side_bend');
    expect(engine.getState().exactHoldSeconds).toBe(20); // 4 breaths * 5s
  });

  it('keeps brisk 1-breath Sun Salutation flow transition crisp while preserving exact 5s hold', () => {
    const posesMap = new Map(allPoses.map((p) => [p.id, p]));
    const morning = routineForChapter('MORNING');
    const engine = PracticeSessionEngine.forRoutine(
      morning,
      posesMap,
      { ...DEFAULT_PREFERENCES, secondsPerBreath: 5 },
      0,
    );
    engine.onTick(POSE_TRANSITION_FLOW_MS, POSE_TRANSITION_FLOW_MS);
    expect(engine.getState().phase).toBe('HOLDING');
    expect(engine.getState().exactHoldSeconds).toBe(5);
  });

  it('transitions smoothly between right and left sides on bilateral poses and completes cleanly', () => {
    const pose = poseById('warrior_2')!;
    const engine = PracticeSessionEngine.forSinglePose(pose, { ...DEFAULT_PREFERENCES, secondsPerBreath: 4 }, 2, 0);
    expect(engine.getState().currentSide).toBe('RIGHT');
    engine.onTick(POSE_TRANSITION_HOLD_MS, POSE_TRANSITION_HOLD_MS);
    expect(engine.getState().phase).toBe('HOLDING');

    // Finish right side (2 breaths * 4s = 8000ms)
    engine.onTick(8000, POSE_TRANSITION_HOLD_MS + 8000);
    expect(engine.getState().phase).toBe('SIDE_TRANSITION');
    expect(engine.getState().currentSide).toBe('LEFT');
    expect(engine.getState().activeSpokenCue).toBe(SWITCH_SIDES_CUE);

    // Finish side switch + left side hold
    engine.onTick(SIDE_TRANSITION_DURATION_MS, POSE_TRANSITION_HOLD_MS + 8000 + SIDE_TRANSITION_DURATION_MS);
    expect(engine.getState().phase).toBe('HOLDING');
    engine.onTick(8000, POSE_TRANSITION_HOLD_MS + 16000 + SIDE_TRANSITION_DURATION_MS);
    expect(engine.getState().phase).toBe('COMPLETED');
    expect(engine.getState().activeSpokenCue).toBe(PRACTICE_COMPLETE_CUE);
    expect(engine.getState().completedRecord).not.toBeNull();
  });
});

describe('Studio Neural Voice Audio Coverage', () => {
  it('resolves bundled warm neural MP3 clips for every routine step, alignment tip, preview, and system cue', () => {
    const posesMap = new Map(allPoses.map((p) => [p.id, p]));

    const mustResolve = (cue: string | null) => {
      expect(cue).toBeTruthy();
      const relUrl = resolveVoiceClipUrl(cue!);
      expect(relUrl, `Missing studio MP3 clip in voiceManifest for cue: "${cue}"`).toMatch(
        /^\.\/audio\/cues\/[a-f0-9]{12}\.mp3$/,
      );
    };

    mustResolve(VOICE_PREVIEW_CUE);
    mustResolve(SWITCH_SIDES_CUE);
    mustResolve(FINAL_BREATH_CUE);
    mustResolve(PRACTICE_COMPLETE_CUE);

    // Verify 100% of cues emitted across all 5 routines have bundled neural MP3s
    for (const routine of allRoutines) {
      const engine = PracticeSessionEngine.forRoutine(routine, posesMap, DEFAULT_PREFERENCES, 0);
      mustResolve(engine.getState().activeSpokenCue);
      for (let i = 0; i < engine.steps.length; i++) {
        const st = engine.getState();
        if (st.currentPose.alignmentTips[0]) mustResolve(st.currentPose.alignmentTips[0]);
        if (st.nextStepSpokenCue) mustResolve(st.nextStepSpokenCue);
        engine.nextStep(i * 1000);
        mustResolve(engine.getState().activeSpokenCue);
      }
    }

    // Verify 100% of single-pose launches have bundled neural MP3s
    for (const pose of allPoses) {
      const engine = PracticeSessionEngine.forSinglePose(pose, DEFAULT_PREFERENCES, pose.defaultBreaths, 0);
      mustResolve(engine.getState().activeSpokenCue);
    }

    expect(Object.keys(VOICE_CUE_MANIFEST).length).toBeGreaterThanOrEqual(150);
  });
});

describe('FK Animation & Streak Calculator', () => {
  it('interpolates skeletons smoothly via FK and animates Cat-Cow breathing', () => {
    const mountain = poseById('mountain')!.canonicalSkeleton;
    const upward = poseById('upward_salute')!.canonicalSkeleton;
    const mid = interpolateSkeletonFK(mountain, upward, 0.5);
    expect(Math.abs(mid.RIGHT_WRIST.x - mid.LEFT_WRIST.x)).toBeGreaterThan(0.8);

    const catCow = poseById('cat_cow')!.canonicalSkeleton;
    const inhale = applyBreathingMotion(catCow, 'cat_cow', 1);
    const exhale = applyBreathingMotion(catCow, 'cat_cow', 0);
    expect(inhale.NOSE.y).toBeLessThan(exhale.NOSE.y);
  });

  it('calculates daily practice streaks cleanly', () => {
    const mk = (iso: string) => ({
      id: iso,
      routineId: 'morning_sun_salutation_a',
      routineTitle: 'Sun Salutation A',
      chapter: 'MORNING' as const,
      completedAtEpochMs: new Date(`${iso}T10:00:00`).getTime(),
      durationSeconds: 480,
    });
    const sessions = [mk('2026-12-17'), mk('2026-12-16'), mk('2026-12-15')];
    expect(calculateStreakDays(sessions, '2026-12-17')).toBe(3);
    const stats = calculatePracticeStats(sessions, '2026-12-17');
    expect(stats.totalSessions).toBe(3);
    expect(stats.totalMinutes).toBe(24);
  });
});
