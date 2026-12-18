export type Chapter = 'MORNING' | 'AFTERNOON' | 'EVENING' | 'DETOX' | 'RESTORE';

export type BodySide = 'NONE' | 'RIGHT' | 'LEFT';

export type LandmarkType =
  | 'NOSE'
  | 'LEFT_SHOULDER'
  | 'RIGHT_SHOULDER'
  | 'LEFT_ELBOW'
  | 'RIGHT_ELBOW'
  | 'LEFT_WRIST'
  | 'RIGHT_WRIST'
  | 'LEFT_HIP'
  | 'RIGHT_HIP'
  | 'LEFT_KNEE'
  | 'RIGHT_KNEE'
  | 'LEFT_ANKLE'
  | 'RIGHT_ANKLE'
  | 'LEFT_HEEL'
  | 'RIGHT_HEEL'
  | 'LEFT_FOOT_INDEX'
  | 'RIGHT_FOOT_INDEX';

export const LANDMARK_MEDIAPIPE_INDEX: Record<LandmarkType, number> = {
  NOSE: 0,
  LEFT_SHOULDER: 11,
  RIGHT_SHOULDER: 12,
  LEFT_ELBOW: 13,
  RIGHT_ELBOW: 14,
  LEFT_WRIST: 15,
  RIGHT_WRIST: 16,
  LEFT_HIP: 23,
  RIGHT_HIP: 24,
  LEFT_KNEE: 25,
  RIGHT_KNEE: 26,
  LEFT_ANKLE: 27,
  RIGHT_ANKLE: 28,
  LEFT_HEEL: 29,
  RIGHT_HEEL: 30,
  LEFT_FOOT_INDEX: 31,
  RIGHT_FOOT_INDEX: 32,
};

export const ALL_LANDMARKS = Object.keys(LANDMARK_MEDIAPIPE_INDEX) as LandmarkType[];

export interface Point2D {
  x: number;
  y: number;
  visibility: number;
}

export type LandmarkMap = Partial<Record<LandmarkType, Point2D>>;
export type CompleteSkeleton = Record<LandmarkType, Point2D>;

export interface PoseFrame {
  timestampMs: number;
  landmarks: LandmarkMap;
  isMirrored: boolean;
}

export interface JointAngleRule {
  id: string;
  jointA: LandmarkType;
  vertex: LandmarkType;
  jointB: LandmarkType;
  minDegrees: number;
  maxDegrees: number;
  priority: number;
  tooSmallCue: string;
  tooLargeCue: string;
  tooSmallLabel: string;
  tooLargeLabel: string;
  arrowJoint: LandmarkType;
  segmentStart: LandmarkType;
  segmentEnd: LandmarkType;
  isSafetyCritical: boolean;
  verticalReference: boolean;
}

export interface PoseStepInstruction {
  stepNumber: number;
  instruction: string;
  silhouettePoseKey: string;
}

export interface YogaPose {
  id: string;
  englishName: string;
  sanskritName: string;
  chapter: Chapter;
  defaultBreaths: number;
  holdDurationLabel: string;
  isBilateral: boolean;
  floorLowVisibility: boolean;
  steps: PoseStepInstruction[];
  alignmentTips: string[];
  canonicalSkeleton: CompleteSkeleton;
  angleRules: JointAngleRule[];
}

export interface RoutineStep {
  stepNumber: number;
  poseId: string;
  breaths: number;
  holdSecondsOverride: number | null;
  bilateralOverride: boolean | null;
  transitionCue: string;
  subRounds: number;
}

export interface YogaRoutine {
  id: string;
  chapter: Chapter;
  title: string;
  subtitle: string;
  estimatedMinutes: number;
  rounds: number;
  steps: RoutineStep[];
}

export interface SegmentDiff {
  start: LandmarkType;
  end: LandmarkType;
  isAligned: boolean;
}

export interface CorrectionArrow {
  ruleId: string;
  joint: LandmarkType;
  fromScreen: Point2D;
  toScreen: Point2D;
  shortLabel: string;
  spokenCue: string;
  priority: number;
  severity: number;
}

export interface PoseEvaluationResult {
  alignmentScore: number;
  hasSafetyViolation: boolean;
  framingOk: boolean;
  framingHint: string | null;
  lowVisibilityFallback: boolean;
  userScreenLandmarks: LandmarkMap;
  targetGhostLandmarks: LandmarkMap;
  segmentDiffs: SegmentDiff[];
  correctionArrows: CorrectionArrow[];
  topSpokenCue: string | null;
  topCueRuleId: string | null;
}

export interface PracticePreferences {
  cameraCoachEnabled: boolean;
  waitUntilAligned: boolean;
  secondsPerBreath: 4 | 5 | 6;
  voiceEnabled: boolean;
  showDiffOverlay: boolean;
  soundChimesEnabled: boolean;
}

export const DEFAULT_PREFERENCES: PracticePreferences = {
  cameraCoachEnabled: true,
  waitUntilAligned: false,
  secondsPerBreath: 5,
  voiceEnabled: true,
  showDiffOverlay: true,
  soundChimesEnabled: true,
};

export interface PracticeSessionRecord {
  id: string;
  routineId: string;
  routineTitle: string;
  chapter: Chapter;
  completedAtEpochMs: number;
  durationSeconds: number;
  averageAlignmentPercent: number | null;
  usedCameraCoach: boolean;
}

export interface ChapterPalette {
  chapter: Chapter;
  num: string;
  displayName: string;
  tagline: string;
  canvas: string;
  card: string;
  tab: string;
  accent: string;
  onAccent: string;
  outline: string;
  rootHz: number;
}

export const BRAND_COLORS = {
  silhouetteNavy: '#1E325C',
  alignedEmerald: '#22C55E',
  misalignedCoral: '#EF4444',
  textPrimary: '#1C2434',
  textSecondary: '#4B5563',
  hudDarkGlass: 'rgba(20, 30, 43, 0.84)',
  warningAmber: '#F59E0B',
} as const;

export const CHAPTER_ORDER: Chapter[] = ['MORNING', 'AFTERNOON', 'EVENING', 'DETOX', 'RESTORE'];

export const CHAPTER_PALETTES: Record<Chapter, ChapterPalette> = {
  MORNING: {
    chapter: 'MORNING',
    num: '01',
    displayName: 'Morning',
    tagline: 'Awaken & Energize',
    canvas: '#F4EFE4',
    card: '#FAF7F0',
    tab: '#EFE7D6',
    accent: '#C94A38',
    onAccent: '#FFFFFF',
    outline: '#D8CEB8',
    rootHz: 293.66, // D4
  },
  AFTERNOON: {
    chapter: 'AFTERNOON',
    num: '02',
    displayName: 'Afternoon',
    tagline: 'Reset & Focus',
    canvas: '#EBF0E6',
    card: '#F6F9F4',
    tab: '#C8D3BE',
    accent: '#3D6B35',
    onAccent: '#FFFFFF',
    outline: '#B4C3A8',
    rootHz: 329.63, // E4
  },
  EVENING: {
    chapter: 'EVENING',
    num: '03',
    displayName: 'Evening',
    tagline: 'Ground & Unwind',
    canvas: '#DCE4EA',
    card: '#F2F6F9',
    tab: '#C5CFD6',
    accent: '#2B3E6B',
    onAccent: '#FFFFFF',
    outline: '#B0BDC7',
    rootHz: 261.63, // C4
  },
  DETOX: {
    chapter: 'DETOX',
    num: '04',
    displayName: 'Detox',
    tagline: 'Twist & Refresh',
    canvas: '#F3E2D8',
    card: '#FAF2ED',
    tab: '#E5C6B3',
    accent: '#C13D2E',
    onAccent: '#FFFFFF',
    outline: '#D6B39D',
    rootHz: 277.18, // C#4
  },
  RESTORE: {
    chapter: 'RESTORE',
    num: '05',
    displayName: 'Restore',
    tagline: 'Soften & Recover',
    canvas: '#EDE1EA',
    card: '#F8F2F7',
    tab: '#CFAFC6',
    accent: '#7A2E5C',
    onAccent: '#FFFFFF',
    outline: '#C19BB6',
    rootHz: 220.0, // A3
  },
};
