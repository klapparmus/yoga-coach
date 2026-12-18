import React from 'react';
import { Award, Calendar, CheckCircle2, Clock, Flame, Home, Trash2 } from 'lucide-react';
import { formatMinutesSeconds, poseById } from '../engine/catalog';
import type { PracticeStats } from '../engine/streakCalculator';
import type { PracticeSessionRecord } from '../engine/types';
import { CHAPTER_PALETTES } from '../engine/types';
import { SchematicCanvas } from './SchematicCanvas';

export interface ProgressViewProps {
  stats: PracticeStats;
  sessions: PracticeSessionRecord[];
  onClearHistory: () => void;
}

export const ProgressView: React.FC<ProgressViewProps> = ({
  stats,
  sessions,
  onClearHistory,
}) => {
  return (
    <div className="page-container">
      <header className="library-header">
        <h1 className="page-title">Practice Progress</h1>
        <p className="page-subtitle">
          Stored privately on this device. No account or cloud sync required.
        </p>
      </header>

      <div className="stats-cards-grid">
        <div className="stat-card">
          <Flame size={20} className="stat-icon" />
          <div className="stat-value">{stats.currentStreakDays}</div>
          <div className="stat-label">Day Streak</div>
        </div>
        <div className="stat-card">
          <Calendar size={20} className="stat-icon" />
          <div className="stat-value">{stats.totalSessions}</div>
          <div className="stat-label">Sessions</div>
        </div>
        <div className="stat-card">
          <Clock size={20} className="stat-icon" />
          <div className="stat-value">{stats.totalMinutes}</div>
          <div className="stat-label">Minutes</div>
        </div>
        <div className="stat-card">
          <Award size={20} className="stat-icon" />
          <div className="stat-value">
            {stats.averageAlignmentPercent !== null ? `${stats.averageAlignmentPercent}%` : '—'}
          </div>
          <div className="stat-label">Avg Camera Alignment</div>
        </div>
      </div>

      <section className="history-section">
        <div className="history-header">
          <h2>Recent Sessions</h2>
          {sessions.length > 0 && (
            <button
              id="clear-history-btn"
              className="btn-ghost danger"
              onClick={onClearHistory}
            >
              <Trash2 size={15} /> Reset History
            </button>
          )}
        </div>

        {sessions.length === 0 ? (
          <div className="empty-state-card">
            <p>Complete your first guided yoga routine to start tracking your daily streak.</p>
          </div>
        ) : (
          <ul className="history-list">
            {sessions.map((rec) => {
              const cp = CHAPTER_PALETTES[rec.chapter];
              const dateStr = new Date(rec.completedAtEpochMs).toLocaleDateString(undefined, {
                month: 'short',
                day: 'numeric',
                hour: 'numeric',
                minute: '2-digit',
              });
              return (
                <li key={rec.id} className="history-item">
                  <span className="history-chapter-dot" style={{ background: cp.accent }} />
                  <div className="history-info">
                    <strong>{rec.routineTitle}</strong>
                    <span>
                      {cp.displayName} · {dateStr}
                    </span>
                  </div>
                  <div className="history-metrics">
                    <span>{formatMinutesSeconds(rec.durationSeconds)}</span>
                    {rec.averageAlignmentPercent !== null && (
                      <span className="chip-subtle">{rec.averageAlignmentPercent}% aligned</span>
                    )}
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </section>
    </div>
  );
};

export interface SessionSummaryViewProps {
  record: PracticeSessionRecord;
  stats: PracticeStats;
  onDone: () => void;
}

export const SessionSummaryView: React.FC<SessionSummaryViewProps> = ({
  record,
  stats,
  onDone,
}) => {
  const pal = CHAPTER_PALETTES[record.chapter];
  const mountain = poseById('mountain');

  return (
    <div className="page-container summary-center">
      <article className="editorial-hero-card summary-card">
        {mountain && (
          <div className="summary-schematic">
            <SchematicCanvas
              poseId="mountain"
              skeleton={mountain.canonicalSkeleton}
              chapter={record.chapter}
              animateBreathing={true}
              showAura={true}
              showMat={true}
            />
          </div>
        )}

        <div className="summary-badge">
          <CheckCircle2 size={18} /> Practice Complete
        </div>
        <h1 className="hero-title">{record.routineTitle}</h1>
        <p className="hero-subtitle">
          Take one final slow breath in, and carry this stillness into your {pal.displayName.toLowerCase()}.
        </p>

        <div className="summary-metrics-row">
          <div className="summary-metric">
            <strong>{formatMinutesSeconds(record.durationSeconds)}</strong>
            <span>Duration</span>
          </div>
          <div className="summary-metric">
            <strong>{stats.currentStreakDays}</strong>
            <span>Day Streak</span>
          </div>
          {record.averageAlignmentPercent !== null && (
            <div className="summary-metric">
              <strong>{record.averageAlignmentPercent}%</strong>
              <span>Alignment</span>
            </div>
          )}
        </div>

        <button id="summary-home-btn" className="btn-primary" onClick={onDone}>
          <Home size={17} /> Return Home
        </button>
      </article>
    </div>
  );
};
