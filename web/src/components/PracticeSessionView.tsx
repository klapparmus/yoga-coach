import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Bell,
  BellOff,
  ChevronLeft,
  ChevronRight,
  Pause,
  Play,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import {
  acquireScreenWakeLock,
  playSingingBowl,
  preloadCalmCue,
  primeYogaAudio,
  releaseScreenWakeLock,
  speakCalmCue,
  stopSpeech,
} from '../audio/chillVoiceAndChimes';
import { allPoses } from '../engine/catalog';
import { mirrorLandmarkType } from '../engine/poseGeometry';
import { FINAL_BREATH_CUE, PracticeSessionEngine } from '../engine/practiceSessionEngine';
import type { PracticeSessionUiState } from '../engine/practiceSessionEngine';
import type {
  LandmarkType,
  PracticePreferences,
  PracticeSessionRecord,
  YogaPose,
  YogaRoutine,
} from '../engine/types';
import { CHAPTER_PALETTES } from '../engine/types';
import { BreathRing } from './BreathRing';
import { SchematicCanvas } from './SchematicCanvas';

export interface PracticeSessionViewProps {
  routine?: YogaRoutine;
  singlePose?: YogaPose;
  preferences: PracticePreferences;
  onUpdatePreferences: (patch: Partial<PracticePreferences>) => void;
  onComplete: (record: PracticeSessionRecord) => void;
  onExit: () => void;
}

export const PracticeSessionView: React.FC<PracticeSessionViewProps> = ({
  routine,
  singlePose,
  preferences,
  onUpdatePreferences,
  onComplete,
  onExit,
}) => {
  const posesById = useMemo(() => new Map(allPoses.map((p) => [p.id, p])), []);

  const engineRef = useRef<PracticeSessionEngine | null>(null);
  if (!engineRef.current) {
    engineRef.current = routine
      ? PracticeSessionEngine.forRoutine(routine, posesById, preferences, Date.now())
      : PracticeSessionEngine.forSinglePose(singlePose!, preferences, singlePose!.defaultBreaths, Date.now());
  }

  const [ui, setUi] = useState<PracticeSessionUiState>(() => engineRef.current!.getState());

  const lastSpeechIdRef = useRef(0);
  const lastCompleteChimeRef = useRef(0);
  const lastStepChimeRef = useRef(0);
  const completedSentRef = useRef(false);

  const pal = CHAPTER_PALETTES[ui.chapter];

  // Prime warm voice audio & keep screen awake throughout guided yoga
  useEffect(() => {
    primeYogaAudio();
    void acquireScreenWakeLock();

    const onVisChange = () => {
      if (document.hidden && engineRef.current) {
        setUi(engineRef.current.pauseForInterruption());
        stopSpeech();
      } else if (!document.hidden) {
        void acquireScreenWakeLock();
      }
    };
    document.addEventListener('visibilitychange', onVisChange);

    return () => {
      document.removeEventListener('visibilitychange', onVisChange);
      stopSpeech();
      void releaseScreenWakeLock();
    };
  }, []);

  // Preload upcoming step + mid-hold alignment whisper MP3s for instant transitions
  useEffect(() => {
    if (!ui.voiceEnabled) return;
    preloadCalmCue(ui.nextStepSpokenCue);
    preloadCalmCue(ui.currentPose.alignmentTips[0]);
    preloadCalmCue(FINAL_BREATH_CUE);
  }, [ui.currentStepIndex, ui.voiceEnabled, ui.nextStepSpokenCue, ui.currentPose.alignmentTips]);

  // Warm studio voice cues & singing-bowl chimes triggered reactively from session engine events
  useEffect(() => {
    if (ui.lastSpeechEventId !== lastSpeechIdRef.current) {
      lastSpeechIdRef.current = ui.lastSpeechEventId;
      if (ui.voiceEnabled && ui.activeSpokenCue) {
        speakCalmCue(ui.activeSpokenCue);
      }
    }
    if (ui.playCompleteChimeEventId !== lastCompleteChimeRef.current) {
      lastCompleteChimeRef.current = ui.playCompleteChimeEventId;
      if (preferences.soundChimesEnabled) {
        playSingingBowl(pal.rootHz, 'complete');
      }
    }
    if (ui.playStepChimeEventId !== lastStepChimeRef.current) {
      lastStepChimeRef.current = ui.playStepChimeEventId;
      if (preferences.soundChimesEnabled) {
        playSingingBowl(pal.rootHz, 'step');
      }
    }
    if (ui.phase === 'COMPLETED' && ui.completedRecord && !completedSentRef.current) {
      completedSentRef.current = true;
      onComplete(ui.completedRecord);
    }
  }, [ui, preferences.soundChimesEnabled, pal.rootHz, onComplete]);

  // Buttery 60 FPS continuous clock loop
  useEffect(() => {
    let rafId = 0;
    let lastTs = performance.now();

    const frameLoop = (now: number) => {
      const engine = engineRef.current;
      if (!engine) return;

      const deltaMs = Math.min(120, Math.max(0, now - lastTs));
      lastTs = now;

      const nextState = engine.onTick(deltaMs, Date.now());
      setUi(nextState);

      if (nextState.phase !== 'COMPLETED') {
        rafId = requestAnimationFrame(frameLoop);
      }
    };

    rafId = requestAnimationFrame(frameLoop);
    return () => cancelAnimationFrame(rafId);
  }, []);

  const focusJoints = useMemo<LandmarkType[]>(() => {
    const raw = Array.from(new Set(ui.currentPose.angleRules.map((r) => r.arrowJoint))).slice(0, 2);
    return ui.currentSide === 'LEFT' ? raw.map(mirrorLandmarkType) : raw;
  }, [ui.currentPose, ui.currentSide]);

  const handleToggleVoice = () => {
    if (!engineRef.current) return;
    const next = !ui.voiceEnabled;
    if (!next) stopSpeech();
    onUpdatePreferences({ voiceEnabled: next });
    setUi(engineRef.current.toggleVoice());
  };

  const handleToggleChimes = () => {
    const next = !preferences.soundChimesEnabled;
    onUpdatePreferences({ soundChimesEnabled: next });
    if (next) playSingingBowl(pal.rootHz, 'step');
  };

  const handleBreathPace = (pace: 4 | 5 | 6) => {
    if (!engineRef.current) return;
    onUpdatePreferences({ secondsPerBreath: pace });
    setUi(engineRef.current.setSecondsPerBreath(pace));
  };

  const overallProgress =
    (ui.currentStepIndex + (ui.phase === 'HOLDING' ? ui.breathProgressFraction : 0)) /
    Math.max(1, ui.totalSteps);

  const sideBadge =
    ui.currentSide === 'RIGHT' ? 'Right Side' : ui.currentSide === 'LEFT' ? 'Left Side' : null;

  const breathPhaseLabel =
    ui.phase === 'PAUSED'
      ? 'Paused'
      : ui.phase === 'TRANSITIONING'
        ? 'Flowing into pose…'
        : ui.phase === 'SIDE_TRANSITION'
          ? 'Switching sides…'
          : ui.isInhaling
            ? 'Inhale slowly…'
            : 'Exhale gently…';

  // Smooth gliding dot position across the inhale/exhale breath pacing bar
  const breathDotPercent =
    ui.phase === 'HOLDING'
      ? ui.breathCycleFraction < 0.46
        ? (ui.breathCycleFraction / 0.46) * 100
        : (1 - (ui.breathCycleFraction - 0.46) / 0.54) * 100
      : 0;

  return (
    <section className="practice-shell mode-schematic">
      {/* Top Practice Bar */}
      <header className="practice-topbar">
        <button id="practice-exit-btn" className="icon-pill-btn" onClick={onExit} aria-label="Exit practice">
          <X size={18} />
          <span>End</span>
        </button>

        <div className="practice-meta">
          <span className="practice-chapter-tag">{pal.displayName}</span>
          <span className="practice-step-counter">
            Step {ui.currentStepIndex + 1} / {ui.totalSteps}
            {ui.totalRounds > 1 ? ` · Round ${ui.currentRound}/${ui.totalRounds}` : ''}
          </span>
        </div>

        <div className="practice-top-actions">
          <button
            id="practice-chimes-toggle"
            className="icon-btn"
            onClick={handleToggleChimes}
            aria-label={preferences.soundChimesEnabled ? 'Mute singing bowls' : 'Enable singing bowls'}
            title={preferences.soundChimesEnabled ? 'Mute singing bowls' : 'Enable singing bowls'}
          >
            {preferences.soundChimesEnabled ? <Bell size={18} /> : <BellOff size={18} />}
          </button>

          <button
            id="practice-voice-toggle"
            className="icon-btn"
            onClick={handleToggleVoice}
            aria-label={ui.voiceEnabled ? 'Mute voice guide' : 'Enable voice guide'}
            title={ui.voiceEnabled ? 'Mute voice guide' : 'Enable voice guide'}
          >
            {ui.voiceEnabled ? <Volume2 size={18} /> : <VolumeX size={18} />}
          </button>
        </div>
      </header>

      {/* Global Routine Progress Bar */}
      <div className="practice-progress-track" aria-label="Routine progress">
        <div
          className="practice-progress-fill"
          style={{ width: `${Math.max(1.5, overallProgress * 100)}%` }}
        />
      </div>

      {/* Smooth 60 FPS Editorial Guided Training Stage */}
      <div className="schematic-stage-grid">
        <div className="stage-card schematic-visual-card">
          <div className="stage-card-badges">
            <span className="chip-subtle">Guided Practice</span>
            {sideBadge && <span className="chip-accent">{sideBadge}</span>}
          </div>

          <div className="schematic-canvas-wrap">
            <SchematicCanvas
              poseId={ui.currentPose.id}
              skeleton={ui.currentPose.canonicalSkeleton}
              previousSkeleton={ui.previousPose.canonicalSkeleton}
              side={ui.currentSide}
              previousSide={ui.previousSide}
              transitionProgress={ui.transitionProgress}
              chapter={ui.chapter}
              focusJoints={focusJoints}
              breathCycleFraction={ui.breathCycleFraction}
              showAura={true}
              showMat={true}
            />
          </div>

          {/* Smooth real-time Inhale / Exhale gliding breath wave bar */}
          <div className="breath-wave-container">
            <div className="breath-wave-labels">
              <span className={ui.phase === 'HOLDING' && ui.isInhaling ? 'active' : ''}>
                {breathPhaseLabel}
              </span>
              <span>
                Breath {ui.currentBreathNumber} of {ui.totalBreaths}
              </span>
            </div>
            <div className="breath-wave-track">
              <div
                className="breath-wave-fill"
                style={{ width: `${breathDotPercent}%` }}
              />
              <div
                className="breath-wave-dot"
                style={{ left: `${breathDotPercent}%` }}
              />
            </div>
          </div>
        </div>

        <div className="stage-card schematic-guide-card">
          <div className="pose-heading-row">
            <span className="step-circle">{ui.currentStepIndex + 1}</span>
            <div>
              <h1 className="pose-title">{ui.currentPose.englishName}</h1>
              <p className="pose-sanskrit">{ui.currentPose.sanskritName}</p>
            </div>
          </div>

          <div className="guide-divider" />

          <div className="guide-section-label">Step-by-Step Guidance</div>
          <ol className="guide-steps-list">
            {ui.currentPose.steps.slice(0, 3).map((st) => (
              <li key={st.stepNumber}>
                <span className="mini-num">{st.stepNumber}</span>
                <span>{st.instruction}</span>
              </li>
            ))}
          </ol>

          {ui.currentPose.alignmentTips[0] && (
            <div className="alignment-callout">
              <div className="alignment-callout-title">
                <span className="emerald-dot" /> Alignment Focus
              </div>
              <p>{ui.currentPose.alignmentTips[0]}</p>
            </div>
          )}

          {ui.activeSpokenCue && (
            <div className="voice-caption-pill" role="status" aria-live="polite">
              “{ui.activeSpokenCue}”
            </div>
          )}

          {/* Exact Hold Countdown + Transport */}
          <div className="guide-footer-controls">
            <div className="hud-timer-cluster">
              <BreathRing
                progress={ui.breathProgressFraction}
                remainingSeconds={ui.remainingHoldSeconds}
                accentColor={pal.accent}
                trackColor={pal.tab}
                size={76}
              />
              <div className="hud-timer-text">
                <div className="hud-breath-line">
                  Hold {ui.totalBreaths} {ui.totalBreaths === 1 ? 'breath' : 'breaths'} ({ui.exactHoldSeconds}s)
                </div>
                <div className="hud-phase-line">{breathPhaseLabel}</div>
                {ui.nextStepSummary && (
                  <div className="hud-next-line">Next: {ui.nextStepSummary}</div>
                )}
              </div>
            </div>

            <div className="transport-controls">
              <button
                id="practice-prev-btn"
                className="transport-btn"
                onClick={() => engineRef.current && setUi(engineRef.current.previousStep())}
                aria-label="Previous pose"
              >
                <ChevronLeft size={20} />
              </button>
              <button
                id="practice-pause-btn"
                className="transport-btn transport-primary"
                onClick={() => engineRef.current && setUi(engineRef.current.togglePause())}
                aria-label={ui.phase === 'PAUSED' ? 'Resume practice' : 'Pause practice'}
              >
                {ui.phase === 'PAUSED' ? <Play size={20} /> : <Pause size={20} />}
              </button>
              <button
                id="practice-next-btn"
                className="transport-btn"
                onClick={() => engineRef.current && setUi(engineRef.current.nextStep(Date.now()))}
                aria-label="Next pose"
              >
                <ChevronRight size={20} />
              </button>
            </div>
          </div>

          {/* Live Breath Pace Strip */}
          <div className="live-prefs-strip">
            <div className="pace-selector" role="group" aria-label="Breath pace">
              <span className="pref-mini-label">Breath pace</span>
              {([4, 5, 6] as const).map((sec) => (
                <button
                  key={sec}
                  className={`pace-chip ${ui.secondsPerBreath === sec ? 'active' : ''}`}
                  onClick={() => handleBreathPace(sec)}
                >
                  {sec}s
                </button>
              ))}
            </div>
          </div>
        </div>
      </div>
    </section>
  );
};
