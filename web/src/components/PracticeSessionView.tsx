import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Camera,
  CameraOff,
  ChevronLeft,
  ChevronRight,
  Eye,
  EyeOff,
  Pause,
  Play,
  RefreshCw,
  SkipForward,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import {
  acquireScreenWakeLock,
  playSingingBowl,
  primeYogaAudio,
  releaseScreenWakeLock,
  speakCalmCue,
  stopSpeech,
} from '../audio/chillVoiceAndChimes';
import { allPoses } from '../engine/catalog';
import { PoseDiffEvaluator } from '../engine/poseDiffEvaluator';
import { mirrorLandmarkType } from '../engine/poseGeometry';
import { PracticeSessionEngine } from '../engine/practiceSessionEngine';
import type { PracticeSessionUiState } from '../engine/practiceSessionEngine';
import type {
  LandmarkType,
  PracticePreferences,
  PracticeSessionRecord,
  YogaPose,
  YogaRoutine,
} from '../engine/types';
import { BRAND_COLORS, CHAPTER_PALETTES } from '../engine/types';
import { OnDevicePoseTracker } from '../vision/mediaPipePoseTracker';
import { BreathRing } from './BreathRing';
import { PoseDiffOverlay } from './PoseDiffOverlay';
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
  const [facingMode, setFacingMode] = useState<'user' | 'environment'>('user');
  const [cameraStatus, setCameraStatus] = useState<'idle' | 'loading' | 'ready' | 'error'>('idle');
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [modelStatus, setModelStatus] = useState<'idle' | 'loading' | 'ready' | 'error'>('idle');
  const [expandedRef, setExpandedRef] = useState(false);

  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const trackerRef = useRef<OnDevicePoseTracker | null>(null);
  const evaluatorRef = useRef<PoseDiffEvaluator>(new PoseDiffEvaluator());

  const lastSpeechIdRef = useRef(0);
  const lastAlignedChimeRef = useRef(0);
  const lastStepChimeRef = useRef(0);
  const completedSentRef = useRef(false);

  const pal = CHAPTER_PALETTES[ui.chapter];

  // Prime voice/audio & keep screen awake throughout guided yoga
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

  // Spoken cues & singing-bowl chimes triggered reactively from session engine events
  useEffect(() => {
    if (ui.lastSpeechEventId !== lastSpeechIdRef.current) {
      lastSpeechIdRef.current = ui.lastSpeechEventId;
      if (ui.voiceEnabled && ui.activeSpokenCue) {
        speakCalmCue(ui.activeSpokenCue);
      }
    }
    if (ui.playAlignedChimeEventId !== lastAlignedChimeRef.current) {
      lastAlignedChimeRef.current = ui.playAlignedChimeEventId;
      if (preferences.soundChimesEnabled) {
        playSingingBowl(pal.rootHz, ui.phase === 'COMPLETED' ? 'complete' : 'aligned');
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

  // 60 FPS continuous clock + camera landmark evaluation loop
  useEffect(() => {
    let rafId = 0;
    let lastTs = performance.now();
    let lastEvalTs = 0;

    const frameLoop = (now: number) => {
      const engine = engineRef.current;
      if (!engine) return;

      const deltaMs = Math.min(120, Math.max(0, now - lastTs));
      lastTs = now;

      let nextState = engine.onTick(deltaMs, Date.now());

      // Run MediaPipe inference at ~20 Hz while camera coach is active so UI remains buttery 60 FPS
      if (
        nextState.cameraCoachEnabled &&
        nextState.phase !== 'PAUSED' &&
        nextState.phase !== 'COMPLETED' &&
        videoRef.current &&
        trackerRef.current &&
        now - lastEvalTs >= 50
      ) {
        lastEvalTs = now;
        const poseFrame = trackerRef.current.detectFrame(
          videoRef.current,
          now,
          facingMode === 'user',
        );
        if (poseFrame) {
          const evalRes = evaluatorRef.current.evaluate(
            poseFrame,
            nextState.currentPose,
            nextState.currentSide,
          );
          nextState = engine.onPoseEvaluation(evalRes, Date.now());
        }
      }

      setUi(nextState);
      if (nextState.phase !== 'COMPLETED') {
        rafId = requestAnimationFrame(frameLoop);
      }
    };

    rafId = requestAnimationFrame(frameLoop);
    return () => cancelAnimationFrame(rafId);
  }, [facingMode]);

  // Manage live camera stream + on-device MediaPipe landmarker lifecycle
  useEffect(() => {
    let cancelled = false;

    const stopCamera = () => {
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((t) => t.stop());
        streamRef.current = null;
      }
      if (videoRef.current) {
        videoRef.current.srcObject = null;
      }
    };

    if (!ui.cameraCoachEnabled) {
      stopCamera();
      setCameraStatus('idle');
      setCameraError(null);
      return;
    }

    const startCameraAndTracker = async () => {
      setCameraStatus('loading');
      setCameraError(null);

      if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
        setCameraStatus('error');
        setCameraError('Camera access requires HTTPS or a supported mobile/desktop browser.');
        return;
      }

      try {
        const stream = await navigator.mediaDevices.getUserMedia({
          video: {
            facingMode: { ideal: facingMode },
            width: { ideal: 1280 },
            height: { ideal: 720 },
          },
          audio: false,
        });
        if (cancelled) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }
        streamRef.current = stream;
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          await videoRef.current.play();
        }
        setCameraStatus('ready');
      } catch (err) {
        if (cancelled) return;
        setCameraStatus('error');
        const msg = err instanceof Error ? err.message : 'Camera permission was not granted.';
        setCameraError(
          msg.toLowerCase().includes('denied') || msg.toLowerCase().includes('permission')
            ? 'Camera permission denied — switch to Guided Schematic Mode anytime with one tap.'
            : `Camera unavailable (${msg}). You can continue seamlessly in Guided Schematic Mode.`,
        );
        return;
      }

      // Initialize offline bundled MediaPipe model
      if (!trackerRef.current) {
        trackerRef.current = new OnDevicePoseTracker();
      }
      setModelStatus('loading');
      try {
        await trackerRef.current.init();
        if (!cancelled) setModelStatus('ready');
      } catch {
        if (!cancelled) setModelStatus('error');
      }
    };

    void startCameraAndTracker();
    return () => {
      cancelled = true;
      stopCamera();
    };
  }, [ui.cameraCoachEnabled, facingMode]);

  // Cleanup tracker on unmount
  useEffect(() => {
    return () => {
      trackerRef.current?.close();
    };
  }, []);

  const focusJoints = useMemo<LandmarkType[]>(() => {
    const raw = Array.from(new Set(ui.currentPose.angleRules.map((r) => r.arrowJoint))).slice(0, 2);
    return ui.currentSide === 'LEFT' ? raw.map(mirrorLandmarkType) : raw;
  }, [ui.currentPose, ui.currentSide]);

  const handleToggleCamera = () => {
    if (!engineRef.current) return;
    const next = !ui.cameraCoachEnabled;
    onUpdatePreferences({ cameraCoachEnabled: next });
    setUi(engineRef.current.setCameraCoachEnabled(next));
  };

  const handleToggleVoice = () => {
    if (!engineRef.current) return;
    const next = !ui.voiceEnabled;
    if (!next) stopSpeech();
    onUpdatePreferences({ voiceEnabled: next });
    setUi(engineRef.current.toggleVoice());
  };

  const handleToggleOverlay = () => {
    if (!engineRef.current) return;
    const next = !ui.showDiffOverlay;
    onUpdatePreferences({ showDiffOverlay: next });
    setUi(engineRef.current.toggleDiffOverlay());
  };

  const handleBreathPace = (pace: 4 | 5 | 6) => {
    if (!engineRef.current) return;
    onUpdatePreferences({ secondsPerBreath: pace });
    setUi(engineRef.current.setSecondsPerBreath(pace));
  };

  const handleToggleWaitAligned = () => {
    if (!engineRef.current) return;
    const next = !ui.waitUntilAligned;
    onUpdatePreferences({ waitUntilAligned: next });
    setUi(engineRef.current.setWaitUntilAligned(next));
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
          : ui.phase === 'FRAMING_CHECK'
            ? 'Step onto your mat…'
            : ui.phase === 'ALIGNING'
              ? 'Aligning posture…'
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
    <section className={`practice-shell ${ui.cameraCoachEnabled ? 'mode-camera' : 'mode-schematic'}`}>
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
            id="practice-camera-toggle"
            className={`icon-pill-btn ${ui.cameraCoachEnabled ? 'active-pill' : ''}`}
            onClick={handleToggleCamera}
            title={ui.cameraCoachEnabled ? 'Switch to Guided Schematic Mode' : 'Enable Camera Coach'}
          >
            {ui.cameraCoachEnabled ? <Camera size={17} /> : <CameraOff size={17} />}
            <span className="hide-xs">{ui.cameraCoachEnabled ? 'Camera On' : 'Schematic'}</span>
          </button>

          <button
            id="practice-voice-toggle"
            className="icon-btn"
            onClick={handleToggleVoice}
            aria-label={ui.voiceEnabled ? 'Mute voice coach' : 'Enable voice coach'}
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

      {/* MAIN STAGE: Camera Coach vs. Guided Schematic Mode */}
      {ui.cameraCoachEnabled ? (
        <div className="camera-stage-layout">
          <div className="camera-viewport">
            <video
              ref={videoRef}
              className={`camera-video ${facingMode === 'user' ? 'mirrored' : ''}`}
              playsInline
              muted
              autoPlay
            />

            <PoseDiffOverlay
              evaluation={ui.latestEvaluation}
              showDiffOverlay={ui.showDiffOverlay}
              showFramingGuide={ui.phase === 'FRAMING_CHECK'}
              videoWidth={videoRef.current?.videoWidth}
              videoHeight={videoRef.current?.videoHeight}
            />

            {/* Top camera HUD pills */}
            <div className="camera-hud-top">
              <div className="hud-pose-pill">
                <strong>{ui.currentPose.englishName}</strong>
                {sideBadge && <span className="hud-side-chip">{sideBadge}</span>}
              </div>

              <div className="hud-right-badges">
                {ui.latestEvaluation && ui.latestEvaluation.framingOk && (
                  <span
                    className="hud-score-badge"
                    style={{
                      background:
                        ui.isAligned || ui.alignmentScore >= 80
                          ? BRAND_COLORS.alignedEmerald
                          : 'rgba(20, 30, 43, 0.85)',
                    }}
                  >
                    {ui.alignmentScore}% {ui.isAligned ? 'Aligned' : 'Aligning'}
                  </span>
                )}
                {modelStatus === 'loading' && (
                  <span className="hud-score-badge">Loading pose tracker…</span>
                )}
              </div>
            </div>

            {/* Floating compact reference schematic card */}
            <button
              type="button"
              className={`camera-ref-card ${expandedRef ? 'expanded' : ''}`}
              onClick={() => setExpandedRef((v) => !v)}
              title="Tap to resize target pose schematic"
            >
              <span className="camera-ref-label">Target Pose</span>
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
                showAura={false}
                showMat={true}
              />
            </button>

            {/* Camera secondary controls */}
            <div className="camera-side-controls">
              <button
                className="hud-circle-btn"
                onClick={() => setFacingMode((m) => (m === 'user' ? 'environment' : 'user'))}
                aria-label="Flip camera"
                title="Flip camera"
              >
                <RefreshCw size={17} />
              </button>
              <button
                className="hud-circle-btn"
                onClick={handleToggleOverlay}
                aria-label="Toggle diff overlay"
                title={ui.showDiffOverlay ? 'Hide visual pose diff' : 'Show visual pose diff'}
              >
                {ui.showDiffOverlay ? <Eye size={17} /> : <EyeOff size={17} />}
              </button>
            </div>

            {/* Camera unavailable graceful fallback card */}
            {cameraStatus === 'error' && (
              <div className="camera-fallback-overlay">
                <div className="camera-fallback-card">
                  <h3>Camera Not Active</h3>
                  <p>{cameraError}</p>
                  <button
                    id="fallback-schematic-btn"
                    className="btn-primary"
                    onClick={handleToggleCamera}
                  >
                    Continue in Guided Schematic Mode
                  </button>
                </div>
              </div>
            )}

            {/* Live spoken cue banner */}
            {ui.activeSpokenCue && (
              <div className="camera-voice-banner" role="status" aria-live="polite">
                {ui.activeSpokenCue}
              </div>
            )}
          </div>

          {/* Bottom HUD Control Bar */}
          <div className="practice-bottom-hud">
            <div className="hud-timer-cluster">
              <BreathRing
                progress={ui.breathProgressFraction}
                remainingSeconds={ui.remainingHoldSeconds}
                accentColor={ui.isAligned ? BRAND_COLORS.alignedEmerald : pal.accent}
                trackColor={pal.tab}
                size={68}
              />
              <div className="hud-timer-text">
                <div className="hud-breath-line">
                  Breath {ui.currentBreathNumber} of {ui.totalBreaths} · {ui.exactHoldSeconds}s hold
                </div>
                <div className="hud-phase-line">{breathPhaseLabel}</div>
                {ui.canManualOverrideTimer && (
                  <button
                    id="manual-start-timer-btn"
                    className="btn-inline-override"
                    onClick={() => engineRef.current && setUi(engineRef.current.overrideStartTimer())}
                  >
                    <SkipForward size={13} /> Start hold timer now
                  </button>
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
        </div>
      ) : (
        /* GUIDED SCHEMATIC MODE — Smooth 60 FPS Editorial Training Stage */
        <div className="schematic-stage-grid">
          <div className="stage-card schematic-visual-card">
            <div className="stage-card-badges">
              <span className="chip-subtle">Guided Schematic</span>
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

            {/* Compact Live Pace & Wait-Until-Aligned strip */}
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
              <button
                className={`pace-chip ${ui.waitUntilAligned ? 'active' : ''}`}
                onClick={handleToggleWaitAligned}
                title="When Camera Coach is enabled, wait until aligned before starting hold countdown"
              >
                Wait-Until-Aligned: {ui.waitUntilAligned ? 'On' : 'Off'}
              </button>
            </div>
          </div>
        </div>
      )}
    </section>
  );
};
