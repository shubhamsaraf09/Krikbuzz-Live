import { useCallback, useEffect, useRef, useState } from 'react';
import { AskPanel } from './components/AskPanel';
import { AuthPanel } from './components/AuthPanel';
import { BallFeed } from './components/BallFeed';
import { ChatPanel } from './components/ChatPanel';
import { LeaderboardPanel } from './components/LeaderboardPanel';
import { PredictPanel } from './components/PredictPanel';
import { ScoreHeader } from './components/ScoreHeader';
import { TabBar } from './components/TabBar';
import type { TabId, TabItem } from './components/TabBar';
import { ThisOver } from './components/ThisOver';
import { apiRequest, isUnauthorizedError } from './lib/api';
import type { AuthSession } from './lib/auth';
import { clearSession, loadSession, saveSession } from './lib/auth';
import type { ChatEntry } from './lib/chat';
import { mergeChatMessages } from './lib/chat';
import {
  announcementForBall,
  BALLS_PER_OVER,
  computeInnings,
  currentInnings,
  thisOver,
} from './lib/scoreboard';
import type { InningsScore } from './lib/scoreboard';
import { useMatchSocket } from './lib/useMatchSocket';
import type { LeaderboardEntry } from './lib/useMatchSocket';
import './App.css';

const TABS: TabItem[] = [
  { id: 'live', label: 'Live' },
  { id: 'predict', label: 'Predict' },
  { id: 'chat', label: 'Chat' },
  { id: 'ask', label: 'Ask' },
];

function parseScoreboard(raw: unknown): InningsScore | null {
  if (typeof raw !== 'object' || raw === null) {
    return null;
  }
  const value = raw as Record<string, unknown>;
  const innings = Number(value.innings);
  const runs = Number(value.runs);
  const wickets = Number(value.wickets);
  const legalBalls = Number(value.legalBalls);
  if (
    !Number.isFinite(innings) ||
    !Number.isFinite(runs) ||
    !Number.isFinite(wickets) ||
    !Number.isFinite(legalBalls)
  ) {
    return null;
  }
  const runRate = Number(value.runRate);
  return {
    innings,
    runs,
    wickets,
    legalBalls,
    overs: typeof value.overs === 'string' ? value.overs : '0.0',
    runRate: Number.isFinite(runRate) ? runRate : 0,
    complete: value.complete === true,
  };
}

function scoreDiffers(a: InningsScore, b: InningsScore): boolean {
  return (
    a.innings !== b.innings ||
    a.runs !== b.runs ||
    a.wickets !== b.wickets ||
    a.legalBalls !== b.legalBalls
  );
}

function formatClock(timestamp: number): string {
  const date = new Date(timestamp);
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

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

function App() {
  const matchId = matchIdFromPath(window.location.pathname);
  const fallbackTitle = matchId === 'demo' ? 'Demo Match' : `Match ${matchId}`;
  const [matchTitle, setMatchTitle] = useState(fallbackTitle);
  const [activeTab, setActiveTab] = useState<TabId>('live');

  const [session, setSession] = useState<AuthSession | null>(() => loadSession());
  const [authOpen, setAuthOpen] = useState(false);
  const [authNotice, setAuthNotice] = useState<string | null>(null);

  const [leaderboard, setLeaderboard] = useState<LeaderboardEntry[] | null>(null);
  const [leaderboardError, setLeaderboardError] = useState<string | null>(null);
  const [leaderboardReload, setLeaderboardReload] = useState(0);

  const [chatMessages, setChatMessages] = useState<ChatEntry[]>([]);
  const [chatLoading, setChatLoading] = useState(true);
  const [chatError, setChatError] = useState<string | null>(null);
  const [chatReload, setChatReload] = useState(0);

  const handleLeaderboard = useCallback((entries: LeaderboardEntry[]) => {
    setLeaderboard(entries);
    setLeaderboardError(null);
  }, []);

  const appendChatMessage = useCallback((message: ChatEntry) => {
    setChatMessages((previous) => mergeChatMessages(previous, [message]));
  }, []);

  const { balls, status, banner, everConnected, reconnectCount, retry } = useMatchSocket(
    matchId,
    {
      onLeaderboard: handleLeaderboard,
      onChat: appendChatMessage,
    },
  );
  const [serverScoreboard, setServerScoreboard] = useState<{
    score: InningsScore;
    updatedAt: number;
  } | null>(null);
  const [preferredScore, setPreferredScore] = useState<InningsScore | null>(null);
  const preferredAtSeqRef = useRef(0);

  const handleSignIn = useCallback(() => {
    setAuthNotice(null);
    setAuthOpen(true);
  }, []);

  const signOutButtonRef = useRef<HTMLButtonElement | null>(null);
  const focusSignOutRef = useRef(false);

  const handleAuthenticated = useCallback((next: AuthSession) => {
    setSession(next);
    saveSession(next);
    setAuthOpen(false);
    setAuthNotice(null);
    focusSignOutRef.current = true;
  }, []);

  useEffect(() => {
    if (session && focusSignOutRef.current) {
      focusSignOutRef.current = false;
      signOutButtonRef.current?.focus();
    }
  }, [session]);

  const handleSignOut = useCallback(() => {
    clearSession();
    setSession(null);
  }, []);

  const handleUnauthorized = useCallback(() => {
    clearSession();
    setSession(null);
    setAuthNotice('Your session ended. Sign in again.');
    setAuthOpen(true);
  }, []);

  const handleRetryLeaderboard = useCallback(() => {
    setLeaderboardReload((value) => value + 1);
  }, []);

  const handleRetryChat = useCallback(() => {
    setChatReload((value) => value + 1);
  }, []);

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
  const derivedScore = loading ? null : computeInnings(balls, inningsNumber ?? 1);
  const latestBallSeq = hasBalls ? balls[balls.length - 1].seq : 0;
  const derivedScoreRef = useRef<InningsScore | null>(null);
  derivedScoreRef.current = derivedScore;
  const latestBallSeqRef = useRef(0);
  latestBallSeqRef.current = latestBallSeq;
  const preferredIsStale =
    preferredScore !== null && latestBallSeq > preferredAtSeqRef.current;
  const reconnectScore =
    !preferredIsStale && preferredScore && derivedScore && scoreDiffers(preferredScore, derivedScore)
      ? preferredScore
      : null;
  const offlineScore =
    status === 'offline' && serverScoreboard ? serverScoreboard.score : null;
  const score =
    offlineScore ?? reconnectScore ?? derivedScore ?? serverScoreboard?.score ?? null;
  const overBalls = hasBalls ? thisOver(balls, inningsNumber ?? undefined) : [];
  const predictOverKey = score
    ? `${score.innings}:${Math.floor(score.legalBalls / BALLS_PER_OVER)}:${score.complete ? 1 : 0}`
    : `loading:${balls.length}`;

  useEffect(() => {
    let cancelled = false;
    setMatchTitle(fallbackTitle);
    if (typeof fetch !== 'function') {
      return;
    }
    fetch(`/api/matches/${encodeURIComponent(matchId)}/scoreboard`)
      .then((response) =>
        response.ok
          ? response.json().then((data: unknown) => ({ data, response }))
          : null,
      )
      .then((result) => {
        if (cancelled || !result) {
          return;
        }
        const data = result.data;
        if (!data || typeof data !== 'object') {
          return;
        }
        if ('title' in data && typeof (data as { title?: unknown }).title === 'string') {
          const title = (data as { title: string }).title.trim();
          if (title) {
            setMatchTitle(title);
          }
        }
        const parsed = parseScoreboard(
          'scoreboard' in data ? (data as { scoreboard?: unknown }).scoreboard : null,
        );
        if (!parsed) {
          return;
        }
        const rawCachedAt = result.response.headers?.get?.('X-Krikbuzz-Cached-At');
        const cachedAt = rawCachedAt ? Number(rawCachedAt) : NaN;
        setServerScoreboard({
          score: parsed,
          updatedAt: Number.isFinite(cachedAt) && cachedAt > 0 ? cachedAt : Date.now(),
        });
        if (reconnectCount > 0) {
          const current = derivedScoreRef.current;
          if (current && scoreDiffers(parsed, current)) {
            preferredAtSeqRef.current = latestBallSeqRef.current;
            setPreferredScore(parsed);
          } else {
            setPreferredScore(null);
          }
        }
      })
      .catch(() => {
        // Keep the fallback title when the scoreboard request fails.
      });
    return () => {
      cancelled = true;
    };
  }, [matchId, fallbackTitle, reconnectCount]);

  useEffect(() => {
    let cancelled = false;
    setLeaderboardError(null);
    setLeaderboard(null);
    apiRequest<{ leaderboard?: LeaderboardEntry[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/leaderboard`,
    )
      .then((data) => {
        if (!cancelled) {
          setLeaderboard(Array.isArray(data.leaderboard) ? data.leaderboard : []);
        }
      })
      .catch((error: unknown) => {
        if (cancelled) {
          return;
        }
        if (isUnauthorizedError(error)) {
          handleUnauthorized();
          return;
        }
        setLeaderboardError('Cannot load the leaderboard.');
      });
    return () => {
      cancelled = true;
    };
  }, [matchId, leaderboardReload, handleUnauthorized]);

  useEffect(() => {
    setChatMessages([]);
    setChatError(null);
  }, [matchId]);

  useEffect(() => {
    let cancelled = false;
    setChatLoading(true);
    setChatError(null);
    apiRequest<{ messages?: ChatEntry[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/chat?limit=50`,
    )
      .then((data) => {
        if (!cancelled) {
          setChatMessages((previous) =>
            mergeChatMessages(previous, Array.isArray(data.messages) ? data.messages : []),
          );
        }
      })
      .catch((error: unknown) => {
        if (cancelled) {
          return;
        }
        if (isUnauthorizedError(error)) {
          handleUnauthorized();
          return;
        }
        setChatError('Cannot load chat.');
      })
      .finally(() => {
        if (!cancelled) {
          setChatLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [matchId, chatReload, handleUnauthorized]);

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
      role="tabpanel"
      aria-labelledby="tab-live"
      className={`tab-panel tab-panel--live${activeTab === 'live' ? ' is-active' : ''}`}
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

      {authOpen ? (
        <AuthPanel
          notice={authNotice}
          onClose={() => setAuthOpen(false)}
          onAuthenticated={handleAuthenticated}
        />
      ) : null}

      <div className="layout">
        <div className="left-column">
          <ScoreHeader
            matchTitle={matchTitle}
            status={status}
            score={score}
            userName={session?.user.name ?? null}
            onSignIn={handleSignIn}
            onSignOut={handleSignOut}
            signOutButtonRef={signOutButtonRef}
          />

          {status === 'offline' && serverScoreboard ? (
            <div className="connection-banner" role="status">
              Offline. Last updated {formatClock(serverScoreboard.updatedAt)}
            </div>
          ) : banner ? (
            <div className="connection-banner" role="status">
              {banner}
            </div>
          ) : null}

          <main id="main" className="main-column" tabIndex={-1}>
            {livePanel}
          </main>
        </div>

        <aside
          className={`rail${activeTab !== 'live' ? ' rail--active' : ''}`}
          aria-label="Match features"
        >
          <section
            id="panel-predict"
            role="tabpanel"
            aria-labelledby="tab-predict"
            className={`rail-panel${activeTab === 'predict' ? ' is-active' : ''}`}
          >
            <PredictPanel
              matchId={matchId}
              session={session}
              overKey={predictOverKey}
              onUnauthorized={handleUnauthorized}
              onSignIn={handleSignIn}
            />
          </section>

          <section
            className={`rail-panel${activeTab === 'predict' ? ' is-active' : ''}`}
            aria-label="Leaderboard"
          >
            <LeaderboardPanel
              entries={leaderboard}
              currentUserId={session?.user.id ?? null}
              loading={leaderboard === null && !leaderboardError}
              error={leaderboardError}
              onRetry={handleRetryLeaderboard}
            />
          </section>

          <section
            id="panel-chat"
            role="tabpanel"
            aria-labelledby="tab-chat"
            className={`rail-panel${activeTab === 'chat' ? ' is-active' : ''}`}
          >
            <ChatPanel
              matchId={matchId}
              session={session}
              messages={chatMessages}
              historyLoading={chatLoading}
              historyError={chatError}
              onRetryHistory={handleRetryChat}
              onUnauthorized={handleUnauthorized}
              onSignIn={handleSignIn}
              onMessageSent={appendChatMessage}
            />
          </section>

          <section
            id="panel-ask"
            role="tabpanel"
            aria-labelledby="tab-ask"
            className={`rail-panel${activeTab === 'ask' ? ' is-active' : ''}`}
          >
            <AskPanel
              matchId={matchId}
              session={session}
              onUnauthorized={handleUnauthorized}
            />
          </section>
        </aside>
      </div>

      <TabBar tabs={TABS} activeTab={activeTab} onChange={setActiveTab} />

      <div className="sr-only" aria-live="polite" aria-atomic="true">
        {announcement}
      </div>
    </div>
  );
}

export default App;
