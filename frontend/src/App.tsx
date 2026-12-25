import { useEffect, useRef, useState } from 'react';
import { BallFeed } from './components/BallFeed';
import { ScoreHeader } from './components/ScoreHeader';
import { ThisOver } from './components/ThisOver';
import {
  announcementForBall,
  computeInnings,
  currentInnings,
  thisOver,
} from './lib/scoreboard';
import { useMatchSocket } from './lib/useMatchSocket';
import './App.css';

type TabId = 'live' | 'predict' | 'chat' | 'ask';

const TABS: { id: TabId; label: string }[] = [
  { id: 'live', label: 'Live' },
  { id: 'predict', label: 'Predict' },
  { id: 'chat', label: 'Chat' },
  { id: 'ask', label: 'Ask' },
];

const RAIL_SECTIONS = [
  {
    id: 'predict',
    title: 'Predict',
    text: 'Predictions for the next over will appear here.',
  },
  {
    id: 'leaderboard',
    title: 'Leaderboard',
    text: 'The leaderboard will appear here.',
  },
  {
    id: 'chat',
    title: 'Chat',
    text: 'Match chat will appear here.',
  },
  {
    id: 'ask',
    title: 'Ask',
    text: 'Ask the match will appear here.',
  },
];

export function matchIdFromPath(pathname: string): string {
  const match = /^\/matches\/([^/]+)\/?/.exec(pathname);
  if (!match) {
    return 'demo';
  }
  try {
    return decodeURIComponent(match[1]);
  } catch {
    return match[1];
  }
}

function ConnectionIcon() {
  return (
    <svg
      className="state-icon"
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      aria-hidden="true"
    >
      <path d="M2 8.5a15 15 0 0 1 20 0" />
      <path d="M5.5 12a10 10 0 0 1 13 0" />
      <path d="M9 15.5a5 5 0 0 1 6 0" />
      <circle cx="12" cy="19" r="1" />
      <path d="M3 3l18 18" />
    </svg>
  );
}

function SkeletonPanel() {
  return (
    <div className="skeleton-panel" aria-busy="true">
      <span className="sr-only">Loading match</span>
      <span className="skeleton skeleton--label" aria-hidden="true" />
      <span className="skeleton skeleton--chips" aria-hidden="true" />
      <span className="skeleton skeleton--row" aria-hidden="true" />
      <span className="skeleton skeleton--row" aria-hidden="true" />
      <span className="skeleton skeleton--row" aria-hidden="true" />
    </div>
  );
}

function EmptyState() {
  return (
    <div className="state-block">
      <p className="state-title">No deliveries yet</p>
      <p className="state-text">The ball-by-ball feed starts with the next delivery.</p>
    </div>
  );
}

function ErrorState({ onRetry }: { onRetry: () => void }) {
  return (
    <div className="state-block state-block--error">
      <p className="state-title">
        <ConnectionIcon />
        Cannot connect to the live feed
      </p>
      <p className="state-text">Check your connection and try again.</p>
      <button type="button" className="retry-button" onClick={onRetry}>
        Retry
      </button>
    </div>
  );
}

function PlaceholderPanel({ title, text }: { title: string; text: string }) {
  return (
    <div className="placeholder-panel">
      <h2 className="section-label">{title}</h2>
      <p className="placeholder-text">{text}</p>
    </div>
  );
}

function App() {
  const matchId = matchIdFromPath(window.location.pathname);
  const fallbackTitle = matchId === 'demo' ? 'Demo Match' : `Match ${matchId}`;
  const [matchTitle, setMatchTitle] = useState(fallbackTitle);
  const [activeTab, setActiveTab] = useState<TabId>('live');
  const { balls, status, banner, everConnected, retry } = useMatchSocket(matchId);

  const [announcement, setAnnouncement] = useState('');
  const [newBallSeq, setNewBallSeq] = useState<number | null>(null);
  const lastSeenSeqRef = useRef(0);
  const settledRef = useRef(false);
  const settleTimerRef = useRef<number | null>(null);

  const loading = status === 'connecting' && !everConnected && balls.length === 0;
  const showError =
    !everConnected &&
    balls.length === 0 &&
    (status === 'reconnecting' || status === 'offline');
  const hasBalls = balls.length > 0;
  const inningsNumber = currentInnings(balls);
  const score = loading ? null : computeInnings(balls, inningsNumber ?? 1);
  const overBalls = hasBalls ? thisOver(balls, inningsNumber ?? undefined) : [];

  useEffect(() => {
    let cancelled = false;
    setMatchTitle(fallbackTitle);
    if (typeof fetch !== 'function') {
      return;
    }
    fetch(`/api/matches/${encodeURIComponent(matchId)}/scoreboard`)
      .then((response) => (response.ok ? response.json() : null))
      .then((data: unknown) => {
        if (
          !cancelled &&
          data &&
          typeof data === 'object' &&
          'title' in data &&
          typeof (data as { title?: unknown }).title === 'string'
        ) {
          const title = (data as { title: string }).title.trim();
          if (title) {
            setMatchTitle(title);
          }
        }
      })
      .catch(() => {
        // Keep the fallback title when the scoreboard request fails.
      });
    return () => {
      cancelled = true;
    };
  }, [matchId, fallbackTitle]);

  useEffect(() => {
    if (score) {
      document.title = `${score.runs}/${score.wickets} · ${matchTitle} · Krikbuzz Live`;
    } else {
      document.title = `${matchTitle} · Krikbuzz Live`;
    }
  }, [score, matchTitle]);

  useEffect(() => {
    if (settleTimerRef.current !== null) {
      window.clearTimeout(settleTimerRef.current);
      settleTimerRef.current = null;
    }
    if (status !== 'live') {
      settledRef.current = false;
      return;
    }
    settleTimerRef.current = window.setTimeout(() => {
      settledRef.current = true;
      settleTimerRef.current = null;
    }, 300);
    return () => {
      if (settleTimerRef.current !== null) {
        window.clearTimeout(settleTimerRef.current);
        settleTimerRef.current = null;
      }
    };
  }, [status]);

  useEffect(() => {
    if (balls.length === 0) {
      lastSeenSeqRef.current = 0;
      return;
    }
    const latest = balls[balls.length - 1];
    if (latest.seq <= lastSeenSeqRef.current) {
      return;
    }
    const previousSeq = lastSeenSeqRef.current;
    const wasSettled = settledRef.current;
    lastSeenSeqRef.current = latest.seq;
    settledRef.current = false;
    if (settleTimerRef.current !== null) {
      window.clearTimeout(settleTimerRef.current);
    }
    settleTimerRef.current = window.setTimeout(() => {
      settledRef.current = true;
      settleTimerRef.current = null;
    }, 300);
    if (wasSettled && previousSeq > 0 && latest.seq === previousSeq + 1) {
      setNewBallSeq(latest.seq);
      const inningsBalls = balls.filter((ball) => ball.innings === latest.innings);
      const text = announcementForBall(latest, inningsBalls);
      if (text) {
        setAnnouncement(text);
      }
    }
  }, [balls]);

  const livePanel = (
    <section
      id="panel-live"
      className={`tab-panel tab-panel--live${activeTab === 'live' ? ' is-active' : ''}`}
      aria-label="Live"
      aria-busy={loading || undefined}
    >
      {loading ? (
        <SkeletonPanel />
      ) : showError ? (
        <ErrorState onRetry={retry} />
      ) : !hasBalls ? (
        <EmptyState />
      ) : (
        <>
          <ThisOver balls={overBalls} />
          <BallFeed balls={balls} newBallSeq={newBallSeq} />
        </>
      )}
    </section>
  );

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main">
        Skip to match
      </a>

      <div className="layout">
        <div className="left-column">
          <ScoreHeader matchTitle={matchTitle} status={status} score={score} />

          {banner ? (
            <div className="connection-banner" role="status">
              {banner}
            </div>
          ) : null}

          <main id="main" className="main-column" tabIndex={-1}>
            {livePanel}
            <section
              id="panel-predict"
              className={`tab-panel${activeTab === 'predict' ? ' is-active' : ''}`}
              aria-label="Predict"
            >
              <PlaceholderPanel
                title="Predict"
                text="Predictions for the next over will appear here."
              />
            </section>
            <section
              id="panel-chat"
              className={`tab-panel${activeTab === 'chat' ? ' is-active' : ''}`}
              aria-label="Chat"
            >
              <PlaceholderPanel title="Chat" text="Match chat will appear here." />
            </section>
            <section
              id="panel-ask"
              className={`tab-panel${activeTab === 'ask' ? ' is-active' : ''}`}
              aria-label="Ask"
            >
              <PlaceholderPanel title="Ask" text="Ask the match will appear here." />
            </section>
          </main>
        </div>

        <aside className="rail" aria-label="Match features">
          {RAIL_SECTIONS.map((section) => (
            <section className="rail-section" key={section.id} aria-label={section.title}>
              <h2 className="section-label">{section.title}</h2>
              <p className="placeholder-text">{section.text}</p>
            </section>
          ))}
        </aside>
      </div>

      <nav className="tab-bar" aria-label="Match sections">
        {TABS.map((tab) => (
          <button
            key={tab.id}
            type="button"
            className="tab-button"
            aria-pressed={activeTab === tab.id}
            aria-controls={`panel-${tab.id}`}
            onClick={() => setActiveTab(tab.id)}
          >
            {tab.label}
          </button>
        ))}
      </nav>

      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {announcement}
      </div>
    </div>
  );
}

export default App;
