import React from 'react';
import { Bell, BellOff, Clock, Flame, ListChecks, Play, Sparkles, Volume2, VolumeX } from 'lucide-react';
import { playSingingBowl, playVoicePreview } from '../audio/chillVoiceAndChimes';
import {
  estimateRoutineExactSeconds,
  formatMinutesSeconds,
  poseById,
  routineForChapter,
} from '../engine/catalog';
import type { PracticeStats } from '../engine/streakCalculator';
import type { Chapter, PracticePreferences, YogaRoutine } from '../engine/types';
import { CHAPTER_ORDER, CHAPTER_PALETTES } from '../engine/types';
import { SchematicCanvas } from './SchematicCanvas';

export interface HomeViewProps {
  activeChapter: Chapter;
  onSelectChapter: (chapter: Chapter) => void;
  preferences: PracticePreferences;
  onUpdatePreferences: (patch: Partial<PracticePreferences>) => void;
  stats: PracticeStats;
  onStartRoutine: (routine: YogaRoutine) => void;
  onPreviewRoutine: (routine: YogaRoutine) => void;
}

export const HomeView: React.FC<HomeViewProps> = ({
  activeChapter,
  onSelectChapter,
  preferences,
  onUpdatePreferences,
  stats,
  onStartRoutine,
  onPreviewRoutine,
}) => {
  const pal = CHAPTER_PALETTES[activeChapter];
  const routine = routineForChapter(activeChapter);
  const exactDurationSec = estimateRoutineExactSeconds(routine, preferences.secondsPerBreath);

  // Pick 5 distinct preview poses for the stationery flow strip
  const previewPoses = React.useMemo(() => {
    const seen = new Set<string>();
    const list = [];
    for (const st of routine.steps) {
      if (!seen.has(st.poseId)) {
        seen.add(st.poseId);
        const pose = poseById(st.poseId);
        if (pose) list.push(pose);
      }
      if (list.length === 5) break;
    }
    return list;
  }, [routine]);

  const totalSideSteps = routine.steps.reduce((acc, st) => {
    const pose = poseById(st.poseId);
    const bilateral = st.bilateralOverride ?? pose?.isBilateral ?? false;
    return acc + (bilateral ? 2 : 1) * Math.max(1, st.subRounds);
  }, 0);

  return (
    <div className="page-container">
      {/* 5 Color-Coded Tactile Chapter Tabs */}
      <nav className="chapter-tabs" aria-label="Daily yoga chapters">
        {CHAPTER_ORDER.map((ch) => {
          const cp = CHAPTER_PALETTES[ch];
          const isActive = ch === activeChapter;
          return (
            <button
              key={ch}
              id={`chapter-tab-${ch.toLowerCase()}`}
              className={`chapter-tab ${isActive ? 'active' : ''}`}
              style={
                {
                  '--tab-bg': cp.tab,
                  '--tab-accent': cp.accent,
                  '--tab-outline': cp.outline,
                } as React.CSSProperties
              }
              onClick={() => onSelectChapter(ch)}
              aria-pressed={isActive}
            >
              <span className="chapter-tab-num">{cp.num}</span>
              <span>{cp.displayName}</span>
            </button>
          );
        })}
      </nav>

      {/* Main Chapter Editorial Routine Card */}
      <article className="editorial-hero-card">
        <div className="hero-header">
          <div className="hero-kicker-row">
            <span className="chapter-pill">
              Chapter {pal.num} · {pal.displayName}
            </span>
            <span className="hero-tagline">{pal.tagline}</span>
          </div>

          <h1 className="hero-title">{routine.title}</h1>
          <p className="hero-subtitle">{routine.subtitle}</p>

          <div className="hero-metrics">
            <span>
              <Clock size={15} /> {formatMinutesSeconds(exactDurationSec)} exact guided hold
            </span>
            <span>
              <ListChecks size={15} /> {totalSideSteps} guided holds
              {routine.rounds > 1 ? ` × ${routine.rounds} rounds` : ''}
            </span>
            <span>
              <Sparkles size={15} /> {preferences.secondsPerBreath}s breath pace
            </span>
          </div>
        </div>

        {/* 5-Pose Live Schematic Flow Strip */}
        <div className="flow-preview-strip" aria-label="Routine pose preview">
          {previewPoses.map((pose, idx) => (
            <div key={pose.id} className="flow-preview-slot">
              <div className="flow-preview-canvas">
                <SchematicCanvas
                  poseId={pose.id}
                  skeleton={pose.canonicalSkeleton}
                  chapter={activeChapter}
                  animateBreathing={true}
                  showAura={false}
                  showMat={false}
                />
              </div>
              <span className="flow-preview-name">{pose.englishName}</span>
              {idx < previewPoses.length - 1 && <span className="flow-connector" aria-hidden="true" />}
            </div>
          ))}
        </div>

        {/* Practice Pace & Calm Audio Controls */}
        <div className="hero-controls-row">
          <div className="pref-group">
            <span className="pref-label">Breath Pace</span>
            <div className="segmented-pills">
              {([4, 5, 6] as const).map((sec) => (
                <button
                  key={sec}
                  id={`pace-${sec}s-btn`}
                  className={`seg-pill ${preferences.secondsPerBreath === sec ? 'active' : ''}`}
                  onClick={() => onUpdatePreferences({ secondsPerBreath: sec })}
                >
                  {sec}s
                </button>
              ))}
            </div>
          </div>

          <div className="pref-group">
            <span className="pref-label">Audio Guide</span>
            <div className="segmented-pills">
              <button
                id="home-voice-toggle"
                className={`seg-pill ${preferences.voiceEnabled ? 'active' : ''}`}
                onClick={() => onUpdatePreferences({ voiceEnabled: !preferences.voiceEnabled })}
              >
                {preferences.voiceEnabled ? <Volume2 size={14} /> : <VolumeX size={14} />}
                <span>Voice {preferences.voiceEnabled ? 'On' : 'Off'}</span>
              </button>
              <button
                id="home-chimes-toggle"
                className={`seg-pill ${preferences.soundChimesEnabled ? 'active' : ''}`}
                onClick={() => {
                  const next = !preferences.soundChimesEnabled;
                  onUpdatePreferences({ soundChimesEnabled: next });
                  if (next) playSingingBowl(pal.rootHz, 'step');
                }}
              >
                {preferences.soundChimesEnabled ? <Bell size={14} /> : <BellOff size={14} />}
                <span>Chimes {preferences.soundChimesEnabled ? 'On' : 'Off'}</span>
              </button>
              <button
                id="preview-voice-btn"
                className="seg-pill"
                onClick={() => playVoicePreview()}
                title="Listen to a sample of the warm studio instructor voice"
              >
                Preview Voice
              </button>
            </div>
          </div>
        </div>

        {/* Primary Action Buttons */}
        <div className="hero-cta-row">
          <button
            id="start-guided-schematic-btn"
            className="btn-primary"
            onClick={() => onStartRoutine(routine)}
          >
            <Play size={18} />
            <span>Start Guided Flow</span>
          </button>

          <button
            id="preview-routine-btn"
            className="btn-secondary"
            onClick={() => onPreviewRoutine(routine)}
          >
            View Sequence
          </button>
        </div>
      </article>

      {/* Quiet Practice Summary Bar */}
      <div className="quiet-stats-bar">
        <div className="quiet-stat">
          <Flame size={16} />
          <strong>{stats.currentStreakDays}</strong>
          <span>day streak</span>
        </div>
        <div className="quiet-stat">
          <strong>{stats.totalSessions}</strong>
          <span>sessions completed</span>
        </div>
        <div className="quiet-stat">
          <strong>{stats.totalMinutes}</strong>
          <span>minutes practiced</span>
        </div>
        <div className="quiet-stat privacy-note">
          <span>Warm studio voice · Smooth 60 FPS schematic · Works offline</span>
        </div>
      </div>
    </div>
  );
};
