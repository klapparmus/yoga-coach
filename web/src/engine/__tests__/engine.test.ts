import { describe, expect, it } from 'vitest';
import {
  allPoses,
  allRoutines,
  estimateRoutineExactSeconds,
  poseById,
  routineForChapter,
  searchPoses,
} from '../catalog';
import { PoseDiffEvaluator } from '../poseDiffEvaluator';
import {
  applyBreathingMotion,
  interpolateSkeletonFK,
  mirrorCanonicalSkeleton,
} from '../poseGeometry';
import {
  ALIGN_DROP_PERSISTENCE_MS,
  POSE_TRANSITION_FLOW_MS,
  POSE_TRANSITION_HOLD_MS,
  PracticeSessionEngine,
  expandRoutine,
} from '../practiceSessionEngine';
import { calculatePracticeStats, calculateStreakDays } from '../streakCalculator';
import type { LandmarkMap, LandmarkType, PoseFrame, PracticePreferences } from '../types';
import { DEFAULT_PREFERENCES } from '../types';
import { VoiceCueScheduler } from '../voiceCueScheduler';

function projectCanonicalToScreen(poseId: string, mirrorLeft = false): LandmarkMap {
  const pose = poseById(poseId)!;
  const skel = mirrorLeft ? mirrorCanonicalSkeleton(pose.canonicalSkeleton) : pose.canonicalSkeleton;
  const out: LandmarkMap = {};
  for (const k of Object.keys(skel) as LandmarkType[]) {
    out[k] = {
      x: 0.5 + skel[k].x * 0.22,
      y: 0.5 + skel[k].y * 0.22,
      visibility: 0.99,
    };
  }
  return out;
}

describe('Yoga Coach Catalog & Exact Guided Durations', () => {
  it('loads all 35 poses and 5 routines with complete 17-landmark skeletons and angle rules', () => {
    expect(allPoses).toHaveLength(35);
    expect(allRoutines).toHaveLength(5);
    for (const pose of allPoses) {
      expect(Object.keys(pose.canonicalSkeleton)).toHaveLength(17);
      expect(pose.angleRules.length).toBeGreaterThanOrEqual(2);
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

    // Exact duration at 5s/breath includes 8*5=40s Pigeon per side + 90s Corpse Pose
    const exactEvening = estimateRoutineExactSeconds(evening, 5);
    expect(exactEvening).toBeGreaterThanOrEqual(460);
  });

  it('waits full transition duration AND full exact hold duration before advancing to next pose', () => {
    const posesMap = new Map(allPoses.map((p) => [p.id, p]));
    const afternoon = routineForChapter('AFTERNOON');
    const prefs: PracticePreferences = {
      ...DEFAULT_PREFERENCES,
      cameraCoachEnabled: false,
      secondsPerBreath: 5,
    };
    const engine = PracticeSessionEngine.forRoutine(afternoon, posesMap, prefs, 1000);

    // Step 1 is Mountain Pose (3 breaths = 15s exact hold)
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
      { ...DEFAULT_PREFERENCES, cameraCoachEnabled: false, secondsPerBreath: 5 },
      0,
    );
    engine.onTick(POSE_TRANSITION_FLOW_MS, POSE_TRANSITION_FLOW_MS);
    expect(engine.getState().phase).toBe('HOLDING');
    expect(engine.getState().exactHoldSeconds).toBe(5);
  });
});

describe('PoseDiffEvaluator, Hysteresis & Anti-Spam Voice Coach', () => {
  it('scores canonical Warrior II >= 80% on both Right and mirrored Left sides', () => {
    const evaluator = new PoseDiffEvaluator(undefined, false);
    const warrior2 = poseById('warrior_2')!;

    const rightFrame: PoseFrame = {
      timestampMs: 100,
      landmarks: projectCanonicalToScreen('warrior_2', false),
      isMirrored: false,
    };
    const rightRes = evaluator.evaluate(rightFrame, warrior2, 'RIGHT');
    expect(rightRes.framingOk).toBe(true);
    expect(rightRes.alignmentScore).toBeGreaterThanOrEqual(80);
    expect(rightRes.correctionArrows).toHaveLength(0);

    const leftFrame: PoseFrame = {
      timestampMs: 200,
      landmarks: projectCanonicalToScreen('warrior_2', true),
      isMirrored: false,
    };
    const leftRes = evaluator.evaluate(leftFrame, warrior2, 'LEFT');
    expect(leftRes.framingOk).toBe(true);
    expect(leftRes.alignmentScore).toBeGreaterThanOrEqual(80);
  });

  it('produces <= 2 coral correction arrows on misaligned Warrior II knee', () => {
    const evaluator = new PoseDiffEvaluator(undefined, false);
    const warrior2 = poseById('warrior_2')!;
    const landmarks = projectCanonicalToScreen('warrior_2', false);
    // Straighten front knee severely
    landmarks.RIGHT_KNEE = {
      x: (landmarks.RIGHT_HIP!.x + landmarks.RIGHT_ANKLE!.x) * 0.5,
      y: (landmarks.RIGHT_HIP!.y + landmarks.RIGHT_ANKLE!.y) * 0.5,
      visibility: 0.99,
    };
    const res = evaluator.evaluate({ timestampMs: 100, landmarks, isMirrored: false }, warrior2, 'RIGHT');
    expect(res.alignmentScore).toBeLessThan(85);
    expect(res.correctionArrows.length).toBeGreaterThan(0);
    expect(res.correctionArrows.length).toBeLessThanOrEqual(2);
  });

  it('triggers graceful floor low-visibility fallback after 2000ms continuous low visibility', () => {
    const evaluator = new PoseDiffEvaluator(undefined, false);
    const corpse = poseById('corpse')!;
    const occluded: LandmarkMap = {
      LEFT_SHOULDER: { x: 0.3, y: 0.5, visibility: 0.2 },
      RIGHT_SHOULDER: { x: 0.35, y: 0.5, visibility: 0.2 },
      LEFT_HIP: { x: 0.55, y: 0.5, visibility: 0.2 },
      RIGHT_HIP: { x: 0.6, y: 0.5, visibility: 0.2 },
    };
    const r1 = evaluator.evaluate({ timestampMs: 1000, landmarks: occluded, isMirrored: false }, corpse);
    expect(r1.lowVisibilityFallback).toBe(false);
    const r2 = evaluator.evaluate({ timestampMs: 3100, landmarks: occluded, isMirrored: false }, corpse);
    expect(r2.lowVisibilityFallback).toBe(true);
    expect(r2.alignmentScore).toBe(100);
  });

  it('accepts side-profile poses where far-side limbs are occluded without getting stuck on framing', () => {
    const evaluator = new PoseDiffEvaluator(undefined, false);
    const warrior2 = poseById('warrior_2')!;
    const sideProfile: LandmarkMap = {
      RIGHT_SHOULDER: { x: 0.48, y: 0.30, visibility: 0.85 },
      LEFT_SHOULDER: { x: 0.45, y: 0.31, visibility: 0.15 }, // occluded far shoulder
      RIGHT_HIP: { x: 0.50, y: 0.54, visibility: 0.82 },
      LEFT_HIP: { x: 0.48, y: 0.54, visibility: 0.12 }, // occluded far hip
      RIGHT_KNEE: { x: 0.62, y: 0.72, visibility: 0.75 },
      RIGHT_ANKLE: { x: 0.62, y: 0.90, visibility: 0.40 },
      LEFT_KNEE: { x: 0.36, y: 0.72, visibility: 0.18 },
      LEFT_ANKLE: { x: 0.28, y: 0.90, visibility: 0.10 },
    };
    const res = evaluator.evaluate(
      { timestampMs: 100, landmarks: sideProfile, isMirrored: false },
      warrior2,
      'RIGHT',
    );
    expect(res.framingOk).toBe(true);
    expect(res.framingHint).toBeNull();
  });

  it('enforces 1800ms persistence and 9000ms calm cooldown in VoiceCueScheduler', () => {
    const scheduler = new VoiceCueScheduler();
    expect(scheduler.onViolation('r1', 'Soften your knee.', 1000)).toBeNull();
    expect(scheduler.onViolation('r1', 'Soften your knee.', 2500)).toBeNull();
    expect(scheduler.onViolation('r1', 'Soften your knee.', 2850)).toBe('Soften your knee.');
    expect(scheduler.onViolation('r1', 'Soften your knee.', 9000)).toBeNull(); // calm 9s cooldown
    expect(scheduler.onViolation('r1', 'Soften your knee.', 11900)).toBe('Soften your knee.');
    expect(scheduler.onAligned(5)).toContain('5 breaths');
    expect(scheduler.onAligned(5)).toBeNull(); // single confirmation per step
  });

  it('applies 80%/68% alignment hysteresis and 1200ms drop persistence', () => {
    const engine = PracticeSessionEngine.forSinglePose(
      poseById('mountain')!,
      { ...DEFAULT_PREFERENCES, cameraCoachEnabled: true, waitUntilAligned: true },
      3,
      0,
    );
    // Pass framing check
    engine.onPoseEvaluation(
      {
        alignmentScore: 85,
        hasSafetyViolation: false,
        framingOk: true,
        framingHint: null,
        lowVisibilityFallback: false,
        userScreenLandmarks: {},
        targetGhostLandmarks: {},
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: null,
        topCueRuleId: null,
      },
      100,
    );
    engine.onPoseEvaluation(
      {
        alignmentScore: 85,
        hasSafetyViolation: false,
        framingOk: true,
        framingHint: null,
        lowVisibilityFallback: false,
        userScreenLandmarks: {},
        targetGhostLandmarks: {},
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: null,
        topCueRuleId: null,
      },
      800,
    );
    expect(engine.getState().phase).toBe('ALIGNING');

    // Enter aligned at 82%
    engine.onPoseEvaluation(
      {
        alignmentScore: 82,
        hasSafetyViolation: false,
        framingOk: true,
        framingHint: null,
        lowVisibilityFallback: false,
        userScreenLandmarks: {},
        targetGhostLandmarks: {},
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: null,
        topCueRuleId: null,
      },
      1000,
    );
    expect(engine.getState().isAligned).toBe(true);
    expect(engine.getState().phase).toBe('HOLDING');

    // Dip to 72% (between 68 and 80) stays aligned!
    engine.onPoseEvaluation(
      {
        alignmentScore: 72,
        hasSafetyViolation: false,
        framingOk: true,
        framingHint: null,
        lowVisibilityFallback: false,
        userScreenLandmarks: {},
        targetGhostLandmarks: {},
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: null,
        topCueRuleId: null,
      },
      3000,
    );
    expect(engine.getState().isAligned).toBe(true);

    // Dip below 68% requires 1200ms continuous persistence before dropping
    engine.onPoseEvaluation(
      {
        alignmentScore: 60,
        hasSafetyViolation: false,
        framingOk: true,
        framingHint: null,
        lowVisibilityFallback: false,
        userScreenLandmarks: {},
        targetGhostLandmarks: {},
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: 'Stack your shoulders.',
        topCueRuleId: 'torso',
      },
      4000,
    );
    expect(engine.getState().isAligned).toBe(true);
    engine.onPoseEvaluation(
      {
        alignmentScore: 60,
        hasSafetyViolation: false,
        framingOk: true,
        framingHint: null,
        lowVisibilityFallback: false,
        userScreenLandmarks: {},
        targetGhostLandmarks: {},
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: 'Stack your shoulders.',
        topCueRuleId: 'torso',
      },
      4000 + ALIGN_DROP_PERSISTENCE_MS + 50,
    );
    expect(engine.getState().isAligned).toBe(false);
    expect(engine.getState().phase).toBe('ALIGNING');
  });
});

describe('FK Animation & Streak Calculator', () => {
  it('interpolates skeletons smoothly via FK and animates Cat-Cow breathing', () => {
    const mountain = poseById('mountain')!.canonicalSkeleton;
    const upward = poseById('upward_salute')!.canonicalSkeleton;
    const mid = interpolateSkeletonFK(mountain, upward, 0.5);
    // Outward sweep means wrists widen beyond body midline instead of collapsing to x=0
    expect(Math.abs(mid.RIGHT_WRIST.x - mid.LEFT_WRIST.x)).toBeGreaterThan(0.8);

    const catCow = poseById('cat_cow')!.canonicalSkeleton;
    const inhale = applyBreathingMotion(catCow, 'cat_cow', 1);
    const exhale = applyBreathingMotion(catCow, 'cat_cow', 0);
    expect(inhale.NOSE.y).toBeLessThan(exhale.NOSE.y);
  });

  it('calculates daily practice streaks cleanly', () => {
    const mk = (iso: string, align: number | null) => ({
      id: iso,
      routineId: 'morning_sun_salutation_a',
      routineTitle: 'Sun Salutation A',
      chapter: 'MORNING' as const,
      completedAtEpochMs: new Date(`${iso}T10:00:00`).getTime(),
      durationSeconds: 480,
      averageAlignmentPercent: align,
      usedCameraCoach: align !== null,
    });
    const sessions = [mk('2026-12-17', 88), mk('2026-12-16', 84), mk('2026-12-15', null)];
    expect(calculateStreakDays(sessions, '2026-12-17')).toBe(3);
    const stats = calculatePracticeStats(sessions, '2026-12-17');
    expect(stats.totalSessions).toBe(3);
    expect(stats.totalMinutes).toBe(24);
    expect(stats.averageAlignmentPercent).toBe(86);
  });
});
