import React from 'react';
import { ArrowLeft, Camera, Play } from 'lucide-react';
import { estimateRoutineExactSeconds, formatMinutesSeconds, poseById } from '../engine/catalog';
import type { PracticePreferences, YogaRoutine } from '../engine/types';
import { CHAPTER_PALETTES } from '../engine/types';
import { SchematicCanvas } from './SchematicCanvas';

export interface RoutinePreviewViewProps {
  routine: YogaRoutine;
  preferences: PracticePreferences;
  onBack: () => void;
  onStartRoutine: (routine: YogaRoutine, cameraCoachEnabled: boolean) => void;
  onOpenPose: (poseId: string) => void;
}

export const RoutinePreviewView: React.FC<RoutinePreviewViewProps> = ({
  routine,
  preferences,
  onBack,
  onStartRoutine,
  onOpenPose,
}) => {
  const pal = CHAPTER_PALETTES[routine.chapter];
  const exactTotal = estimateRoutineExactSeconds(routine, preferences.secondsPerBreath);

  return (
    <div className="page-container">
      <div className="subpage-header">
        <button id="preview-back-btn" className="btn-ghost" onClick={onBack}>
          <ArrowLeft size={17} /> Back
        </button>
        <span className="chapter-pill">
          Chapter {pal.num} · {pal.displayName}
        </span>
      </div>

      <div className="editorial-hero-card compact">
        <h1 className="hero-title">{routine.title}</h1>
        <p className="hero-subtitle">
          {routine.subtitle} · {formatMinutesSeconds(exactTotal)} total
          {routine.rounds > 1 ? ` (${routine.rounds} full rounds)` : ''}
        </p>

        <div className="hero-cta-row">
          <button
            id="preview-start-schematic-btn"
            className="btn-primary"
            onClick={() => onStartRoutine(routine, false)}
          >
            <Play size={17} /> Start Guided Flow
          </button>
          <button
            id="preview-start-camera-btn"
            className="btn-secondary"
            onClick={() => onStartRoutine(routine, true)}
          >
            <Camera size={17} /> Start with Camera Coach
          </button>
        </div>
      </div>

      <ol className="sequence-list">
        {routine.steps.map((step) => {
          const pose = poseById(step.poseId);
          if (!pose) return null;
          const bilateral = step.bilateralOverride ?? pose.isBilateral;
          const exactHold = step.holdSecondsOverride ?? step.breaths * preferences.secondsPerBreath;
          return (
            <li key={`${step.stepNumber}-${step.poseId}`} className="sequence-card">
              <button
                type="button"
                className="sequence-card-btn"
                onClick={() => onOpenPose(pose.id)}
              >
                <span className="step-circle small">{step.stepNumber}</span>
                <div className="sequence-thumb">
                  <SchematicCanvas
                    poseId={pose.id}
                    skeleton={pose.canonicalSkeleton}
                    chapter={routine.chapter}
                    showAura={false}
                    showMat={false}
                  />
                </div>
                <div className="sequence-info">
                  <div className="sequence-title-row">
                    <strong>{pose.englishName}</strong>
                    <span className="sequence-sanskrit">{pose.sanskritName}</span>
                  </div>
                  <p className="sequence-cue">{step.transitionCue}</p>
                  <div className="sequence-meta-chips">
                    <span className="chip-subtle">
                      {step.holdSecondsOverride
                        ? `${exactHold}s hold`
                        : `${step.breaths} ${step.breaths === 1 ? 'breath' : 'breaths'} · ${exactHold}s`}
                    </span>
                    {bilateral && <span className="chip-accent">Right & Left Sides</span>}
                  </div>
                </div>
              </button>
            </li>
          );
        })}
      </ol>
    </div>
  );
};
