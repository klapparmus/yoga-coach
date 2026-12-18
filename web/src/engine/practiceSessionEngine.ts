import { VoiceCueScheduler } from './voiceCueScheduler';
import type {
  BodySide,
  Chapter,
  PoseEvaluationResult,
  PracticePreferences,
  PracticeSessionRecord,
  YogaPose,
  YogaRoutine,
} from './types';
import { DEFAULT_PREFERENCES } from './types';

export type SessionPhase =
  | 'FRAMING_CHECK'
  | 'TRANSITIONING'
  | 'SIDE_TRANSITION'
  | 'ALIGNING'
  | 'HOLDING'
  | 'PAUSED'
  | 'COMPLETED';

export interface ExpandedStep {
  pose: YogaPose;
  side: BodySide;
  breaths: number;
  holdSecondsOverride: number | null;
  transitionCue: string;
  roundNumber: number;
  totalRounds: number;
  subRoundNumber: number;
  totalSubRounds: number;
  originalStepNumber: number;
}

export interface PracticeSessionUiState {
  routineId: string;
  routineTitle: string;
  chapter: Chapter;
  phase: SessionPhase;
  currentStepIndex: number;
  totalSteps: number;
  currentRound: number;
  totalRounds: number;
  currentPose: YogaPose;
  previousPose: YogaPose;
  currentSide: BodySide;
  previousSide: BodySide;
  nextStepSummary: string | null;
  transitionCue: string;
  transitionProgress: number; // 0..1 smooth FK pose-entry morph
  remainingBreaths: number;
  currentBreathNumber: number;
  totalBreaths: number;
  breathProgressFraction: number; // 0..1 across exact full hold duration
  breathCycleFraction: number; // 0..1 within current single breath (0..0.46 inhale, 0.46..1 exhale)
  isInhaling: boolean;
  exactHoldSeconds: number;
  remainingHoldSeconds: number;
  elapsedSeconds: number;
  isAligned: boolean;
  alignmentScore: number;
  latestEvaluation: PoseEvaluationResult | null;
  activeSpokenCue: string | null;
  lastSpeechEventId: number;
  playAlignedChimeEventId: number;
  playStepChimeEventId: number;
  cameraCoachEnabled: boolean;
  waitUntilAligned: boolean;
  showDiffOverlay: boolean;
  voiceEnabled: boolean;
  secondsPerBreath: 4 | 5 | 6;
  canManualOverrideTimer: boolean;
  completedRecord: PracticeSessionRecord | null;
}

export const ALIGN_ENTER_THRESHOLD = 80;
export const ALIGN_DROP_THRESHOLD = 68;
export const ALIGN_DROP_PERSISTENCE_MS = 1200;
export const FRAMING_OK_REQUIRED_MS = 600;
export const FRAMING_MAX_DURATION_MS = 5000;
export const SIDE_TRANSITION_DURATION_MS = 2200;
export const POSE_TRANSITION_FLOW_MS = 1400;
export const POSE_TRANSITION_HOLD_MS = 2200;
export const SWITCH_SIDES_CUE = 'Gently switch sides... now left side.';
const FRAMING_HINT_RULE_ID = 'framing_hint';

export function expandRoutine(routine: YogaRoutine, posesById: Map<string, YogaPose>): ExpandedStep[] {
  const totalRounds = Math.max(1, routine.rounds);
  const expanded: ExpandedStep[] = [];

  for (let round = 1; round <= totalRounds; round++) {
    for (const step of routine.steps) {
      const pose = posesById.get(step.poseId);
      if (!pose) {
        throw new Error(`Routine '${routine.id}' references unknown poseId '${step.poseId}'`);
      }
      const isBilateral = step.bilateralOverride ?? pose.isBilateral;
      const totalSubRounds = Math.max(1, step.subRounds);
      const safeBreaths = Math.max(1, step.breaths);

      for (let subRound = 1; subRound <= totalSubRounds; subRound++) {
        if (isBilateral) {
          expanded.push({
            pose,
            side: 'RIGHT',
            breaths: safeBreaths,
            holdSecondsOverride: step.holdSecondsOverride,
            transitionCue: step.transitionCue,
            roundNumber: round,
            totalRounds,
            subRoundNumber: subRound,
            totalSubRounds,
            originalStepNumber: step.stepNumber,
          });
          expanded.push({
            pose,
            side: 'LEFT',
            breaths: safeBreaths,
            holdSecondsOverride: step.holdSecondsOverride,
            transitionCue: step.transitionCue,
            roundNumber: round,
            totalRounds,
            subRoundNumber: subRound,
            totalSubRounds,
            originalStepNumber: step.stepNumber,
          });
        } else {
          expanded.push({
            pose,
            side: 'NONE',
            breaths: safeBreaths,
            holdSecondsOverride: step.holdSecondsOverride,
            transitionCue: step.transitionCue,
            roundNumber: round,
            totalRounds,
            subRoundNumber: subRound,
            totalSubRounds,
            originalStepNumber: step.stepNumber,
          });
        }
      }
    }
  }
  if (expanded.length === 0) throw new Error(`Routine '${routine.id}' expanded to zero steps`);
  return expanded;
}

export class PracticeSessionEngine {
  readonly routineId: string;
  readonly routineTitle: string;
  readonly chapter: Chapter;
  readonly steps: ExpandedStep[];

  private readonly startEpochMs: number;
  private readonly voiceCueScheduler: VoiceCueScheduler;

  private cameraCoachEnabled: boolean;
  private waitUntilAligned: boolean;
  private showDiffOverlay: boolean;
  private voiceEnabled: boolean;
  private secondsPerBreath: 4 | 5 | 6;

  private usedCameraCoachAnyTime: boolean;
  private framingCompletedOnce: boolean;

  private currentStepIndex = 0;
  private previousStepIndex = 0;
  private phase: SessionPhase;
  private phaseBeforePause: SessionPhase | null = null;

  private framingElapsedMs = 0;
  private framingOkSinceMs: number | null = null;
  private sideTransitionElapsedMs = 0;
  private poseTransitionElapsedMs = 0;

  private stepHoldElapsedMs = 0;
  private totalSessionElapsedMs = 0;
  private midHoldTipSpoken = false;
  private finalBreathCueSpoken = false;

  private isAligned = false;
  private alignmentScore = 0;
  private belowDropThresholdSinceMs: number | null = null;
  private manualTimerOverride = false;
  private latestEvaluation: PoseEvaluationResult | null = null;

  private alignmentScoreSum = 0;
  private alignmentScoreSamples = 0;

  private activeSpokenCue: string | null = null;
  private lastSpeechEventId = 0;
  private playAlignedChimeEventId = 0;
  private playStepChimeEventId = 0;
  private completedRecord: PracticeSessionRecord | null = null;

  constructor(params: {
    routineId: string;
    routineTitle: string;
    chapter: Chapter;
    steps: ExpandedStep[];
    preferences?: PracticePreferences;
    startEpochMs?: number;
    voiceCueScheduler?: VoiceCueScheduler;
  }) {
    if (params.steps.length === 0) throw new Error('PracticeSessionEngine requires at least one step');
    const prefs = params.preferences ?? DEFAULT_PREFERENCES;

    this.routineId = params.routineId;
    this.routineTitle = params.routineTitle;
    this.chapter = params.chapter;
    this.steps = params.steps;
    this.startEpochMs = params.startEpochMs ?? Date.now();
    this.voiceCueScheduler = params.voiceCueScheduler ?? new VoiceCueScheduler();

    this.cameraCoachEnabled = prefs.cameraCoachEnabled;
    this.waitUntilAligned = prefs.waitUntilAligned;
    this.showDiffOverlay = prefs.showDiffOverlay;
    this.voiceEnabled = prefs.voiceEnabled;
    this.secondsPerBreath = prefs.secondsPerBreath;

    this.usedCameraCoachAnyTime = this.cameraCoachEnabled;
    this.framingCompletedOnce = !this.cameraCoachEnabled;

    this.phase = this.cameraCoachEnabled ? 'FRAMING_CHECK' : 'TRANSITIONING';
    this.playStepChimeEventId = 1;

    const firstStep = this.steps[0];
    if (this.cameraCoachEnabled) {
      this.emitSpeech(`Step onto your mat when you're ready for ${firstStep.pose.englishName}.`);
    } else {
      this.emitSpeech(this.stepStartAnnouncement(firstStep));
    }
  }

  static forRoutine(
    routine: YogaRoutine,
    posesById: Map<string, YogaPose>,
    preferences: PracticePreferences = DEFAULT_PREFERENCES,
    startEpochMs = Date.now(),
  ): PracticeSessionEngine {
    return new PracticeSessionEngine({
      routineId: routine.id,
      routineTitle: routine.title,
      chapter: routine.chapter,
      steps: expandRoutine(routine, posesById),
      preferences,
      startEpochMs,
    });
  }

  static forSinglePose(
    pose: YogaPose,
    preferences: PracticePreferences = DEFAULT_PREFERENCES,
    breaths = pose.defaultBreaths,
    startEpochMs = Date.now(),
  ): PracticeSessionEngine {
    const safeBreaths = Math.max(1, breaths);
    const cue = pose.steps[0]?.instruction ?? `Ease gently into ${pose.englishName}.`;
    const singleSteps: ExpandedStep[] = pose.isBilateral
      ? [
          {
            pose,
            side: 'RIGHT',
            breaths: safeBreaths,
            holdSecondsOverride: null,
            transitionCue: cue,
            roundNumber: 1,
            totalRounds: 1,
            subRoundNumber: 1,
            totalSubRounds: 1,
            originalStepNumber: 1,
          },
          {
            pose,
            side: 'LEFT',
            breaths: safeBreaths,
            holdSecondsOverride: null,
            transitionCue: cue,
            roundNumber: 1,
            totalRounds: 1,
            subRoundNumber: 1,
            totalSubRounds: 1,
            originalStepNumber: 1,
          },
        ]
      : [
          {
            pose,
            side: 'NONE',
            breaths: safeBreaths,
            holdSecondsOverride: null,
            transitionCue: cue,
            roundNumber: 1,
            totalRounds: 1,
            subRoundNumber: 1,
            totalSubRounds: 1,
            originalStepNumber: 1,
          },
        ];

    return new PracticeSessionEngine({
      routineId: `single_${pose.id}`,
      routineTitle: pose.englishName,
      chapter: pose.chapter,
      steps: singleSteps,
      preferences,
      startEpochMs,
    });
  }

  getState(): PracticeSessionUiState {
    const step = this.steps[this.currentStepIndex];
    const prevStep = this.steps[this.previousStepIndex] ?? step;
    const totalBreaths = Math.max(1, step.breaths);
    const holdMs = this.currentStepHoldMs();
    const remainingMs = Math.max(0, holdMs - this.stepHoldElapsedMs);
    const remainingHoldSeconds = Math.max(0, Math.ceil(remainingMs / 1000));
    const remainingBreaths = this.computeRemainingBreaths();
    const breathProgressFraction = Math.min(1, Math.max(0, this.stepHoldElapsedMs / holdMs));

    // Exact breath cadence within the active hold
    const singleBreathMs = holdMs / totalBreaths;
    const breathCycleFraction =
      this.phase === 'HOLDING'
        ? (this.stepHoldElapsedMs % singleBreathMs) / singleBreathMs
        : 0;
    const isInhaling = breathCycleFraction < 0.46;
    const currentBreathNumber = Math.min(
      totalBreaths,
      Math.floor(this.stepHoldElapsedMs / singleBreathMs) + 1,
    );

    const transDur = this.currentTransitionDurationMs();
    let transitionProgress = 1;
    if (this.phase === 'TRANSITIONING') {
      transitionProgress = Math.min(1, this.poseTransitionElapsedMs / transDur);
    } else if (this.phase === 'SIDE_TRANSITION') {
      transitionProgress = Math.min(1, this.sideTransitionElapsedMs / SIDE_TRANSITION_DURATION_MS);
    }

    let nextStepSummary: string | null = null;
    if (this.currentStepIndex + 1 < this.steps.length) {
      const next = this.steps[this.currentStepIndex + 1];
      const nextSide = next.side === 'RIGHT' ? ' (Right)' : next.side === 'LEFT' ? ' (Left)' : '';
      nextStepSummary = `${next.pose.englishName}${nextSide}`;
    }

    const canManualOverrideTimer =
      this.phase === 'FRAMING_CHECK' ||
      this.phase === 'SIDE_TRANSITION' ||
      this.phase === 'TRANSITIONING' ||
      (this.phase === 'ALIGNING' && !this.manualTimerOverride);

    return {
      routineId: this.routineId,
      routineTitle: this.routineTitle,
      chapter: this.chapter,
      phase: this.phase,
      currentStepIndex: this.currentStepIndex,
      totalSteps: this.steps.length,
      currentRound: step.roundNumber,
      totalRounds: step.totalRounds,
      currentPose: step.pose,
      previousPose: prevStep.pose,
      currentSide: step.side,
      previousSide: prevStep.side,
      nextStepSummary,
      transitionCue: step.transitionCue,
      transitionProgress,
      remainingBreaths,
      currentBreathNumber,
      totalBreaths,
      breathProgressFraction,
      breathCycleFraction,
      isInhaling,
      exactHoldSeconds: Math.round(holdMs / 1000),
      remainingHoldSeconds,
      elapsedSeconds: Math.floor(this.totalSessionElapsedMs / 1000),
      isAligned: this.isAligned,
      alignmentScore: this.alignmentScore,
      latestEvaluation: this.latestEvaluation,
      activeSpokenCue: this.activeSpokenCue,
      lastSpeechEventId: this.lastSpeechEventId,
      playAlignedChimeEventId: this.playAlignedChimeEventId,
      playStepChimeEventId: this.playStepChimeEventId,
      cameraCoachEnabled: this.cameraCoachEnabled,
      waitUntilAligned: this.waitUntilAligned,
      showDiffOverlay: this.showDiffOverlay,
      voiceEnabled: this.voiceEnabled,
      secondsPerBreath: this.secondsPerBreath,
      canManualOverrideTimer,
      completedRecord: this.completedRecord,
    };
  }

  onPoseEvaluation(evalResult: PoseEvaluationResult, nowMs: number): PracticeSessionUiState {
    if (!this.cameraCoachEnabled || this.phase === 'PAUSED' || this.phase === 'COMPLETED') {
      return this.getState();
    }

    this.latestEvaluation = evalResult;
    this.alignmentScore = evalResult.alignmentScore;

    if (this.phase === 'FRAMING_CHECK') {
      if (evalResult.framingOk) {
        if (this.framingOkSinceMs === null || nowMs < this.framingOkSinceMs) {
          this.framingOkSinceMs = nowMs;
        } else if (nowMs - this.framingOkSinceMs >= FRAMING_OK_REQUIRED_MS) {
          this.finishFramingCheck();
        }
      } else {
        this.framingOkSinceMs = null;
      }
    } else if (this.phase === 'ALIGNING' || this.phase === 'HOLDING') {
      if (evalResult.framingOk) {
        this.alignmentScoreSum += evalResult.alignmentScore;
        this.alignmentScoreSamples += 1;
      }
      this.applyAlignmentHysteresis(evalResult, nowMs);
    }

    return this.getState();
  }

  onTick(deltaMs: number, nowMs: number): PracticeSessionUiState {
    if (deltaMs <= 0 || this.phase === 'PAUSED' || this.phase === 'COMPLETED') {
      return this.getState();
    }

    this.totalSessionElapsedMs += deltaMs;

    switch (this.phase) {
      case 'FRAMING_CHECK': {
        this.framingElapsedMs += deltaMs;
        if (this.framingElapsedMs >= FRAMING_MAX_DURATION_MS) {
          this.finishFramingCheck();
        }
        break;
      }
      case 'TRANSITIONING': {
        this.poseTransitionElapsedMs += deltaMs;
        if (this.poseTransitionElapsedMs >= this.currentTransitionDurationMs()) {
          this.poseTransitionElapsedMs = this.currentTransitionDurationMs();
          this.phase = this.defaultPostTransitionPhase();
        }
        break;
      }
      case 'SIDE_TRANSITION': {
        this.sideTransitionElapsedMs += deltaMs;
        if (this.sideTransitionElapsedMs >= SIDE_TRANSITION_DURATION_MS) {
          this.sideTransitionElapsedMs = SIDE_TRANSITION_DURATION_MS;
          this.phase = this.defaultPostTransitionPhase();
        }
        break;
      }
      case 'ALIGNING': {
        if (!this.cameraCoachEnabled || !this.waitUntilAligned || this.manualTimerOverride) {
          this.phase = 'HOLDING';
          this.advanceHoldTimer(deltaMs, nowMs);
        }
        break;
      }
      case 'HOLDING': {
        this.advanceHoldTimer(deltaMs, nowMs);
        break;
      }
      default:
        break;
    }

    return this.getState();
  }

  togglePause(): PracticeSessionUiState {
    if (this.phase === 'COMPLETED') return this.getState();
    if (this.phase === 'PAUSED') {
      this.phase = this.phaseBeforePause ?? this.defaultPostTransitionPhase();
      this.phaseBeforePause = null;
      this.belowDropThresholdSinceMs = null;
      this.framingOkSinceMs = null;
    } else {
      this.phaseBeforePause = this.phase;
      this.phase = 'PAUSED';
    }
    return this.getState();
  }

  pauseForInterruption(): PracticeSessionUiState {
    if (this.phase !== 'PAUSED' && this.phase !== 'COMPLETED') {
      this.phaseBeforePause = this.phase;
      this.phase = 'PAUSED';
    }
    return this.getState();
  }

  nextStep(nowMs = Date.now()): PracticeSessionUiState {
    if (this.phase === 'COMPLETED') return this.getState();
    if (this.currentStepIndex + 1 >= this.steps.length) {
      this.completeSession(nowMs);
      return this.getState();
    }

    const prevStep = this.steps[this.currentStepIndex];
    this.previousStepIndex = this.currentStepIndex;
    this.currentStepIndex += 1;
    const next = this.steps[this.currentStepIndex];
    this.resetStepTracking();
    this.framingCompletedOnce = true;
    this.playStepChimeEventId += 1;

    const targetPhase: SessionPhase = this.isBilateralSideSwitch(prevStep, next)
      ? 'SIDE_TRANSITION'
      : 'TRANSITIONING';
    if (this.phase === 'PAUSED') {
      this.phaseBeforePause = targetPhase;
    } else {
      this.phase = targetPhase;
    }

    this.emitStepTransitionSpeech(prevStep, next);
    return this.getState();
  }

  previousStep(): PracticeSessionUiState {
    if (this.phase === 'COMPLETED') return this.getState();
    this.previousStepIndex = this.currentStepIndex;
    if (this.currentStepIndex > 0) {
      this.currentStepIndex -= 1;
    }
    this.resetStepTracking();
    this.framingCompletedOnce = true;
    this.playStepChimeEventId += 1;

    const targetPhase: SessionPhase = 'TRANSITIONING';
    if (this.phase === 'PAUSED') {
      this.phaseBeforePause = targetPhase;
    } else {
      this.phase = targetPhase;
    }

    this.emitSpeech(this.stepStartAnnouncement(this.steps[this.currentStepIndex]));
    return this.getState();
  }

  overrideStartTimer(): PracticeSessionUiState {
    if (this.phase === 'COMPLETED' || this.phase === 'PAUSED') return this.getState();
    this.framingCompletedOnce = true;
    this.framingOkSinceMs = null;
    this.sideTransitionElapsedMs = SIDE_TRANSITION_DURATION_MS;
    this.poseTransitionElapsedMs = this.currentTransitionDurationMs();
    this.manualTimerOverride = true;
    this.phase = 'HOLDING';

    const remaining = this.computeRemainingBreaths();
    const unit = remaining === 1 ? 'breath' : 'breaths';
    this.emitSpeech(`Hold gently for ${remaining} ${unit}.`);
    return this.getState();
  }

  toggleDiffOverlay(): PracticeSessionUiState {
    this.showDiffOverlay = !this.showDiffOverlay;
    return this.getState();
  }

  toggleVoice(): PracticeSessionUiState {
    this.voiceEnabled = !this.voiceEnabled;
    if (!this.voiceEnabled) this.activeSpokenCue = null;
    return this.getState();
  }

  setSecondsPerBreath(seconds: 4 | 5 | 6): PracticeSessionUiState {
    this.secondsPerBreath = seconds;
    return this.getState();
  }

  setWaitUntilAligned(enabled: boolean): PracticeSessionUiState {
    this.waitUntilAligned = enabled;
    if (!enabled && this.phase === 'ALIGNING') {
      this.phase = 'HOLDING';
    }
    return this.getState();
  }

  setCameraCoachEnabled(enabled: boolean): PracticeSessionUiState {
    if (this.cameraCoachEnabled === enabled) return this.getState();
    this.cameraCoachEnabled = enabled;

    if (enabled) {
      this.usedCameraCoachAnyTime = true;
      const targetPhase: SessionPhase = !this.framingCompletedOnce
        ? ((this.framingElapsedMs = 0), (this.framingOkSinceMs = null), 'FRAMING_CHECK')
        : this.waitUntilAligned && !this.manualTimerOverride && !this.isAligned
          ? 'ALIGNING'
          : 'HOLDING';

      if (this.phase === 'PAUSED') {
        this.phaseBeforePause = targetPhase;
      } else if (this.phase !== 'COMPLETED' && this.phase !== 'SIDE_TRANSITION') {
        this.phase = targetPhase;
      }
    } else {
      this.latestEvaluation = null;
      this.alignmentScore = 0;
      this.isAligned = false;
      this.belowDropThresholdSinceMs = null;
      this.framingOkSinceMs = null;

      if (this.phase === 'PAUSED') {
        if (this.phaseBeforePause === 'FRAMING_CHECK' || this.phaseBeforePause === 'ALIGNING') {
          this.phase = 'HOLDING';
          this.phaseBeforePause = null;
        }
      } else if (this.phase === 'FRAMING_CHECK' || this.phase === 'ALIGNING') {
        this.phase = 'HOLDING';
      }

      if (this.phase !== 'COMPLETED') {
        this.emitSpeech(`Guided schematic mode. Breathe softly in ${this.steps[this.currentStepIndex].pose.englishName}.`);
      }
    }
    return this.getState();
  }

  private finishFramingCheck(): void {
    this.framingCompletedOnce = true;
    this.framingOkSinceMs = null;
    this.phase = this.defaultPostTransitionPhase();
    this.emitSpeech(this.stepStartAnnouncement(this.steps[this.currentStepIndex]));
  }

  private applyAlignmentHysteresis(evalResult: PoseEvaluationResult, nowMs: number): void {
    const meetsEnter =
      evalResult.lowVisibilityFallback ||
      (evalResult.framingOk &&
        evalResult.alignmentScore >= ALIGN_ENTER_THRESHOLD &&
        !evalResult.hasSafetyViolation);
    const meetsDrop =
      !evalResult.lowVisibilityFallback &&
      (!evalResult.framingOk ||
        evalResult.alignmentScore < ALIGN_DROP_THRESHOLD ||
        evalResult.hasSafetyViolation);

    if (!this.isAligned) {
      this.belowDropThresholdSinceMs = null;
      if (meetsEnter) {
        this.isAligned = true;
        this.playAlignedChimeEventId += 1;
        if (this.phase === 'ALIGNING') {
          this.phase = 'HOLDING';
        }
        const cue = this.voiceCueScheduler.onAligned(this.computeRemainingBreaths());
        if (cue) this.emitSpeech(cue);
      } else {
        const ruleId = evalResult.topCueRuleId ?? (!evalResult.framingOk ? FRAMING_HINT_RULE_ID : null);
        const text = evalResult.topSpokenCue ?? evalResult.framingHint;
        const cue = this.voiceCueScheduler.onViolation(ruleId, text, nowMs);
        if (cue) this.emitSpeech(cue);
      }
    } else if (meetsDrop) {
      if (this.belowDropThresholdSinceMs === null || nowMs < this.belowDropThresholdSinceMs) {
        this.belowDropThresholdSinceMs = nowMs;
      } else if (nowMs - this.belowDropThresholdSinceMs >= ALIGN_DROP_PERSISTENCE_MS) {
        this.isAligned = false;
        this.belowDropThresholdSinceMs = null;
        if (this.waitUntilAligned && !this.manualTimerOverride && this.phase === 'HOLDING') {
          this.phase = 'ALIGNING';
        }
        const ruleId = evalResult.topCueRuleId ?? (!evalResult.framingOk ? FRAMING_HINT_RULE_ID : null);
        const text = evalResult.topSpokenCue ?? evalResult.framingHint;
        const cue = this.voiceCueScheduler.onViolation(ruleId, text, nowMs);
        if (cue) this.emitSpeech(cue);
      }
    } else {
      this.belowDropThresholdSinceMs = null;
    }
  }

  private advanceHoldTimer(deltaMs: number, nowMs: number): void {
    this.stepHoldElapsedMs += deltaMs;
    const targetHoldMs = this.currentStepHoldMs();

    // Calm mid-hold alignment whisper & gentle final-breath cue on longer holds (guided schematic mode)
    if (!this.cameraCoachEnabled && targetHoldMs >= 24000) {
      const step = this.steps[this.currentStepIndex];
      if (!this.midHoldTipSpoken && this.stepHoldElapsedMs >= targetHoldMs * 0.48) {
        this.midHoldTipSpoken = true;
        const tip = step.pose.alignmentTips[0];
        if (tip) {
          this.emitSpeech(tip);
        }
      }
      if (!this.finalBreathCueSpoken && targetHoldMs - this.stepHoldElapsedMs <= this.secondsPerBreath * 1000) {
        this.finalBreathCueSpoken = true;
        this.emitSpeech('One last slow, deep breath here.');
      }
    }

    if (this.stepHoldElapsedMs >= targetHoldMs) {
      if (this.currentStepIndex + 1 >= this.steps.length) {
        this.completeSession(nowMs);
      } else {
        this.advanceToNextStepAutomatically();
      }
    }
  }

  private advanceToNextStepAutomatically(): void {
    const prevStep = this.steps[this.currentStepIndex];
    this.previousStepIndex = this.currentStepIndex;
    this.currentStepIndex += 1;
    const next = this.steps[this.currentStepIndex];
    this.resetStepTracking();
    this.playStepChimeEventId += 1;

    if (this.isBilateralSideSwitch(prevStep, next)) {
      this.phase = 'SIDE_TRANSITION';
      this.sideTransitionElapsedMs = 0;
      this.emitSpeech(SWITCH_SIDES_CUE);
    } else {
      this.phase = 'TRANSITIONING';
      this.poseTransitionElapsedMs = 0;
      this.emitStepTransitionSpeech(prevStep, next);
    }
  }

  private completeSession(nowMs: number): void {
    this.phase = 'COMPLETED';
    this.phaseBeforePause = null;
    this.stepHoldElapsedMs = this.currentStepHoldMs();
    this.playAlignedChimeEventId += 1;

    const averageAlignment =
      this.alignmentScoreSamples > 0
        ? Math.min(100, Math.max(0, Math.round(this.alignmentScoreSum / this.alignmentScoreSamples)))
        : null;

    const completedAt =
      this.startEpochMs > 0 ? this.startEpochMs + this.totalSessionElapsedMs : nowMs;

    this.completedRecord = {
      id: `${this.routineId}_${completedAt}`,
      routineId: this.routineId,
      routineTitle: this.routineTitle,
      chapter: this.chapter,
      completedAtEpochMs: completedAt,
      durationSeconds: Math.floor(this.totalSessionElapsedMs / 1000),
      averageAlignmentPercent: averageAlignment,
      usedCameraCoach: this.usedCameraCoachAnyTime,
    };

    this.emitSpeech('Practice complete... take a soft breath in, and carry this stillness with you.');
  }

  private resetStepTracking(): void {
    this.stepHoldElapsedMs = 0;
    this.sideTransitionElapsedMs = 0;
    this.poseTransitionElapsedMs = 0;
    this.midHoldTipSpoken = false;
    this.finalBreathCueSpoken = false;
    this.isAligned = false;
    this.belowDropThresholdSinceMs = null;
    this.manualTimerOverride = false;
    this.voiceCueScheduler.resetForStep();
  }

  private defaultPostTransitionPhase(): SessionPhase {
    return this.cameraCoachEnabled && this.waitUntilAligned ? 'ALIGNING' : 'HOLDING';
  }

  private currentTransitionDurationMs(): number {
    const step = this.steps[this.currentStepIndex];
    return step.breaths <= 1 && !step.holdSecondsOverride
      ? POSE_TRANSITION_FLOW_MS
      : POSE_TRANSITION_HOLD_MS;
  }

  private isBilateralSideSwitch(prev: ExpandedStep, next: ExpandedStep): boolean {
    return prev.pose.id === next.pose.id && prev.side === 'RIGHT' && next.side === 'LEFT';
  }

  private emitStepTransitionSpeech(prev: ExpandedStep, next: ExpandedStep): void {
    let text: string;
    if (this.isBilateralSideSwitch(prev, next)) {
      text = SWITCH_SIDES_CUE;
    } else if (next.roundNumber > prev.roundNumber) {
      text = `Round ${next.roundNumber} of ${next.totalRounds}... ${next.pose.englishName}${this.sideSuffix(next.side)}.`;
    } else if (next.roundNumber > 1 && next.breaths <= 1) {
      // Unhurried, concise breath-to-movement flow on rounds 2..5 of Sun Salutation
      text = `${next.pose.englishName}.`;
    } else {
      text = this.stepStartAnnouncement(next);
    }
    this.emitSpeech(text);
  }

  private stepStartAnnouncement(step: ExpandedStep): string {
    const sideText = this.sideSuffix(step.side);
    const cue = step.transitionCue.trim();
    if (cue) {
      return `${step.pose.englishName}${sideText}... ${cue}`;
    }
    const unit = step.breaths === 1 ? 'breath' : 'breaths';
    return `${step.pose.englishName}${sideText}... breathe steadily for ${step.breaths} ${unit}.`;
  }

  private sideSuffix(side: BodySide): string {
    if (side === 'RIGHT') return ', right side';
    if (side === 'LEFT') return ', left side';
    return '';
  }

  private emitSpeech(cue: string): void {
    if (!this.voiceEnabled) return;
    this.activeSpokenCue = cue;
    this.lastSpeechEventId += 1;
  }

  private currentStepHoldMs(): number {
    const step = this.steps[this.currentStepIndex];
    const holdSeconds = Math.max(1, step.holdSecondsOverride ?? step.breaths * this.secondsPerBreath);
    return holdSeconds * 1000;
  }

  private computeRemainingBreaths(): number {
    const step = this.steps[this.currentStepIndex];
    const totalBreaths = Math.max(1, step.breaths);
    const holdMs = this.currentStepHoldMs();
    const remainingMs = Math.max(0, holdMs - this.stepHoldElapsedMs);
    if (remainingMs === 0) return 0;
    const msPerBreath = holdMs / totalBreaths;
    return Math.min(totalBreaths, Math.max(0, Math.ceil(remainingMs / msPerBreath)));
  }
}
