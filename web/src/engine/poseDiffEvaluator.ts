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

export const MIN_TORSO_LENGTH = 0.03;
export const STANDING_VISIBILITY_THRESHOLD = 0.3;
export const FLOOR_VISIBILITY_THRESHOLD = 0.22;
export const FLOOR_LOW_VISIBILITY_CUTOFF = 0.35;
export const FLOOR_LOW_VISIBILITY_GRACE_MS = 2000;
export const MAX_CORRECTION_ARROWS = 2;
export const DEGREES_FOR_ZERO_RULE_SCORE = 40;
export const FRAMING_HINT_STEP_BACK = 'Move slightly into camera view';

const FRAME_MIN_X = -0.02;
const FRAME_MAX_X = 1.02;
const FRAME_MIN_Y = -0.02;
const FRAME_MAX_Y = 1.02;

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
    const minVisibility = pose.floorLowVisibility
      ? FLOOR_VISIBILITY_THRESHOLD
      : STANDING_VISIBILITY_THRESHOLD;

    // Pick best available shoulder & hip anchors so side-profile yoga poses never get stuck!
    const leftShoulder = landmarks.LEFT_SHOULDER;
    const rightShoulder = landmarks.RIGHT_SHOULDER;
    const leftHip = landmarks.LEFT_HIP;
    const rightHip = landmarks.RIGHT_HIP;

    const visibleShoulders = [leftShoulder, rightShoulder].filter(
      (p): p is Point2D => !!p && p.visibility >= minVisibility,
    );
    const visibleHips = [leftHip, rightHip].filter(
      (p): p is Point2D => !!p && p.visibility >= minVisibility,
    );

    const midShoulder =
      visibleShoulders.length === 2
        ? midpoint(visibleShoulders[0], visibleShoulders[1])
        : (visibleShoulders[0] ?? (leftShoulder && rightShoulder ? midpoint(leftShoulder, rightShoulder) : leftShoulder ?? rightShoulder ?? null));

    const midHip =
      visibleHips.length === 2
        ? midpoint(visibleHips[0], visibleHips[1])
        : (visibleHips[0] ?? (leftHip && rightHip ? midpoint(leftHip, rightHip) : leftHip ?? rightHip ?? null));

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

    // Side-profile friendly framing: only fail if no person/torso is actually visible on screen
    const hasTorsoAnchor = visibleShoulders.length >= 1 && visibleHips.length >= 1;
    const anchorsInFrame =
      midShoulder !== null &&
      midHip !== null &&
      this.inFrame(midShoulder) &&
      this.inFrame(midHip) &&
      torsoLength >= MIN_TORSO_LENGTH;

    if (!hasTorsoAnchor || !anchorsInFrame) {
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
    return !shouldersVisible || !hipsVisible;
  }

  private inFrame(pt: Point2D): boolean {
    return pt.x >= FRAME_MIN_X && pt.x <= FRAME_MAX_X && pt.y >= FRAME_MIN_Y && pt.y <= FRAME_MAX_Y;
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
