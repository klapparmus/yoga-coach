import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { BarChart3, BookOpen, Download, Home as HomeIcon } from 'lucide-react';
import { HomeView } from './components/HomeView';
import { PoseLibraryView } from './components/PoseLibraryView';
import { PracticeSessionView } from './components/PracticeSessionView';
import { ProgressView, SessionSummaryView } from './components/ProgressView';
import { RoutinePreviewView } from './components/RoutinePreviewView';
import { poseById } from './engine/catalog';
import { calculatePracticeStats } from './engine/streakCalculator';
import type {
  Chapter,
  PracticePreferences,
  PracticeSessionRecord,
  YogaPose,
  YogaRoutine,
} from './engine/types';
import { CHAPTER_PALETTES } from './engine/types';
import {
  appendSession,
  clearSessions,
  loadPreferences,
  loadSessions,
  savePreferences,
} from './storage/localStorageRepo';

type Tab = 'HOME' | 'POSES' | 'PROGRESS';

type ActiveRoute =
  | { kind: 'TAB'; tab: Tab }
  | { kind: 'PREVIEW'; routine: YogaRoutine }
  | { kind: 'PRACTICE'; routine?: YogaRoutine; singlePose?: YogaPose }
  | { kind: 'SUMMARY'; record: PracticeSessionRecord };

interface BeforeInstallPromptEvent extends Event {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>;
}

function defaultChapterForHour(hour: number): Chapter {
  if (hour >= 5 && hour < 12) return 'MORNING';
  if (hour >= 12 && hour < 17) return 'AFTERNOON';
  if (hour >= 17 && hour < 21) return 'EVENING';
  return 'RESTORE';
}

export function App() {
  const [activeChapter, setActiveChapter] = useState<Chapter>(() =>
    defaultChapterForHour(new Date().getHours()),
  );
  const [route, setRoute] = useState<ActiveRoute>({ kind: 'TAB', tab: 'HOME' });
  const [selectedPose, setSelectedPose] = useState<YogaPose | null>(null);
  const [preferences, setPreferences] = useState<PracticePreferences>(() => loadPreferences());
  const [sessions, setSessions] = useState<PracticeSessionRecord[]>(() => loadSessions());
  const [installPrompt, setInstallPrompt] = useState<BeforeInstallPromptEvent | null>(null);
  const [isInstalled, setIsInstalled] = useState(false);

  const stats = useMemo(() => calculatePracticeStats(sessions), [sessions]);

  // Listen for PWA install prompt (Chrome/Android/Edge)
  useEffect(() => {
    const standalone =
      window.matchMedia('(display-mode: standalone)').matches ||
      (window.navigator as unknown as { standalone?: boolean }).standalone === true;
    setIsInstalled(standalone);

    const onPrompt = (e: Event) => {
      e.preventDefault();
      setInstallPrompt(e as BeforeInstallPromptEvent);
    };
    const onInstalled = () => {
      setInstallPrompt(null);
      setIsInstalled(true);
    };
    window.addEventListener('beforeinstallprompt', onPrompt);
    window.addEventListener('appinstalled', onInstalled);
    return () => {
      window.removeEventListener('beforeinstallprompt', onPrompt);
      window.removeEventListener('appinstalled', onInstalled);
    };
  }, []);

  // Determine active stationery chapter palette based on current view
  const themeChapter: Chapter =
    route.kind === 'PRACTICE'
      ? route.routine?.chapter ?? route.singlePose?.chapter ?? activeChapter
      : route.kind === 'PREVIEW'
        ? route.routine.chapter
        : route.kind === 'SUMMARY'
          ? route.record.chapter
          : selectedPose && route.kind === 'TAB' && route.tab === 'POSES'
            ? selectedPose.chapter
            : activeChapter;

  const palette = CHAPTER_PALETTES[themeChapter];

  // Update browser theme-color meta tag smoothly for native PWA status bar feel
  useEffect(() => {
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', palette.canvas);
  }, [palette.canvas]);

  const handleUpdatePreferences = useCallback((patch: Partial<PracticePreferences>) => {
    setPreferences((prev) => {
      const next = { ...prev, ...patch };
      savePreferences(next);
      return next;
    });
  }, []);

  const handleStartRoutine = useCallback(
    (routine: YogaRoutine, cameraCoachEnabled: boolean) => {
      handleUpdatePreferences({ cameraCoachEnabled });
      setActiveChapter(routine.chapter);
      setRoute({ kind: 'PRACTICE', routine });
    },
    [handleUpdatePreferences],
  );

  const handlePracticePose = useCallback(
    (pose: YogaPose, cameraCoachEnabled: boolean) => {
      handleUpdatePreferences({ cameraCoachEnabled });
      setActiveChapter(pose.chapter);
      setRoute({ kind: 'PRACTICE', singlePose: pose });
    },
    [handleUpdatePreferences],
  );

  const handleCompleteSession = useCallback((record: PracticeSessionRecord) => {
    setSessions(appendSession(record));
    setRoute({ kind: 'SUMMARY', record });
  }, []);

  const handleInstallClick = async () => {
    if (!installPrompt) return;
    await installPrompt.prompt();
    const res = await installPrompt.userChoice;
    if (res.outcome === 'accepted') {
      setInstallPrompt(null);
    }
  };

  const rootStyle = {
    '--canvas': palette.canvas,
    '--card': palette.card,
    '--tab': palette.tab,
    '--accent': palette.accent,
    '--on-accent': palette.onAccent,
    '--outline': palette.outline,
  } as React.CSSProperties;

  const isPractice = route.kind === 'PRACTICE';

  return (
    <div className="app-shell" style={rootStyle}>
      {!isPractice && (
        <header className="app-header">
          <div className="app-header-inner">
            <button
              type="button"
              className="brand-mark"
              onClick={() => {
                setSelectedPose(null);
                setRoute({ kind: 'TAB', tab: 'HOME' });
              }}
            >
              <span className="brand-dot" />
              <span className="brand-text">YOGA COACH</span>
            </button>

            <nav className="desktop-nav" aria-label="Main navigation">
              <button
                id="nav-home-desktop"
                className={`nav-link ${route.kind === 'TAB' && route.tab === 'HOME' ? 'active' : ''}`}
                onClick={() => {
                  setSelectedPose(null);
                  setRoute({ kind: 'TAB', tab: 'HOME' });
                }}
              >
                Practice
              </button>
              <button
                id="nav-poses-desktop"
                className={`nav-link ${route.kind === 'TAB' && route.tab === 'POSES' ? 'active' : ''}`}
                onClick={() => setRoute({ kind: 'TAB', tab: 'POSES' })}
              >
                35 Poses
              </button>
              <button
                id="nav-progress-desktop"
                className={`nav-link ${route.kind === 'TAB' && route.tab === 'PROGRESS' ? 'active' : ''}`}
                onClick={() => setRoute({ kind: 'TAB', tab: 'PROGRESS' })}
              >
                Progress
              </button>
            </nav>

            {installPrompt && !isInstalled && (
              <button
                id="install-pwa-btn"
                className="install-btn"
                onClick={() => void handleInstallClick()}
              >
                <Download size={15} /> Install App
              </button>
            )}
          </div>
          <div className="header-accent-rule" />
        </header>
      )}

      <main className={isPractice ? 'main-practice' : 'main-content'}>
        {route.kind === 'TAB' && route.tab === 'HOME' && (
          <HomeView
            activeChapter={activeChapter}
            onSelectChapter={setActiveChapter}
            preferences={preferences}
            onUpdatePreferences={handleUpdatePreferences}
            stats={stats}
            onStartRoutine={handleStartRoutine}
            onPreviewRoutine={(r) => setRoute({ kind: 'PREVIEW', routine: r })}
          />
        )}

        {route.kind === 'PREVIEW' && (
          <RoutinePreviewView
            routine={route.routine}
            preferences={preferences}
            onBack={() => setRoute({ kind: 'TAB', tab: 'HOME' })}
            onStartRoutine={handleStartRoutine}
            onOpenPose={(pid) => {
              const p = poseById(pid);
              if (p) {
                setSelectedPose(p);
                setRoute({ kind: 'TAB', tab: 'POSES' });
              }
            }}
          />
        )}

        {route.kind === 'TAB' && route.tab === 'POSES' && (
          <PoseLibraryView
            selectedPose={selectedPose}
            preferences={preferences}
            onSelectPose={setSelectedPose}
            onPracticePose={handlePracticePose}
          />
        )}

        {route.kind === 'TAB' && route.tab === 'PROGRESS' && (
          <ProgressView
            stats={stats}
            sessions={sessions}
            onClearHistory={() => {
              clearSessions();
              setSessions([]);
            }}
          />
        )}

        {route.kind === 'PRACTICE' && (
          <PracticeSessionView
            routine={route.routine}
            singlePose={route.singlePose}
            preferences={preferences}
            onUpdatePreferences={handleUpdatePreferences}
            onComplete={handleCompleteSession}
            onExit={() => setRoute({ kind: 'TAB', tab: 'HOME' })}
          />
        )}

        {route.kind === 'SUMMARY' && (
          <SessionSummaryView
            record={route.record}
            stats={stats}
            onDone={() => setRoute({ kind: 'TAB', tab: 'HOME' })}
          />
        )}
      </main>

      {!isPractice && (
        <nav className="mobile-bottom-nav" aria-label="Mobile navigation">
          <button
            id="nav-home-mobile"
            className={`mobile-nav-btn ${route.kind === 'TAB' && route.tab === 'HOME' ? 'active' : ''}`}
            onClick={() => {
              setSelectedPose(null);
              setRoute({ kind: 'TAB', tab: 'HOME' });
            }}
          >
            <HomeIcon size={20} />
            <span>Practice</span>
          </button>
          <button
            id="nav-poses-mobile"
            className={`mobile-nav-btn ${route.kind === 'TAB' && route.tab === 'POSES' ? 'active' : ''}`}
            onClick={() => setRoute({ kind: 'TAB', tab: 'POSES' })}
          >
            <BookOpen size={20} />
            <span>Poses</span>
          </button>
          <button
            id="nav-progress-mobile"
            className={`mobile-nav-btn ${route.kind === 'TAB' && route.tab === 'PROGRESS' ? 'active' : ''}`}
            onClick={() => setRoute({ kind: 'TAB', tab: 'PROGRESS' })}
          >
            <BarChart3 size={20} />
            <span>Progress</span>
          </button>
        </nav>
      )}
    </div>
  );
}

export default App;
