import { PoseLandmarkSmoother } from './oneEuroFilter';
import {
  angleDegrees,
  clamp,
  distance,
  midpoint,
  mirrorCanonicalSkeleton,
  mirrorRule,
  mirrorX,
  verticalTiltDegrees,
} from './poseGeometry';
import type {
  BodySide,
  CompleteSkeleton,
  CorrectionArrow,
  JointAngleRule,
  LandmarkMap,
  LandmarkType,
  Point2D,
  PoseEvaluationResult,
  PoseFrame,
  SegmentDiff,
  YogaPose,
} from './types';

export const MIN_TORSO_LENGTH = 0.04;
export const STANDING_VISIBILITY_THRESHOLD = 0.5;
export const FLOOR_VISIBILITY_THRESHOLD = 0.35;
export const FLOOR_LOW_VISIBILITY_CUTOFF = 0.5;
export const FLOOR_LOW_VISIBILITY_GRACE_MS = 2000;
export const MAX_CORRECTION_ARROWS = 2;
export const DEGREES_FOR_ZERO_RULE_SCORE = 40;
export const FRAMING_HINT_STEP_BACK = 'Step back slightly so your full mat is visible';

const FRAME_MIN_X = 0.03;
const FRAME_MAX_X = 0.97;
const FRAME_MIN_Y = 0.02;
const FRAME_MAX_Y = 0.98;

const CORE_TORSO_LANDMARKS: LandmarkType[] = [
  'LEFT_SHOULDER',
  'RIGHT_SHOULDER',
  'LEFT_HIP',
  'RIGHT_HIP',
];

const STANDING_LOWER_LANDMARKS: LandmarkType[] = [
  'LEFT_KNEE',
  'RIGHT_KNEE',
  'LEFT_ANKLE',
  'RIGHT_ANKLE',
];

interface RuleViolation {
  rule: JointAngleRule;
  severity: number;
  isTooSmall: boolean;
}

export class PoseDiffEvaluator {
  private readonly smoother: PoseLandmarkSmoother;
  private readonly enableSmoothing: boolean;

  private lastPoseId: string | null = null;
  private lastSide: BodySide | null = null;
  private lastMirrored: boolean | null = null;
  private lowVisibilityStartMs: number | null = null;

  constructor(smoother = new PoseLandmarkSmoother(), enableSmoothing = true) {
    this.smoother = smoother;
    this.enableSmoothing = enableSmoothing;
  }

  reset(): void {
    this.smoother.reset();
    this.lastPoseId = null;
    this.lastSide = null;
    this.lastMirrored = null;
    this.lowVisibilityStartMs = null;
  }

  evaluate(frame: PoseFrame, pose: YogaPose, side: BodySide = 'NONE'): PoseEvaluationResult {
    if (pose.id !== this.lastPoseId || side !== this.lastSide || frame.isMirrored !== this.lastMirrored) {
      this.smoother.reset();
      this.lowVisibilityStartMs = null;
      this.lastPoseId = pose.id;
      this.lastSide = side;
      this.lastMirrored = frame.isMirrored;
    }

    const orientedLandmarks: LandmarkMap = {};
    for (const [k, pt] of Object.entries(frame.landmarks) as Array<[LandmarkType, Point2D]>) {
      orientedLandmarks[k] = frame.isMirrored ? mirrorX(pt, 0.5) : pt;
    }
    const orientedFrame: PoseFrame = { ...frame, landmarks: orientedLandmarks };
    const processedFrame = this.enableSmoothing ? this.smoother.smooth(orientedFrame) : orientedFrame;
    const landmarks = processedFrame.landmarks;

    const shouldMirrorForSide = pose.isBilateral && side === 'LEFT';

    const leftShoulder = landmarks.LEFT_SHOULDER;
    const rightShoulder = landmarks.RIGHT_SHOULDER;
    const leftHip = landmarks.LEFT_HIP;
    const rightHip = landmarks.RIGHT_HIP;

    const midShoulder = leftShoulder && rightShoulder ? midpoint(leftShoulder, rightShoulder) : null;
    const midHip = leftHip && rightHip ? midpoint(leftHip, rightHip) : null;
    const torsoLength = midShoulder && midHip ? distance(midShoulder, midHip) : 0;

    const targetGhostLandmarks =
      midHip && torsoLength >= MIN_TORSO_LENGTH
        ? this.projectTargetGhost(pose.canonicalSkeleton, shouldMirrorForSide, midHip, torsoLength)
        : {};

    // Floor-pose low-visibility automatic graceful fallback after >= 2000ms
    if (pose.floorLowVisibility) {
      if (this.isCoreBelowFloorThreshold(landmarks)) {
        if (this.lowVisibilityStartMs === null || frame.timestampMs < this.lowVisibilityStartMs) {
          this.lowVisibilityStartMs = frame.timestampMs;
        } else if (frame.timestampMs - this.lowVisibilityStartMs >= FLOOR_LOW_VISIBILITY_GRACE_MS) {
          return {
            alignmentScore: 100,
            hasSafetyViolation: false,
            framingOk: true,
            framingHint: null,
            lowVisibilityFallback: true,
            userScreenLandmarks: landmarks,
            targetGhostLandmarks,
            segmentDiffs: [],
            correctionArrows: [],
            topSpokenCue: null,
            topCueRuleId: null,
          };
        }
      } else {
        this.lowVisibilityStartMs = null;
      }
    } else {
      this.lowVisibilityStartMs = null;
    }

    if (!midHip || !midShoulder || torsoLength < MIN_TORSO_LENGTH) {
      return {
        alignmentScore: 0,
        hasSafetyViolation: false,
        framingOk: false,
        framingHint: FRAMING_HINT_STEP_BACK,
        lowVisibilityFallback: false,
        userScreenLandmarks: landmarks,
        targetGhostLandmarks: {},
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: null,
        topCueRuleId: null,
      };
    }

    const minVisibility = pose.floorLowVisibility ? FLOOR_VISIBILITY_THRESHOLD : STANDING_VISIBILITY_THRESHOLD;
    if (!this.checkFraming(landmarks, pose, minVisibility)) {
      return {
        alignmentScore: 0,
        hasSafetyViolation: false,
        framingOk: false,
        framingHint: FRAMING_HINT_STEP_BACK,
        lowVisibilityFallback: false,
        userScreenLandmarks: landmarks,
        targetGhostLandmarks,
        segmentDiffs: [],
        correctionArrows: [],
        topSpokenCue: null,
        topCueRuleId: null,
      };
    }

    let weightedScoreSum = 0;
    let totalWeight = 0;
    let hasSafetyViolation = false;

    const segmentStates = new Map<string, SegmentDiff>();
    const violations: RuleViolation[] = [];

    for (const rawRule of pose.angleRules) {
      const rule = shouldMirrorForSide ? mirrorRule(rawRule) : rawRule;
      const measured = this.measureRuleAngle(rule, landmarks, minVisibility);
      if (measured === null) continue;

      const isTooSmall = measured < rule.minDegrees;
      const isTooLarge = measured > rule.maxDegrees;
      const severity = isTooSmall
        ? rule.minDegrees - measured
        : isTooLarge
          ? measured - rule.maxDegrees
          : 0;
      const isCompliant = severity <= 0;

      const weight = this.ruleWeight(rule);
      const ruleScore = isCompliant
        ? 100
        : clamp(100 - (severity / DEGREES_FOR_ZERO_RULE_SCORE) * 100, 0, 100);
      weightedScoreSum += ruleScore * weight;
      totalWeight += weight;

      if (!isCompliant && rule.isSafetyCritical) {
        hasSafetyViolation = true;
      }

      const key =
        rule.segmentStart < rule.segmentEnd
          ? `${rule.segmentStart}:${rule.segmentEnd}`
          : `${rule.segmentEnd}:${rule.segmentStart}`;
      const existing = segmentStates.get(key);
      if (!existing) {
        segmentStates.set(key, {
          start: rule.segmentStart,
          end: rule.segmentEnd,
          isAligned: isCompliant,
        });
      } else if (!isCompliant) {
        segmentStates.set(key, { ...existing, isAligned: false });
      }

      if (!isCompliant) {
        violations.push({ rule, severity, isTooSmall });
      }
    }

    const alignmentScore =
      totalWeight > 0 ? clamp(Math.round(weightedScoreSum / totalWeight), 0, 100) : 100;

    const sortedViolations = [...violations].sort((a, b) => {
      if (a.rule.priority !== b.rule.priority) return a.rule.priority - b.rule.priority;
      return b.severity - a.severity;
    });

    const correctionArrows: CorrectionArrow[] = [];
    for (const violation of sortedViolations.slice(0, MAX_CORRECTION_ARROWS)) {
      const rule = violation.rule;
      const fromScreen = landmarks[rule.arrowJoint] ?? landmarks[rule.vertex];
      if (!fromScreen) continue;
      const toScreen =
        targetGhostLandmarks[rule.arrowJoint] ?? targetGhostLandmarks[rule.vertex] ?? fromScreen;
      correctionArrows.push({
        ruleId: rule.id,
        joint: rule.arrowJoint,
        fromScreen,
        toScreen,
        shortLabel: violation.isTooSmall ? rule.tooSmallLabel : rule.tooLargeLabel,
        spokenCue: violation.isTooSmall ? rule.tooSmallCue : rule.tooLargeCue,
        priority: rule.priority,
        severity: violation.severity,
      });
    }

    const topViolation = sortedViolations[0];
    return {
      alignmentScore,
      hasSafetyViolation,
      framingOk: true,
      framingHint: null,
      lowVisibilityFallback: false,
      userScreenLandmarks: landmarks,
      targetGhostLandmarks,
      segmentDiffs: Array.from(segmentStates.values()),
      correctionArrows,
      topSpokenCue: topViolation
        ? topViolation.isTooSmall
          ? topViolation.rule.tooSmallCue
          : topViolation.rule.tooLargeCue
        : null,
      topCueRuleId: topViolation ? topViolation.rule.id : null,
    };
  }

  private projectTargetGhost(
    canonicalSkeleton: CompleteSkeleton,
    shouldMirrorForSide: boolean,
    hipMidpoint: Point2D,
    torsoLength: number,
  ): LandmarkMap {
    const canonical = shouldMirrorForSide
      ? mirrorCanonicalSkeleton(canonicalSkeleton)
      : canonicalSkeleton;
    const projected: LandmarkMap = {};
    for (const key of Object.keys(canonical) as LandmarkType[]) {
      const pt = canonical[key];
      projected[key] = {
        x: clamp(hipMidpoint.x + pt.x * torsoLength, 0, 1),
        y: clamp(hipMidpoint.y + pt.y * torsoLength, 0, 1),
        visibility: pt.visibility,
      };
    }
    return projected;
  }

  private isCoreBelowFloorThreshold(landmarks: LandmarkMap): boolean {
    const shouldersVisible =
      (landmarks.LEFT_SHOULDER?.visibility ?? 0) >= FLOOR_LOW_VISIBILITY_CUTOFF ||
      (landmarks.RIGHT_SHOULDER?.visibility ?? 0) >= FLOOR_LOW_VISIBILITY_CUTOFF;
    const hipsVisible =
      (landmarks.LEFT_HIP?.visibility ?? 0) >= FLOOR_LOW_VISIBILITY_CUTOFF ||
      (landmarks.RIGHT_HIP?.visibility ?? 0) >= FLOOR_LOW_VISIBILITY_CUTOFF;
    const avgCore =
      CORE_TORSO_LANDMARKS.reduce((acc, k) => acc + (landmarks[k]?.visibility ?? 0), 0) /
      CORE_TORSO_LANDMARKS.length;
    return !shouldersVisible || !hipsVisible || avgCore < FLOOR_LOW_VISIBILITY_CUTOFF;
  }

  private checkFraming(landmarks: LandmarkMap, pose: YogaPose, minVisibility: number): boolean {
    const inFrame = (pt: Point2D) =>
      pt.x >= FRAME_MIN_X && pt.x <= FRAME_MAX_X && pt.y >= FRAME_MIN_Y && pt.y <= FRAME_MAX_Y;

    for (const joint of CORE_TORSO_LANDMARKS) {
      const pt = landmarks[joint];
      if (!pt || pt.visibility < minVisibility || !inFrame(pt)) return false;
    }

    if (!pose.floorLowVisibility) {
      const nose = landmarks.NOSE;
      if (nose && (nose.visibility < minVisibility || !inFrame(nose))) return false;
      for (const joint of STANDING_LOWER_LANDMARKS) {
        const pt = landmarks[joint];
        if (!pt || pt.visibility < minVisibility || !inFrame(pt)) return false;
      }
    }
    return true;
  }

  private measureRuleAngle(
    rule: JointAngleRule,
    landmarks: LandmarkMap,
    minVisibility: number,
  ): number | null {
    const pointA = landmarks[rule.jointA];
    const vertex = landmarks[rule.vertex];
    if (!pointA || !vertex || pointA.visibility < minVisibility || vertex.visibility < minVisibility) {
      return null;
    }
    if (rule.verticalReference) {
      return verticalTiltDegrees(vertex, pointA);
    }
    const pointB = landmarks[rule.jointB];
    if (!pointB || pointB.visibility < minVisibility) return null;
    return angleDegrees(pointA, vertex, pointB);
  }

  private ruleWeight(rule: JointAngleRule): number {
    if (rule.isSafetyCritical || rule.priority <= 1) return 3;
    if (rule.priority === 2) return 2;
    return 1;
  }
}
