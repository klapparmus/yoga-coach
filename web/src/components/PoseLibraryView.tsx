import React, { useMemo, useState } from 'react';
import { ArrowLeft, Camera, Play, Search } from 'lucide-react';
import { searchPoses } from '../engine/catalog';
import type { Chapter, LandmarkType, PracticePreferences, YogaPose } from '../engine/types';
import { CHAPTER_ORDER, CHAPTER_PALETTES } from '../engine/types';
import { SchematicCanvas } from './SchematicCanvas';

export interface PoseLibraryViewProps {
  selectedPose: YogaPose | null;
  preferences: PracticePreferences;
  onSelectPose: (pose: YogaPose | null) => void;
  onPracticePose: (pose: YogaPose, cameraCoachEnabled: boolean) => void;
}

export const PoseLibraryView: React.FC<PoseLibraryViewProps> = ({
  selectedPose,
  preferences,
  onSelectPose,
  onPracticePose,
}) => {
  const [query, setQuery] = useState('');
  const [chapterFilter, setChapterFilter] = useState<Chapter | null>(null);

  const filteredPoses = useMemo(
    () => searchPoses(query, chapterFilter),
    [query, chapterFilter],
  );

  if (selectedPose) {
    const pal = CHAPTER_PALETTES[selectedPose.chapter];
    const focusJoints = Array.from(
      new Set(selectedPose.angleRules.map((r) => r.arrowJoint)),
    ).slice(0, 2) as LandmarkType[];
    const holdSec = selectedPose.defaultBreaths * preferences.secondsPerBreath;

    return (
      <div className="page-container">
        <div className="subpage-header">
          <button id="pose-detail-back-btn" className="btn-ghost" onClick={() => onSelectPose(null)}>
            <ArrowLeft size={17} /> All 35 Poses
          </button>
          <span className="chapter-pill">
            {pal.num} · {pal.displayName}
          </span>
        </div>

        <div className="pose-detail-grid">
          <div className="stage-card pose-detail-visual">
            <div className="stage-card-badges">
              <span className="chip-subtle">
                {selectedPose.defaultBreaths} breaths ({holdSec}s)
              </span>
              {selectedPose.isBilateral && <span className="chip-accent">Bilateral (R & L)</span>}
            </div>
            <div className="schematic-canvas-wrap">
              <SchematicCanvas
                poseId={selectedPose.id}
                skeleton={selectedPose.canonicalSkeleton}
                chapter={selectedPose.chapter}
                focusJoints={focusJoints}
                animateBreathing={true}
                showAura={true}
                showMat={true}
              />
            </div>
          </div>

          <div className="stage-card pose-detail-info">
            <h1 className="pose-title">{selectedPose.englishName}</h1>
            <p className="pose-sanskrit">{selectedPose.sanskritName}</p>
            <div className="guide-divider" />

            <div className="guide-section-label">Step-by-Step Guidance</div>
            <ol className="guide-steps-list">
              {selectedPose.steps.map((st) => (
                <li key={st.stepNumber}>
                  <span className="mini-num">{st.stepNumber}</span>
                  <span>{st.instruction}</span>
                </li>
              ))}
            </ol>

            <div className="alignment-callout">
              <div className="alignment-callout-title">
                <span className="emerald-dot" /> Alignment Tips
              </div>
              <ul className="tips-bullet-list">
                {selectedPose.alignmentTips.map((tip, i) => (
                  <li key={i}>{tip}</li>
                ))}
              </ul>
            </div>

            <div className="hero-cta-row">
              <button
                id="practice-pose-schematic-btn"
                className="btn-primary"
                onClick={() => onPracticePose(selectedPose, false)}
              >
                <Play size={17} /> Practice Guided ({holdSec}s)
              </button>
              <button
                id="practice-pose-camera-btn"
                className="btn-secondary"
                onClick={() => onPracticePose(selectedPose, true)}
              >
                <Camera size={17} /> Practice with Camera
              </button>
            </div>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="page-container">
      <header className="library-header">
        <h1 className="page-title">Pose Library</h1>
        <p className="page-subtitle">35 curated yoga poses with step-by-step alignment guides.</p>

        <div className="search-input-wrap">
          <Search size={17} className="search-icon" />
          <input
            id="pose-search-input"
            type="search"
            className="search-input"
            placeholder="Search English or Sanskrit name (e.g. Warrior, Tadasana)…"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
        </div>

        <div className="filter-pills">
          <button
            className={`seg-pill ${chapterFilter === null ? 'active' : ''}`}
            onClick={() => setChapterFilter(null)}
          >
            All (35)
          </button>
          {CHAPTER_ORDER.map((ch) => {
            const cp = CHAPTER_PALETTES[ch];
            return (
              <button
                key={ch}
                className={`seg-pill ${chapterFilter === ch ? 'active' : ''}`}
                onClick={() => setChapterFilter(ch === chapterFilter ? null : ch)}
              >
                {cp.displayName}
              </button>
            );
          })}
        </div>
      </header>

      {filteredPoses.length === 0 ? (
        <div className="empty-state-card">
          <p>No poses matched “{query}”.</p>
          <button className="btn-ghost" onClick={() => { setQuery(''); setChapterFilter(null); }}>
            Clear search
          </button>
        </div>
      ) : (
        <div className="pose-grid">
          {filteredPoses.map((pose) => {
            const cp = CHAPTER_PALETTES[pose.chapter];
            return (
              <button
                key={pose.id}
                id={`pose-card-${pose.id}`}
                type="button"
                className="pose-card"
                onClick={() => onSelectPose(pose)}
              >
                <div className="pose-card-top">
                  <span
                    className="pose-chapter-dot"
                    style={{ background: cp.accent }}
                    title={cp.displayName}
                  />
                  <span className="pose-card-breaths">{pose.holdDurationLabel}</span>
                </div>
                <div className="pose-card-canvas">
                  <SchematicCanvas
                    poseId={pose.id}
                    skeleton={pose.canonicalSkeleton}
                    chapter={pose.chapter}
                    showAura={false}
                    showMat={false}
                  />
                </div>
                <strong className="pose-card-name">{pose.englishName}</strong>
                <span className="pose-card-sanskrit">{pose.sanskritName}</span>
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
};
