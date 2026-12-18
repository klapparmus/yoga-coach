import type { CompleteSkeleton, JointAngleRule, LandmarkType, Point2D } from './types';

const EPSILON = 1e-6;

export const STANDARD_SKELETON_CONNECTIONS: ReadonlyArray<readonly [LandmarkType, LandmarkType]> = [
  // Torso box
  ['LEFT_SHOULDER', 'RIGHT_SHOULDER'],
  ['LEFT_SHOULDER', 'LEFT_HIP'],
  ['RIGHT_SHOULDER', 'RIGHT_HIP'],
  ['LEFT_HIP', 'RIGHT_HIP'],
  // Upper & lower arms
  ['LEFT_SHOULDER', 'LEFT_ELBOW'],
  ['LEFT_ELBOW', 'LEFT_WRIST'],
  ['RIGHT_SHOULDER', 'RIGHT_ELBOW'],
  ['RIGHT_ELBOW', 'RIGHT_WRIST'],
  // Upper & lower legs
  ['LEFT_HIP', 'LEFT_KNEE'],
  ['LEFT_KNEE', 'LEFT_ANKLE'],
  ['RIGHT_HIP', 'RIGHT_KNEE'],
  ['RIGHT_KNEE', 'RIGHT_ANKLE'],
  // Neck-nose frame
  ['NOSE', 'LEFT_SHOULDER'],
  ['NOSE', 'RIGHT_SHOULDER'],
];

export function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

export function easeInOutCubic(t: number): number {
  const c = clamp(t, 0, 1);
  return c < 0.5 ? 4 * c * c * c : 1 - Math.pow(-2 * c + 2, 3) / 2;
}

export function angleDegrees(a: Point2D, vertex: Point2D, b: Point2D): number {
  const v1x = a.x - vertex.x;
  const v1y = a.y - vertex.y;
  const v2x = b.x - vertex.x;
  const v2y = b.y - vertex.y;

  const mag1 = Math.hypot(v1x, v1y);
  const mag2 = Math.hypot(v2x, v2y);
  if (mag1 < EPSILON || mag2 < EPSILON || !Number.isFinite(mag1) || !Number.isFinite(mag2)) {
    return 0;
  }

  const dot = v1x * v2x + v1y * v2y;
  const cosTheta = clamp(dot / (mag1 * mag2), -1, 1);
  return (Math.acos(cosTheta) * 180) / Math.PI;
}

export function verticalTiltDegrees(vertex: Point2D, top: Point2D): number {
  const vx = top.x - vertex.x;
  const vy = top.y - vertex.y;
  const mag = Math.hypot(vx, vy);
  if (mag < EPSILON || !Number.isFinite(mag)) {
    return 0;
  }
  const cosTheta = clamp(-vy / mag, -1, 1);
  return (Math.acos(cosTheta) * 180) / Math.PI;
}

export function distance(a: Point2D, b: Point2D): number {
  return Math.hypot(b.x - a.x, b.y - a.y);
}

export function midpoint(a: Point2D, b: Point2D): Point2D {
  return {
    x: (a.x + b.x) * 0.5,
    y: (a.y + b.y) * 0.5,
    visibility: Math.min(a.visibility, b.visibility),
  };
}

export function mirrorX(point: Point2D, axisX = 0.5): Point2D {
  return { ...point, x: 2 * axisX - point.x };
}

const MIRROR_MAP: Record<LandmarkType, LandmarkType> = {
  NOSE: 'NOSE',
  LEFT_SHOULDER: 'RIGHT_SHOULDER',
  RIGHT_SHOULDER: 'LEFT_SHOULDER',
  LEFT_ELBOW: 'RIGHT_ELBOW',
  RIGHT_ELBOW: 'LEFT_ELBOW',
  LEFT_WRIST: 'RIGHT_WRIST',
  RIGHT_WRIST: 'LEFT_WRIST',
  LEFT_HIP: 'RIGHT_HIP',
  RIGHT_HIP: 'LEFT_HIP',
  LEFT_KNEE: 'RIGHT_KNEE',
  RIGHT_KNEE: 'LEFT_KNEE',
  LEFT_ANKLE: 'RIGHT_ANKLE',
  RIGHT_ANKLE: 'LEFT_ANKLE',
  LEFT_HEEL: 'RIGHT_HEEL',
  RIGHT_HEEL: 'LEFT_HEEL',
  LEFT_FOOT_INDEX: 'RIGHT_FOOT_INDEX',
  RIGHT_FOOT_INDEX: 'LEFT_FOOT_INDEX',
};

export function mirrorLandmarkType(landmark: LandmarkType): LandmarkType {
  return MIRROR_MAP[landmark];
}

export function mirrorCanonicalSkeleton(skeleton: CompleteSkeleton): CompleteSkeleton {
  const mirrored = {} as CompleteSkeleton;
  for (const key of Object.keys(skeleton) as LandmarkType[]) {
    mirrored[mirrorLandmarkType(key)] = mirrorX(skeleton[key], 0);
  }
  return mirrored;
}

export function mirrorRule(rule: JointAngleRule): JointAngleRule {
  return {
    ...rule,
    jointA: mirrorLandmarkType(rule.jointA),
    vertex: mirrorLandmarkType(rule.vertex),
    jointB: mirrorLandmarkType(rule.jointB),
    arrowJoint: mirrorLandmarkType(rule.arrowJoint),
    segmentStart: mirrorLandmarkType(rule.segmentStart),
    segmentEnd: mirrorLandmarkType(rule.segmentEnd),
  };
}

function lerp(a: number, b: number, t: number): number {
  return a + (b - a) * t;
}

function lerpAngle(a1: number, a2: number, t: number, preferSign = 0): number {
  let diff = ((a2 - a1 + Math.PI) % (2 * Math.PI)) - Math.PI;
  if (diff < -Math.PI) diff += 2 * Math.PI;
  // Break exact 180-degree flips smoothly toward the anatomically outward arc
  if (Math.abs(Math.abs(diff) - Math.PI) < 0.22 && preferSign !== 0) {
    diff = preferSign * Math.abs(diff);
  }
  return a1 + diff * t;
}

function lerpBone(
  parent1: Point2D,
  child1: Point2D,
  parent2: Point2D,
  child2: Point2D,
  newParent: Point2D,
  t: number,
  preferSign = 0,
): Point2D {
  const dx1 = child1.x - parent1.x;
  const dy1 = child1.y - parent1.y;
  const dx2 = child2.x - parent2.x;
  const dy2 = child2.y - parent2.y;
  const len1 = Math.hypot(dx1, dy1);
  const len2 = Math.hypot(dx2, dy2);
  if (len1 < 1e-4 || len2 < 1e-4) {
    return {
      x: lerp(child1.x, child2.x, t),
      y: lerp(child1.y, child2.y, t),
      visibility: 1,
    };
  }
  const ang1 = Math.atan2(dy1, dx1);
  const ang2 = Math.atan2(dy2, dx2);
  const ang = lerpAngle(ang1, ang2, t, preferSign);
  const len = lerp(len1, len2, t);
  return {
    x: newParent.x + Math.cos(ang) * len,
    y: newParent.y + Math.sin(ang) * len,
    visibility: 1,
  };
}

/**
 * Bone-length-preserving Forward Kinematics (FK) pose morphing between two canonical skeletons.
 * Limbs sweep gracefully along natural arcs rather than shrinking linearly through the torso.
 */
export function interpolateSkeletonFK(
  from: CompleteSkeleton,
  to: CompleteSkeleton,
  rawT: number,
): CompleteSkeleton {
  const t = easeInOutCubic(rawT);
  if (t <= 0) return from;
  if (t >= 1) return to;

  const hipMid1 = midpoint(from.LEFT_HIP, from.RIGHT_HIP);
  const hipMid2 = midpoint(to.LEFT_HIP, to.RIGHT_HIP);
  const shMid1 = midpoint(from.LEFT_SHOULDER, from.RIGHT_SHOULDER);
  const shMid2 = midpoint(to.LEFT_SHOULDER, to.RIGHT_SHOULDER);

  const hipMid: Point2D = {
    x: lerp(hipMid1.x, hipMid2.x, t),
    y: lerp(hipMid1.y, hipMid2.y, t),
    visibility: 1,
  };
  const shMid = lerpBone(hipMid1, shMid1, hipMid2, shMid2, hipMid, t);

  // Interpolate shoulder & hip half-widths smoothly in local frame
  const lHip = lerpBone(hipMid1, from.LEFT_HIP, hipMid2, to.LEFT_HIP, hipMid, t);
  const rHip = lerpBone(hipMid1, from.RIGHT_HIP, hipMid2, to.RIGHT_HIP, hipMid, t);
  const lSh = lerpBone(shMid1, from.LEFT_SHOULDER, shMid2, to.LEFT_SHOULDER, shMid, t);
  const rSh = lerpBone(shMid1, from.RIGHT_SHOULDER, shMid2, to.RIGHT_SHOULDER, shMid, t);
  const nose = lerpBone(shMid1, from.NOSE, shMid2, to.NOSE, shMid, t);

  // Arms: prefer outward sweep (+1 for left arm swinging up-left, -1 for right arm swinging up-right)
  const lElbow = lerpBone(from.LEFT_SHOULDER, from.LEFT_ELBOW, to.LEFT_SHOULDER, to.LEFT_ELBOW, lSh, t, 1);
  const lWrist = lerpBone(from.LEFT_ELBOW, from.LEFT_WRIST, to.LEFT_ELBOW, to.LEFT_WRIST, lElbow, t, 1);
  const rElbow = lerpBone(from.RIGHT_SHOULDER, from.RIGHT_ELBOW, to.RIGHT_SHOULDER, to.RIGHT_ELBOW, rSh, t, -1);
  const rWrist = lerpBone(from.RIGHT_ELBOW, from.RIGHT_WRIST, to.RIGHT_ELBOW, to.RIGHT_WRIST, rElbow, t, -1);

  // Legs & feet
  const lKnee = lerpBone(from.LEFT_HIP, from.LEFT_KNEE, to.LEFT_HIP, to.LEFT_KNEE, lHip, t);
  const lAnkle = lerpBone(from.LEFT_KNEE, from.LEFT_ANKLE, to.LEFT_KNEE, to.LEFT_ANKLE, lKnee, t);
  const lHeel = lerpBone(from.LEFT_ANKLE, from.LEFT_HEEL, to.LEFT_ANKLE, to.LEFT_HEEL, lAnkle, t);
  const lFoot = lerpBone(from.LEFT_ANKLE, from.LEFT_FOOT_INDEX, to.LEFT_ANKLE, to.LEFT_FOOT_INDEX, lAnkle, t);

  const rKnee = lerpBone(from.RIGHT_HIP, from.RIGHT_KNEE, to.RIGHT_HIP, to.RIGHT_KNEE, rHip, t);
  const rAnkle = lerpBone(from.RIGHT_KNEE, from.RIGHT_ANKLE, to.RIGHT_KNEE, to.RIGHT_ANKLE, rKnee, t);
  const rHeel = lerpBone(from.RIGHT_ANKLE, from.RIGHT_HEEL, to.RIGHT_ANKLE, to.RIGHT_HEEL, rAnkle, t);
  const rFoot = lerpBone(from.RIGHT_ANKLE, from.RIGHT_FOOT_INDEX, to.RIGHT_ANKLE, to.RIGHT_FOOT_INDEX, rAnkle, t);

  return {
    NOSE: nose,
    LEFT_SHOULDER: lSh,
    RIGHT_SHOULDER: rSh,
    LEFT_ELBOW: lElbow,
    RIGHT_ELBOW: rElbow,
    LEFT_WRIST: lWrist,
    RIGHT_WRIST: rWrist,
    LEFT_HIP: lHip,
    RIGHT_HIP: rHip,
    LEFT_KNEE: lKnee,
    RIGHT_KNEE: rKnee,
    LEFT_ANKLE: lAnkle,
    RIGHT_ANKLE: rAnkle,
    LEFT_HEEL: lHeel,
    RIGHT_HEEL: rHeel,
    LEFT_FOOT_INDEX: lFoot,
    RIGHT_FOOT_INDEX: rFoot,
  };
}

/**
 * Applies gentle, anatomically natural breathing motion during pose holds,
 * including a full smooth Cow (inhale arch) <-> Cat (exhale round) spinal wave for cat_cow.
 */
export function applyBreathingMotion(
  skeleton: CompleteSkeleton,
  poseId: string,
  breathPhase01: number, // 0 = exhaled, 1 = inhaled
): CompleteSkeleton {
  const out = {} as CompleteSkeleton;
  for (const key of Object.keys(skeleton) as LandmarkType[]) {
    out[key] = { ...skeleton[key] };
  }

  if (poseId === 'cat_cow') {
    // Smooth Cow (inhale: chest/gaze lift, belly softens down) <-> Cat (exhale: spine rounds up, chin tucks)
    const wave = (breathPhase01 - 0.5) * 2; // -1 (Cat) .. +1 (Cow)
    out.NOSE = { ...out.NOSE, y: out.NOSE.y - wave * 0.22, x: out.NOSE.x + wave * 0.05 };
    out.LEFT_SHOULDER = { ...out.LEFT_SHOULDER, y: out.LEFT_SHOULDER.y + wave * 0.07 };
    out.RIGHT_SHOULDER = { ...out.RIGHT_SHOULDER, y: out.RIGHT_SHOULDER.y + wave * 0.07 };
    out.LEFT_HIP = { ...out.LEFT_HIP, y: out.LEFT_HIP.y - wave * 0.06 };
    out.RIGHT_HIP = { ...out.RIGHT_HIP, y: out.RIGHT_HIP.y - wave * 0.06 };
    return out;
  }

  // Subtle living ribcage/chest expansion (~2.4% of torso unit) on inhale
  const lift = -0.028 * breathPhase01;
  const upperKeys: LandmarkType[] = [
    'NOSE',
    'LEFT_SHOULDER',
    'RIGHT_SHOULDER',
    'LEFT_ELBOW',
    'RIGHT_ELBOW',
    'LEFT_WRIST',
    'RIGHT_WRIST',
  ];
  for (const k of upperKeys) {
    out[k] = { ...out[k], y: out[k].y + lift };
  }
  return out;
}
